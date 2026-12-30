package app.simy.study

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material3.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

// Gemini API key loaded from local.properties via BuildConfig (not hardcoded in source).
private val GEMINI_API_KEY: String get() = BuildConfig.GEMINI_API_KEY

internal fun summarizeNotes(notes:String,limit:Int):String {
    val sentences=notes.trim().split(Regex("(?<=[.!?।])\\s+|\\n+")).filter { it.isNotBlank() }
    val terms=sentences.map { sentence ->
        sentence.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.length>3 }.toSet()
    }
    val frequency=terms.flatten().groupingBy { it }.eachCount()
    val ranked=terms.indices.sortedByDescending { i ->
        terms[i].sumOf { frequency.getValue(it)-1 }.toDouble()/kotlin.math.sqrt(terms[i].size.coerceAtLeast(1).toDouble())
    }
    var budget=limit.coerceIn(10,1000)
    val picks=sortedMapOf<Int,String>()
    for(i in ranked) {
        val words=sentences[i].split(Regex("\\s+"))
        if(words.size<=budget) {
            picks[i]=sentences[i]
            budget-=words.size
        } else if(picks.isEmpty()) return words.take(budget).joinToString(" ")+"…"
        if(budget==0) break
    }
    return picks.values.joinToString(" ")
}


private fun scaledInput(ctx:Context,uri:Uri,maxSize:Int):android.graphics.Bitmap? {
    val options=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,options) }
    if(options.outWidth<=0 || options.outHeight<=0)return null
    while(maxOf(options.outWidth,options.outHeight)/options.inSampleSize.coerceAtLeast(1)>maxSize*2)
        options.inSampleSize=options.inSampleSize.coerceAtLeast(1)*2
    options.inJustDecodeBounds=false
    return ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,options) }
}


private fun encodeImageBase64(ctx: Context, uri: Uri): String? = runCatching {
    val raw = scaledInput(ctx,uri,1280) ?: return null
    val maxSide = 1280
    val scale = maxOf(raw.width, raw.height).let { if (it > maxSide) maxSide.toFloat() / it else 1f }
    val scaled = if (scale < 1f) Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true) else raw
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}.getOrNull()

