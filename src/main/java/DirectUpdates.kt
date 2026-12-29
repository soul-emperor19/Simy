package app.simy.study

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val REPO="soul-emperor19/Simy"
private const val RELEASES="https://github.com/$REPO/releases/download/"
private val tagPattern=Regex("""v1\.([0-9]{1,9})""")
internal data class PublishedBuild(val tag:String,val code:Int){
    val url get()="$RELEASES$tag/Simy.apk"
}

internal fun parseRelease(json:JSONObject):PublishedBuild? {
    if(json.optBoolean("draft") || json.optBoolean("prerelease"))return null
    val tag=json.optString("tag_name")
    val number=tagPattern.matchEntire(tag)?.groupValues?.get(1)?.toIntOrNull() ?: return null
    val build=PublishedBuild(tag,number+1)
    val assets=json.optJSONArray("assets") ?: return null
    return build.takeIf {
        (0 until assets.length()).any { index ->
            val asset=assets.optJSONObject(index) ?: return@any false
            asset.optString("name")=="Simy.apk" && asset.optString("state")=="uploaded" &&
                asset.optLong("size")>0 && asset.optString("browser_download_url")==build.url
        }
    }
}

internal suspend fun latestBuild():PublishedBuild?=withContext(Dispatchers.IO){
    val conn=URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpsURLConnection
    try {
        conn.setRequestProperty("Accept","application/vnd.github+json")
        conn.setRequestProperty("User-Agent","Simy-Android/"+BuildConfig.VERSION_NAME)
        conn.connectTimeout=8000
        conn.readTimeout=10000
        conn.instanceFollowRedirects=false
        check(conn.responseCode==200)
        parseRelease(JSONObject(conn.inputStream.bufferedReader().use {it.readText()}))
    }finally{conn.disconnect()}
}

class UpdateActions {
    var check:()->Unit={}
    var label by mutableStateOf("Check for updates")
}
val LocalUpdates=staticCompositionLocalOf {UpdateActions()}

@Composable fun DirectUpdates(content:@Composable ()->Unit){
    val host=LocalActivity.current as? androidx.activity.ComponentActivity ?: return content()
    val prefs=remember {host.getSharedPreferences("github_releases",0)}
    val scope=rememberCoroutineScope()
    val actions=remember {UpdateActions()}
    var prompt by remember {mutableStateOf<PublishedBuild?>(null)}
    var loading by remember {mutableStateOf(false)}
    fun refresh(manual:Boolean){
        if(loading)return
        val since=System.currentTimeMillis()-prefs.getLong("checked",0)
        if(!manual && since in 0L until 900000L && prefs.getInt("code",0)<=BuildConfig.VERSION_CODE)return
        loading=true
        actions.label="Checking…"
        scope.launch{
            try{
                val build=latestBuild() ?: error("No published APK")
                prefs.edit().putLong("checked",System.currentTimeMillis()).putInt("code",build.code).apply()
                if(build.code>BuildConfig.VERSION_CODE){
                    actions.label="Update to "+build.tag
                    if(manual || prefs.getInt("later",0)<build.code)prompt=build
                }else{
                    actions.label="Check for updates"
                    if(manual)Toast.makeText(host,"Simy is up to date",Toast.LENGTH_SHORT).show()
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){
                actions.label="Check for updates"
                if(manual)Toast.makeText(host,"Couldn’t check GitHub. Try again later.",Toast.LENGTH_SHORT).show()
            }finally{loading=false}
        }
    }
    DisposableEffect(host){
        actions.check={refresh(true)}
        val observer=LifecycleEventObserver {_,event->if(event==Lifecycle.Event.ON_RESUME)refresh(false)}
        host.lifecycle.addObserver(observer)
        onDispose {host.lifecycle.removeObserver(observer)}
    }
    CompositionLocalProvider(LocalUpdates provides actions){content()}
    prompt?.let { build ->
        fun dismiss(){prefs.edit().putInt("later",build.code).apply();prompt=null}
        AlertDialog(onDismissRequest={dismiss()},title={Text("Simy "+build.tag+" is ready")},
            text={Text("Download the latest APK from GitHub, then open it to confirm the update in Android.")},
            dismissButton={TextButton({dismiss()}){Text("Later")}},
            confirmButton={TextButton({
                runCatching{ host.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(build.url))) }
                    .onSuccess{dismiss()}.onFailure{Toast.makeText(host,"No browser available",Toast.LENGTH_SHORT).show()}
            }){Text("Download APK")}})
    }
}

internal fun allowedLink(link:String)=link.startsWith(RELEASES) &&
    tagPattern.matches(link.removePrefix(RELEASES).removeSuffix("/Simy.apk")) && link.endsWith("/Simy.apk")
