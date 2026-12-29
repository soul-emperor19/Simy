package app.simy.study

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * Firebase Auth + Cloud Firestore sync for Simy Study.
 *
 * Automatically activates once `google-services.json` is placed in the project root
 * with Email/Password Authentication and Cloud Firestore enabled in Firebase Console.
 */
object FirebaseSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    var syncStatus by mutableStateOf("Idle")
        private set

    fun isReady(ctx: Context): Boolean =
        runCatching { FirebaseApp.getApps(ctx).isNotEmpty() }.getOrDefault(false)

    suspend fun sendPasswordReset(ctx: Context, email: String): String? = withContext(Dispatchers.IO) {
        if (!isReady(ctx)) return@withContext "Firebase not configured yet."
        runCatching {
            FirebaseAuth.getInstance().sendPasswordResetEmail(email).await()
            null
        }.getOrElse { it.localizedMessage ?: "Could not send reset email." }
    }

    /** Merge local Guest progress (days, total, tasks, flashcards) into the signed-in profile. */
    fun mergeGuestIntoCurrent(m: Study) {
        if (m.email.isBlank()) return
        val guestPrefs = m.accounts.profile("")
        val userPrefs = m.prefs
        val editor = userPrefs.edit()
        var changed = false

        guestPrefs.all.forEach { (k, v) ->
            if (k.startsWith("day:") && v is Number) {
                val merged = maxOf(userPrefs.getInt(k, 0), v.toInt())
                if (merged != userPrefs.getInt(k, 0)) {
                    editor.putInt(k, merged)
                    changed = true
                }
            }
        }
        val gTotal = guestPrefs.getInt("total", 0)
        if (gTotal > m.total) {
            m.total = gTotal
            editor.putInt("total", gTotal)
            changed = true
        }
        val guestRows = runCatching { JSONArray(guestPrefs.getString("data", "[]") ?: "[]") }.getOrNull()
        if (guestRows != null && guestRows.length() > 0) {
            val userRows = runCatching { JSONArray(m.data) }.getOrElse { JSONArray() }
            val existingIds = mutableSetOf<String>()
            for (i in 0 until userRows.length()) {
                userRows.optJSONObject(i)?.optString("rowId")?.takeIf { it.isNotBlank() }?.let { existingIds.add(it) }
            }
            var added = 0
            for (i in 0 until guestRows.length()) {
                val obj = guestRows.optJSONObject(i) ?: continue
                val id = obj.optString("rowId")
                if (id.isBlank() || id !in existingIds) {
                    userRows.put(obj)
                    if (id.isNotBlank()) existingIds.add(id)
                    added++
                }
            }
            if (added > 0) {
                m.data = userRows.toString()
                editor.putString("data", m.data)
                changed = true
            }
        }
        if (changed) {
            editor.apply()
            m.studied = userPrefs.getInt("day:${m.today}", 0)
            m.tick()
            pushAsync(m)
        }
    }

    private fun uid(ctx: Context,email:String): String? {
        if(!isReady(ctx) || email.isBlank()) return null
        val user=FirebaseAuth.getInstance().currentUser ?: return null
        return user.uid.takeIf { user.email.equals(email,true) }
    }
    private var generation=0L

    suspend fun authenticate(
        ctx: Context,
        email: String,
        password: String,
        create: Boolean,
        name: String
    ): String? = withContext(Dispatchers.IO) {
        if (!isReady(ctx)) return@withContext "Firebase not configured yet. Add google-services.json."
        runCatching {
            val auth = FirebaseAuth.getInstance()
            if (create) {
                auth.createUserWithEmailAndPassword(email, password).await()
            } else {
                auth.signInWithEmailAndPassword(email, password).await()
            }
            null
        }.getOrElse { it.localizedMessage ?: "Authentication failed." }
    }

    fun signOut(ctx: Context) {
        if (isReady(ctx)) {
            runCatching { FirebaseAuth.getInstance().signOut() }
            runCatching {
                val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()
                GoogleSignIn.getClient(ctx, gso).signOut()
            }
        }
    }

    fun googleSignInIntent(ctx: Context): Intent? {
        if (!isReady(ctx)) return null
        val resId = ctx.resources.getIdentifier("default_web_client_id", "string", ctx.packageName)
        if (resId == 0) return null
        val clientId = ctx.getString(resId)
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(clientId)
            .requestEmail()
            .build()
        return GoogleSignIn.getClient(ctx, gso).signInIntent
    }

    suspend fun signInWithGoogleToken(idToken: String): Result<Pair<String, String>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cred = GoogleAuthProvider.getCredential(idToken, null)
                val user = FirebaseAuth.getInstance().signInWithCredential(cred).await().user
                    ?: error("Google sign-in failed.")
                val email = user.email?.trim()?.lowercase() ?: user.uid
                val displayName = user.displayName?.trim().orEmpty()
                email to displayName
            }
        }

    fun pushAsync(m: Study) {
        val ctx = m.getApplication<android.app.Application>()
        if (m.email.isBlank() || uid(ctx,m.email) == null) return
        scope.launch { runCatching { push(m) } }
    }

    fun pullAsync(m: Study) {
        val ctx = m.getApplication<android.app.Application>()
        if (m.email.isBlank() || uid(ctx,m.email) == null) return
        scope.launch { runCatching { pull(m) } }
    }

    suspend fun push(m: Study) {
        val ctx = m.getApplication<android.app.Application>()
        val userId = uid(ctx,m.email) ?: return
        val prefs = m.prefs
        val revision=++generation
        val days = mutableMapOf<String, Long>()
        prefs.all.forEach { (k, v) ->
            if (k.startsWith("day:") && v is Number) {
                days[k.removePrefix("day:")] = v.toLong()
            }
        }
        val payload = hashMapOf(
            "email" to m.email,
            "name" to m.name,
            "tagline" to (prefs.getString("tagline", "Student · Dream Big ✨") ?: "Student · Dream Big ✨"),
            "avatar" to m.avatar,
            "theme" to m.theme,
            "wall" to m.wall,
            "goalMinutes" to m.goalMinutes,
            "total" to m.total,
            "items" to m.data,
            "days" to days,
            "updatedAt" to System.currentTimeMillis()
        )
        syncStatus = "Syncing…"
        runCatching {
            FirebaseFirestore.getInstance()
                .collection("users")
                .document(userId)
                .set(payload, SetOptions.merge())
                .await()
            if(revision==generation && uid(ctx,m.email)==userId)syncStatus = "Synced"
        }.onFailure {
            syncStatus = "Offline"
        }
    }

    suspend fun pull(m: Study) {
        val ctx = m.getApplication<android.app.Application>()
        val userId = uid(ctx,m.email) ?: return
        syncStatus = "Syncing…"
        val revision=++generation
        val snap = runCatching {
            FirebaseFirestore.getInstance()
                .collection("users")
                .document(userId)
                .get()
                .await()
        }.getOrElse {
            syncStatus = "Offline"
            return
        }
        if(revision!=generation || uid(ctx,m.email)!=userId)return
        if (!snap.exists()) {
            push(m)
            return
        }
        withContext(Dispatchers.Main) {
            val prefs = m.prefs
            val editor = prefs.edit()
            snap.getString("name")?.takeIf { it.isNotBlank() }?.let {
                m.name = it
                editor.putString("name", it)
            }
            snap.getString("tagline")?.takeIf { it.isNotBlank() }?.let {
                editor.putString("tagline", it)
            }
            snap.getLong("avatar")?.toInt()?.coerceIn(-1, 8)?.let {
                m.avatar = it
                editor.putInt("avatar", it)
            }
            snap.getLong("theme")?.toInt()?.coerceIn(palettes.indices)?.let {
                m.theme = it
                editor.putInt("theme", it)
            }
            snap.getLong("wall")?.toInt()?.coerceIn(0,5)?.let {
                m.wall = it
                editor.putInt("wall", it)
            }
            snap.getLong("goalMinutes")?.toInt()?.coerceIn(30, 960)?.let {
                m.goalMinutes = it
                editor.putInt("goalMinutes", it)
            }
            snap.getLong("total")?.toInt()?.let { cloudTotal ->
                val mergedTotal = maxOf(m.total, cloudTotal)
                m.total = mergedTotal
                editor.putInt("total", mergedTotal)
            }
            snap.getString("items")?.takeIf { raw -> runCatching { JSONArray(raw) }.isSuccess }?.let {
                m.data = it
                editor.putString("data", it)
            }
            @Suppress("UNCHECKED_CAST")
            (snap.get("days") as? Map<*, *>)?.forEach { (dateStr, mins) ->
                if(dateStr !is String || mins !is Number)return@forEach
                val key = "day:$dateStr"
                val merged = maxOf(prefs.getInt(key, 0), mins.toInt())
                editor.putInt(key, merged)
            }
            editor.apply()
            m.studied = prefs.getInt("day:${m.today}", 0)
            m.tick()
            syncStatus = "Synced"
        }
    }
}