private suspend fun askSimyBuddy(ctx: Context, question: String, imageUri: Uri?, wordLimit: Int): String =
    withContext(Dispatchers.IO) {
        val safeWords = wordLimit.coerceIn(10, 1000)
        if (GEMINI_API_KEY.isBlank()) {
            return@withContext if(imageUri!=null) "Image answers need an online assistant. Paste text for an offline summary."
                else summarizeNotes(question,safeWords)
        }
        runCatching {
            val safetyRule = "First check if the user's image or text contains inappropriate, explicit, NSFW, violent, hateful, or harmful content. " +
                "If it does, respond with ONLY the exact phrase: Inappropriate user input. " +
                "Otherwise, if it is a genuine study question, answer it clearly and concisely. " +
                "STRICT WORD LIMIT: Your entire answer MUST be at most $safeWords words (do not write more than $safeWords words, no extra headings or filler)."
            val promptText = if (question.isNotBlank()) {
                "$safetyRule\n\nQuestion:\n$question\n\nRemember: Maximum $safeWords words."
            } else {
                "$safetyRule\n\nRead the question in the attached screenshot and solve/answer it directly.\n\nRemember: Maximum $safeWords words."
            }
            val parts = JSONArray().put(JSONObject().put("text", promptText))
            if (imageUri != null) {
                encodeImageBase64(ctx, imageUri)?.let { b64 ->
                    parts.put(
                        JSONObject().put(
                            "inline_data",
                            JSONObject()
                                .put("mime_type", "image/jpeg")
                                .put("data", b64)
                        )
                    )
                }
            }
            val bodyBytes = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                .toString()
                .toByteArray(Charsets.UTF_8)

            val models = listOf("gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-flash-lite-latest")
            var text = ""
            var lastErr = ""
            var hitLimit = false
            for (model in models) {
                val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$GEMINI_API_KEY")
                    .openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("Content-Type", "application/json")
                    connectTimeout = 12000
                    readTimeout = 20000
                    doOutput = true
                }
                try {
                    conn.outputStream.use { it.write(bodyBytes) }
                    val code = conn.responseCode
                    if (code in 200..299) {
                        text = conn.inputStream.bufferedReader().use { it.readText() }
                        break
                    } else {
                        val errBody = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: "HTTP $code"
                        lastErr = errBody
                        if (code == 429 ||
                            errBody.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
                            errBody.contains("quota", ignoreCase = true) ||
                            errBody.contains("rate limit", ignoreCase = true) ||
                            errBody.contains("limit exceeded", ignoreCase = true)
                        ) {
                            hitLimit = true
                        }
                    }
                } catch (e: Exception) {
                    lastErr = e.localizedMessage ?: "Network error"
                } finally {
                    conn.disconnect()
                }
            }
            if (text.isBlank()) {
                return@runCatching if (hitLimit) "You are out of your limit" else "API error: $lastErr"
            }
            val root = JSONObject(text)
            val blockReason = root.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
            if (blockReason.isNotBlank() && blockReason != "BLOCK_REASON_UNSPECIFIED") {
                return@runCatching "Inappropriate user input"
            }
            val first = root.optJSONArray("candidates")?.optJSONObject(0)
                ?: return@runCatching "Inappropriate user input"
            val finishReason = first.optString("finishReason")
            if (finishReason == "SAFETY" || finishReason == "PROHIBITED_CONTENT" || finishReason == "IMAGE_SAFETY") {
                return@runCatching "Inappropriate user input"
            }
            val reply = first.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
                .orEmpty()
            if (reply.isBlank()) "Inappropriate user input"
            else if (reply.equals("inappropriate user input", ignoreCase = true) ||
                reply.equals("inappropriate user input.", ignoreCase = true)
            ) "Inappropriate user input"
            else {
                val words = reply.split(Regex("\\s+")).filter { it.isNotBlank() }
                if (words.size > safeWords) words.take(safeWords).joinToString(" ").trimEnd(',', ';', ':') + "…"
                else reply
            }
        }.getOrElse { "Could not fetch response: ${it.localizedMessage ?: "unknown error"}" }
    }

@Composable
private fun assistantFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = lavender.copy(alpha = 0.65f),
    unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
    focusedContainerColor = Color.White.copy(alpha = 0.06f),
    unfocusedContainerColor = Color.White.copy(alpha = 0.04f),
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    cursorColor = lavender
)

