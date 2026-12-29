package app.simy.study

import android.accounts.Account
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val PERMISSION="https://www.googleapis.com/auth/firebase.messaging"
internal class PushProblem(val reason:String):Exception()

private fun verifyOwner(uid:String){
    val user=FirebaseAuth.getInstance().currentUser
    if(user==null || user.uid!=uid || !user.isEmailVerified || user.email!=OWNER)
        throw PushProblem("Sign in again with the verified administrator account.")
}

// Owner-authorized personal utility. No service account, refresh token or saved bearer.
@Composable internal fun rememberOwnerAuthorization(
    uid:String, authorized:(String)->Unit, failed:(String)->Unit
): ()->Unit {
    val host=LocalActivity.current
    val success by rememberUpdatedState(authorized)
    val fail by rememberUpdatedState(failed)
    val scope=rememberCoroutineScope()
    val client=remember(host){host?.let { Identity.getAuthorizationClient(it) }}
    fun complete(result:com.google.android.gms.auth.api.identity.AuthorizationResult){
        verifyOwner(uid)
        val token=result.accessToken
        if(token.isNullOrBlank() || PERMISSION !in result.grantedScopes)fail("Messaging permission was not granted.")
        else success(token)
    }
    val consent=rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()){ result ->
        if(result.resultCode!=android.app.Activity.RESULT_OK)fail("Google authorization cancelled.")
        else runCatching {complete(requireNotNull(client).getAuthorizationResultFromIntent(result.data))}
            .onFailure {fail("Could not confirm permission. Try Connect push again.")}
    }
    return {
        scope.launch {
            try {
                verifyOwner(uid)
                val request=AuthorizationRequest.builder().setAccount(Account(OWNER,"com.google"))
                    .setRequestedScopes(listOf(Scope(PERMISSION)))
                    .setOptOutIncludingGrantedScopes(true).build()
                val result=requireNotNull(client).authorize(request).await()
                if(result.hasResolution())consent.launch(IntentSenderRequest.Builder(requireNotNull(result.pendingIntent)).build())
                else complete(result)
            } catch(e:Exception){
                val code=(e as? com.google.android.gms.common.api.ApiException)?.statusCode
                fail("Google permission unavailable"+(code?.let{" ($it)"}?:"")+". Check the owner account and connection.")
            }
        }
    }
}

internal suspend fun pushFromOwner(uid:String,token:String,data:Map<String,String>,dry:Boolean,device:String?=null)=withContext(Dispatchers.IO) {
    verifyOwner(uid)
    val notice=JSONObject().put("title",data.getValue("title")).put("body",data.getValue("body"))
    val style=JSONObject().put("icon","ic_simy_notification").put("color","#9771E8")
        .put("channel_id",TOPIC).put("tag",data.getValue("id")).put("sound","default")
    val android=JSONObject().put("priority","HIGH").put("ttl","86400s").put("notification",style)
    val target=if(device==null) JSONObject().put("topic",TOPIC) else JSONObject().put("token",device)
    val message=target.put("notification",notice)
        .put("android",android).put("data",JSONObject(data))
    val bytes=JSONObject().put("validate_only",dry).put("message",message).toString().toByteArray()
    val conn=URL("https://fcm.googleapis.com/v1/projects/app-simy-study/messages:send").openConnection() as HttpsURLConnection
    try {
        conn.requestMethod="POST"
        conn.instanceFollowRedirects=false
        conn.connectTimeout=10000
        conn.readTimeout=15000
        conn.doOutput=true
        conn.setRequestProperty("Content-Type","application/json; charset=UTF-8")
        conn.setRequestProperty("Authorization","Bearer "+token)
        conn.outputStream.use { it.write(bytes) }
        when(val code=conn.responseCode){
            in 200..299 -> conn.inputStream.close()
            401,403 -> throw PushProblem("Google denied messaging access. Reconnect the Firebase project owner.")
            else -> throw PushProblem("Firebase rejected the push (HTTP $code).")
        }
    } finally {conn.disconnect()}
}
