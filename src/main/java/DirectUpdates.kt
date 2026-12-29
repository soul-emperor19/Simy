package app.simy.study

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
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

private suspend fun downloadApk(
    ctx:Context,
    url:String,
    onProgress:(downloaded:Long,total:Long)->Unit
):File=withContext(Dispatchers.IO){
    check(allowedLink(url)){ "Untrusted update URL" }
    val dir=File(ctx.cacheDir,"updates").apply { mkdirs() }
    val target=File(dir,"Simy.apk")
    val part=File(dir,"Simy.apk.part")
    if(part.exists())part.delete()

    val conn=URL(url).openConnection() as HttpsURLConnection
    try {
        conn.setRequestProperty("User-Agent","Simy-Android/"+BuildConfig.VERSION_NAME)
        conn.connectTimeout=15000
        conn.readTimeout=30000
        conn.instanceFollowRedirects=true
        check(conn.responseCode in 200..299){ "HTTP ${conn.responseCode}" }
        val total=conn.contentLengthLong
        var copied=0L
        var lastEmit=0L
        conn.inputStream.use { input ->
            part.outputStream().use { output ->
                val buf=ByteArray(32*1024)
                while(true){
                    currentCoroutineContext().ensureActive()
                    val read=input.read(buf)
                    if(read<=0)break
                    output.write(buf,0,read)
                    copied+=read
                    val now=System.currentTimeMillis()
                    if(now-lastEmit>80L || copied==total){
                        lastEmit=now
                        withContext(Dispatchers.Main){ onProgress(copied,total) }
                    }
                }
            }
        }
        check(part.length()>0L){ "Empty download" }
        if(target.exists())target.delete()
        check(part.renameTo(target)){ "Could not save update file" }
        target
    }catch(e:Exception){
        part.delete()
        throw e
    }finally{
        conn.disconnect()
    }
}

private fun launchInstaller(ctx:Context,apk:File):Boolean {
    if(!ctx.packageManager.canRequestPackageInstalls()){
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return false
    }
    val uri=FileProvider.getUriForFile(ctx,"${ctx.packageName}.fileprovider",apk)
    val install=Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri,"application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching { ctx.startActivity(install); true }.getOrDefault(false)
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
    var downloading by remember {mutableStateOf(false)}
    var dlJob by remember {mutableStateOf<Job?>(null)}
    var dlBytes by remember {mutableLongStateOf(0L)}
    var dlTotal by remember {mutableLongStateOf(-1L)}
    var dlError by remember {mutableStateOf("")}
    var downloadedApk by remember {mutableStateOf<File?>(null)}
    var needsInstallPerm by remember {mutableStateOf(false)}

    fun refresh(manual:Boolean){
        if(loading || downloading)return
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
                    if(manual || prefs.getInt("later",0)<build.code){
                        dlError=""
                        downloadedApk=null
                        needsInstallPerm=false
                        prompt=build
                    }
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

    fun startDownload(build:PublishedBuild){
        if(downloading)return
        downloading=true
        dlError=""
        dlBytes=0L
        dlTotal=-1L
        needsInstallPerm=false
        dlJob=scope.launch {
            try {
                val apk=downloadApk(host,build.url){ done,total ->
                    dlBytes=done
                    dlTotal=total
                }
                downloadedApk=apk
                val launched=launchInstaller(host,apk)
                if(launched){
                    prompt=null
                } else {
                    needsInstallPerm=true
                }
            }catch(e:CancellationException){
                throw e
            }catch(e:Exception){
                dlError=e.localizedMessage ?: "Download failed. Please retry."
            }finally{
                downloading=false
                dlJob=null
            }
        }
    }

    DisposableEffect(host){
        actions.check={refresh(true)}
        val observer=LifecycleEventObserver {_,event->
            if(event==Lifecycle.Event.ON_RESUME){
                val ready=downloadedApk
                if(needsInstallPerm && ready!=null && host.packageManager.canRequestPackageInstalls()){
                    needsInstallPerm=false
                    if(launchInstaller(host,ready))prompt=null
                } else {
                    refresh(false)
                }
            }
        }
        host.lifecycle.addObserver(observer)
        onDispose {host.lifecycle.removeObserver(observer)}
    }

    CompositionLocalProvider(LocalUpdates provides actions){content()}

    prompt?.let { build ->
        fun dismiss(){
            dlJob?.cancel()
            downloading=false
            dlError=""
            needsInstallPerm=false
            prefs.edit().putInt("later",build.code).apply()
            prompt=null
        }
        AlertDialog(
            onDismissRequest={ if(!downloading) dismiss() },
            title={ Text("Simy ${build.tag} is ready") },
            text={
                Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                    when {
                        downloading -> {
                            val progress=if(dlTotal>0)(dlBytes.toFloat()/dlTotal).coerceIn(0f,1f) else -1f
                            val mbDone=String.format(java.util.Locale.ROOT,"%.1f",dlBytes/1048576f)
                            val txt=if(dlTotal>0){
                                val mbTotal=String.format(java.util.Locale.ROOT,"%.1f",dlTotal/1048576f)
                                "Downloading update… $mbDone / $mbTotal MB (${(progress*100).toInt()}%)"
                            } else "Downloading update… $mbDone MB"
                            Text(txt)
                            if(progress>=0f) LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth())
                            else LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
                        }
                        needsInstallPerm -> {
                            Text("Allow “Install unknown apps” for Simy to finish installing the update. Once allowed, the installer will open automatically.")
                        }
                        dlError.isNotEmpty() -> {
                            Text("Download failed: $dlError")
                        }
                        downloadedApk!=null -> {
                            Text("Update downloaded and ready to install.")
                        }
                        else -> {
                            Text("Download and install the latest update right inside Simy.")
                        }
                    }
                }
            },
            dismissButton={
                TextButton({ dismiss() }){ Text(if(downloading)"Cancel" else "Later") }
            },
            confirmButton={
                when {
                    downloading -> {}
                    needsInstallPerm -> {
                        TextButton({
                            downloadedApk?.let { if(launchInstaller(host,it)) prompt=null }
                        }){ Text("Allow install") }
                    }
                    downloadedApk!=null -> {
                        TextButton({
                            downloadedApk?.let { if(launchInstaller(host,it)) prompt=null }
                        }){ Text("Install now") }
                    }
                    else -> {
                        TextButton({ startDownload(build) }){
                            Text(if(dlError.isNotEmpty())"Retry" else "Update now")
                        }
                    }
                }
            }
        )
    }
}

internal fun allowedLink(link:String)=link.startsWith(RELEASES) &&
    tagPattern.matches(link.removePrefix(RELEASES).removeSuffix("/Simy.apk")) && link.endsWith("/Simy.apk")