@Composable
fun ColumnScope.StudyAssistant(m: Study) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val tint = lavender
    val hue = purple
    val peach = Color(0xffe4bea0)

    // Simy Buddy state
    val clipboard = LocalClipboardManager.current
    var questionInput by remember { mutableStateOf("") }
    var lastQuestion by remember { mutableStateOf("") }
    var wordCountInput by remember { mutableStateOf("60") }
    var replyText by remember { mutableStateOf("") }
    var attachedUri by remember { mutableStateOf<Uri?>(null) }
    var loading by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var historyJson by remember(m.email) { mutableStateOf(m.prefs.getString("buddy_history", "[]") ?: "[]") }
    val history = remember(historyJson) {
        runCatching {
            val arr = JSONArray(historyJson)
            List(arr.length()) { arr.getJSONObject(it) }
        }.getOrDefault(emptyList())
    }
    fun saveHistory(q: String, a: String) {
        if (a.startsWith("API error:") || a == "Inappropriate user input") return
        val next = listOf(JSONObject().put("q", q).put("a", a)) + history
        val arr = JSONArray(next.take(10))
        historyJson = arr.toString()
        m.prefs.edit().putString("buddy_history", historyJson).apply()
    }

    val previewBitmap by produceState<Bitmap?>(null, attachedUri) {
        value = attachedUri?.let { uri ->
            withContext(Dispatchers.IO) {
                runCatching { scaledInput(ctx,uri,320) }.getOrNull()
            }
        }
    }
    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) attachedUri = uri }

    // Flashcards state
    val rows = m.items
    val flashcards = remember(rows) { rows.filter { it.has("answer") } }
    var cardQ by remember { mutableStateOf("") }
    var cardA by remember { mutableStateOf("") }
    var openCard by remember { mutableStateOf<JSONObject?>(null) }

    // TOP HALF: Simy Buddy Container
    Column(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .glass()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(peach.copy(0.16f))
                        .border(1.dp, peach.copy(0.30f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(17.dp), tint = peach)
                }
                Label(if(GEMINI_API_KEY.isBlank()) "Offline summary" else "Simy Buddy", 16, true)
            }
            if (history.isNotEmpty()) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(if (showHistory) tint.copy(0.18f) else Color.White.copy(0.07f))
                        .border(1.dp, if (showHistory) tint.copy(0.35f) else Color.White.copy(0.14f), CircleShape)
                        .clickable { showHistory = !showHistory }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.History, null, Modifier.size(14.dp), tint = if (showHistory) tint else soft)
                    Label(if (showHistory) "Back" else "History (${history.size})", 10, true, if (showHistory) tint else soft)
                }
            }
        }

        // Scrollable response area
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(0.045f))
                .border(1.dp, Color.White.copy(0.10f), RoundedCornerShape(16.dp))
                .padding(12.dp)
        ) {
            when {
                showHistory -> {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        history.forEach { item ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(0.06f))
                                    .border(1.dp, Color.White.copy(0.10f), RoundedCornerShape(12.dp))
                                    .clickable {
                                        lastQuestion = item.optString("q")
                                        replyText = item.optString("a")
                                        showHistory = false
                                    }
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    item.optString("q"),
                                    fontSize = 12.sp,
                                    color = tint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    item.optString("a"),
                                    fontSize = 11.5.sp,
                                    color = soft.copy(0.8f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                loading -> {
                    Row(
                        Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = tint
                        )
                        Label("Thinking…", 13, c = soft)
                    }
                }
                replyText.isBlank() -> {
                    Column(
                        Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Label(if(GEMINI_API_KEY.isBlank()) "Summarize your notes" else "Ask Simy Buddy", 13, true, soft)
                        Label("Upload a question screenshot or type below", 11, c = soft.copy(0.6f))
                    }
                }
                else -> {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            replyText,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = Color.White.copy(0.92f)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (lastQuestion.isNotBlank()) {
                                Row(
                                    Modifier
                                        .clip(CircleShape)
                                        .background(tint.copy(0.14f))
                                        .border(1.dp, tint.copy(0.28f), CircleShape)
                                        .clickable {
                                            val row = JSONObject()
                                                .put("text", lastQuestion)
                                                .put("answer", replyText)
                                            m.save(rows + row)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Rounded.BookmarkAdd, null, Modifier.size(13.dp), tint = tint)
                                    Label("Save to flashcards", 11, true, tint)
                                }
                            }
                            Row(
                                Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(0.08f))
                                    .border(1.dp, Color.White.copy(0.16f), CircleShape)
                                    .clickable {
                                        clipboard.setText(AnnotatedString(replyText))
                                        android.widget.Toast.makeText(ctx, "Copied!", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, Modifier.size(13.dp), tint = soft)
                                Label("Copy", 11, true, soft)
                            }
                        }
                    }
                }
            }
        }

        // Attached screenshot preview pill
        if (attachedUri != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(tint.copy(0.10f))
                    .border(1.dp, tint.copy(0.26f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                previewBitmap?.let { bmp ->
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Question screenshot",
                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)),
                        contentScale = ContentScale.Crop
                    )
                }
                Column(Modifier.weight(1f)) {
                    Label("Screenshot attached", 12, true, tint)
                    Label("Ready to send to Simy Buddy", 10, c = soft.copy(0.7f))
                }
                IconButton(
                    onClick = { attachedUri = null },
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(Icons.Rounded.Close, "Remove image", Modifier.size(16.dp), tint = soft)
                }
            }
        }

        // Gallery upload + Question input + Word Count + Send row
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (attachedUri != null) tint.copy(0.20f) else Color.White.copy(0.06f))
                    .border(
                        1.dp,
                        if (attachedUri != null) tint.copy(0.42f) else Color.White.copy(0.16f),
                        RoundedCornerShape(14.dp)
                    )
                    .clickable {
                        galleryPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.AddPhotoAlternate,
                    "Upload question screenshot",
                    Modifier.size(20.dp),
                    tint = if (attachedUri != null) tint else soft
                )
            }
            OutlinedTextField(
                value = questionInput,
                onValueChange = { questionInput = it.take(4000) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Label(if(GEMINI_API_KEY.isBlank()) "Paste notes…" else "Type question…", 12, c = soft.copy(0.6f)) },
                shape = RoundedCornerShape(14.dp),
                colors = assistantFieldColors()
            )
            OutlinedTextField(
                value = wordCountInput,
                onValueChange = { txt -> wordCountInput = txt.filter { it.isDigit() }.take(4) },
                modifier = Modifier.width(64.dp),
                singleLine = true,
                placeholder = { Label("Words", 11, c = soft.copy(0.6f)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(14.dp),
                colors = assistantFieldColors()
            )
            val canSend = (questionInput.isNotBlank() || attachedUri != null) && !loading
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (canSend) Brush.linearGradient(listOf(lerp(hue, Color.White, 0.28f), hue))
                        else Brush.linearGradient(listOf(Color.White.copy(0.08f), Color.White.copy(0.06f)))
                    )
                    .border(
                        1.dp,
                        if (canSend) Color.White.copy(0.35f) else Color.White.copy(0.12f),
                        RoundedCornerShape(14.dp)
                    )
                    .clickable(enabled = canSend) {
                        val q = questionInput.trim()
                        val img = attachedUri
                        val w = wordCountInput.toIntOrNull() ?: 60
                        lastQuestion = q.ifBlank { "Screenshot question" }
                        questionInput = ""
                        attachedUri = null
                        loading = true
                        scope.launch {
                            val ans = askSimyBuddy(ctx, q, img, w)
                            replyText = ans
                            showHistory = false
                            saveHistory(lastQuestion, ans)
                            loading = false
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Send,
                    "Ask Simy Buddy",
                    Modifier.size(19.dp),
                    tint = if (canSend) Color(0xff141720) else soft.copy(0.5f)
                )
            }
        }
    }

    // BOTTOM HALF: Flashcards Container
    Column(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .glass()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(tint.copy(0.16f))
                        .border(1.dp, tint.copy(0.30f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Style, null, Modifier.size(17.dp), tint = tint)
                }
                Column {
                    Label("Flashcards", 16, true)
                    Label("Tap to flip · expand for long answers", 10, c = soft.copy(0.7f))
                }
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(tint.copy(0.16f))
                    .border(1.dp, tint.copy(0.30f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Label("${flashcards.size}", 12, true, tint)
            }
        }

        // Question + Answer input row ABOVE the cards
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = cardQ,
                onValueChange = { cardQ = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Label("Question", 12, c = soft.copy(0.6f)) },
                shape = RoundedCornerShape(14.dp),
                colors = assistantFieldColors()
            )
            OutlinedTextField(
                value = cardA,
                onValueChange = { cardA = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Label("Answer", 12, c = soft.copy(0.6f)) },
                shape = RoundedCornerShape(14.dp),
                colors = assistantFieldColors()
            )
            val canAdd = cardQ.isNotBlank() && cardA.isNotBlank()
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (canAdd) Brush.linearGradient(listOf(lerp(hue, Color.White, 0.28f), hue))
                        else Brush.linearGradient(listOf(Color.White.copy(0.08f), Color.White.copy(0.06f)))
                    )
                    .border(
                        1.dp,
                        if (canAdd) Color.White.copy(0.35f) else Color.White.copy(0.12f),
                        RoundedCornerShape(14.dp)
                    )
                    .clickable(enabled = canAdd) {
                        val row = JSONObject()
                            .put("text", cardQ.trim())
                            .put("answer", cardA.trim())
                        m.save(rows + row)
                        cardQ = ""
                        cardA = ""
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Add,
                    "Add flashcard",
                    tint = if (canAdd) Color(0xff141720) else soft.copy(0.5f)
                )
            }
        }

        // Square flippable flashcards BELOW the inputs
        if (flashcards.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Label("No flashcards yet", 13, true, soft)
                    Label("Add one above or save a summary", 11, c = soft.copy(0.6f))
                }
            }
        } else {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val cardH = maxHeight.coerceIn(132.dp, 260.dp)
                val cardW = ((maxWidth - 10.dp) / 2f).coerceIn(142.dp, maxOf(164.dp, cardH))
                LazyRow(
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(flashcards, key = { it.getString("rowId") }) { row ->
                        var flipped by remember { mutableStateOf(false) }
                        val rotation by animateFloatAsState(
                            if (flipped) 180f else 0f,
                            tween(420),
                            label = "CardFlip"
                        )
                        val showBack = rotation > 90f

                        Box(
                            Modifier
                                .width(cardW)
                                .height(cardH)
                                .graphicsLayer {
                                    rotationY = rotation
                                    cameraDistance = 12f * density
                                }
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    if (showBack) Brush.linearGradient(
                                        listOf(hue.copy(0.24f), Color.White.copy(0.08f))
                                    ) else Brush.linearGradient(
                                        listOf(Color.White.copy(0.11f), Color.White.copy(0.05f))
                                    )
                                )
                                .border(
                                    1.dp,
                                    if (showBack) tint.copy(0.45f) else Color.White.copy(0.18f),
                                    RoundedCornerShape(20.dp)
                                )
                                .clickable { flipped = !flipped }
                                .padding(12.dp)
                        ) {
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        rotationY = if (showBack) 180f else 0f
                                    },
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        Modifier
                                            .size(24.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (showBack) peach.copy(0.20f) else tint.copy(0.18f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Label(if (showBack) "A" else "Q", 11, true, if (showBack) peach else tint)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        IconButton(
                                            onClick = { openCard = row },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.OpenInFull,
                                                "Expand",
                                                Modifier.size(14.dp),
                                                tint = tint.copy(0.85f)
                                            )
                                        }
                                        IconButton(
                                            onClick = { m.save(rows - row) },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.DeleteOutline,
                                                "Delete",
                                                Modifier.size(16.dp),
                                                tint = soft.copy(0.7f)
                                            )
                                        }
                                    }
                                }

                                Box(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState()),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        if (showBack) row.optString("answer") else row.optString("text"),
                                        fontSize = if (showBack) 12.5.sp else 13.5.sp,
                                        lineHeight = 18.sp,
                                        color = if (showBack) tint else Color.White,
                                        textAlign = if (showBack) TextAlign.Start else TextAlign.Center
                                    )
                                }

                                Label(
                                    if (showBack) "Tap for question" else "Tap to reveal",
                                    10,
                                    c = soft.copy(0.55f),
                                    align = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Full-view glass dialog for long questions & answers
    openCard?.let { card ->
        Dialog(onDismissRequest = { openCard = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .glass()
                    .background(Color(0xff141720).copy(alpha = 0.85f))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Style, null, Modifier.size(18.dp), tint = tint)
                        Label("Flashcard", 16, true)
                    }
                    IconButton(onClick = { openCard = null }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, "Close", Modifier.size(18.dp), tint = soft)
                    }
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(0.06f))
                            .border(1.dp, Color.White.copy(0.12f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Label("QUESTION", 10, true, tint)
                        Text(
                            card.optString("text"),
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = Color.White
                        )
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(hue.copy(0.16f))
                            .border(1.dp, tint.copy(0.32f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Label("ANSWER", 10, true, peach)
                        Text(
                            card.optString("answer"),
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            color = tint
                        )
                    }
                }
            }
        }
    }
}
