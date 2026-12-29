package app.simy.study

import android.app.*
import android.content.*
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import com.google.firebase.messaging.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

internal val OWNER=BuildConfig.ADMIN_EMAIL
internal const val TOPIC="simy_announcements"
private fun Context.options()=getSharedPreferences(TOPIC,0)
private fun Context.channel():NotificationManager=getSystemService(NotificationManager::class.java).also {
    it.createNotificationChannel(NotificationChannel(TOPIC,"Simy announcements",NotificationManager.IMPORTANCE_HIGH))
}

class Announcements:FirebaseMessagingService(){
    override fun onNewToken(token:String){
        super.onNewToken(token)
        if(options().getBoolean("enabled",false)){
            FirebaseMessaging.getInstance().subscribeToTopic(TOPIC)
        }
    }
    override fun onMessageReceived(message:RemoteMessage){
        if(message.from!="/topics/$TOPIC" && message.data["privateTest"]!="true")return
        showNews(this,message.data)
    }
}

internal fun showNews(context:Context,data:Map<String,String>){
    with(context){
        if(!options().getBoolean("enabled",false) && data["privateTest"]!="true")return
        val id=data["id"] ?: return
        if(options().getString("last","")==id)return
        options().edit().putString("last",id).apply()

        val title=data["title"] ?: return
        val body=data["body"] ?: return
        val manager=channel()
        if(!manager.areNotificationsEnabled())return
        val open=PendingIntent.getActivity(this,438,Intent(this,MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note=Notification.Builder(this,TOPIC).setSmallIcon(R.drawable.ic_simy_notification)
            .setColor(0xff9771e8.toInt())
            .setContentTitle(title).setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
            .setContentIntent(open).setAutoCancel(true).build()
        try {manager.notify(data["id"],438,note)} catch(_:SecurityException){}
    }
}

@Composable fun AnnouncementOption(){
    val ctx=LocalContext.current
    if(!FirebaseSync.isReady(ctx))return
    LaunchedEffect(ctx){ctx.channel()}
    var enabled by remember { mutableStateOf(ctx.options().getBoolean("enabled",false)) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    fun change(on:Boolean){
        if(on && !ctx.channel().areNotificationsEnabled()){
            status="Enable notifications in Android settings first."
            return
        }
        busy=true
        status="Saving…"
        val messaging=FirebaseMessaging.getInstance()
        val task=if(on)messaging.subscribeToTopic(TOPIC) else messaging.unsubscribeFromTopic(TOPIC)
        task.addOnCompleteListener {
            busy=false
            if(it.isSuccessful){
                enabled=on
                ctx.options().edit().putBoolean("enabled",on).apply()
            }
            status=if(it.isSuccessful)"" else "Couldn’t sync this setting. Check your connection."
        }
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){
        if(it)change(true) else status="Notification permission denied."
    }
    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            Label("Announcements",16,true)
            Label(status.ifEmpty { "Optional news from Simy on this device" },12,c=soft)
        }
        Switch(enabled,{on->
            if(on && Build.VERSION.SDK_INT>=33)permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            else change(on)
        },enabled=!busy)
    }
}

@Composable fun AdminPanel(m:Study){
    val ctx=LocalContext.current
    if(!FirebaseSync.isReady(ctx) || !m.email.equals(OWNER,true))return
    val auth=remember { FirebaseAuth.getInstance() }
    var user by remember { mutableStateOf(auth.currentUser) }
    DisposableEffect(auth){
        val listener=FirebaseAuth.AuthStateListener { user=it.currentUser }
        auth.addAuthStateListener(listener)
        onDispose {auth.removeAuthStateListener(listener)}
    }
    val account=user ?: return
    if(account.email!=OWNER)return
    val scope=rememberCoroutineScope()
    var verified by remember(account.uid){mutableStateOf(false)}
    var status by remember(account.uid){mutableStateOf("")}
    var busy by remember { mutableStateOf(false) }
    suspend fun refresh(){
        busy=true
        status="Checking your account…"
        runCatching {
            account.reload().await()
            val token=account.getIdToken(true).await()
            verified=account.isEmailVerified && token.claims["email_verified"]==true &&
                token.claims["email"]==OWNER && auth.currentUser?.uid==account.uid
            status=if(verified)"" else "Verify your email to continue."
        }.onFailure{status="Couldn’t verify your session. Check your connection."}
        busy=false
    }
    LaunchedEffect(account.uid){refresh()}
    if(!verified){
        Label(status,13,c=soft)
        if(!busy)Row {
            if(!account.isEmailVerified) TextButton({
                account.sendEmailVerification().addOnCompleteListener {
                    status=if(it.isSuccessful)"Check your inbox, then refresh." else "Couldn’t send verification."
                }
            }){Text("Verify email")}
            TextButton({scope.launch { refresh() }}){Text("Refresh")}
        }
        return
    }
    var title by remember {mutableStateOf("")}
    var body by remember {mutableStateOf("")}
    var update by remember {mutableStateOf(false)}
    val release=currentRelease(update)
    val link=release?.url.orEmpty()
    val code=release?.code?.toString().orEmpty()
    val valid= !update || release!=null
    val host=androidx.activity.compose.LocalActivity.current
    var privateTest by remember {mutableStateOf(false)}
    var checking by remember {mutableStateOf(true)}
    val connect=rememberOwnerAuthorization(account.uid,authorized={bearer->
        scope.launch {
            val probe=checking
            var published=false
            try {
                val data=mutableMapOf("title" to if(probe)"Simy" else title.trim(),
                    "body" to if(probe)"Validation only" else body.trim(),"id" to java.util.UUID.randomUUID().toString())
                if(update && !probe){
                    data["code"]=code
                    data["link"]=link.trim()
                }
                status="Checking push access…"
                pushFromOwner(account.uid,bearer,data,true)
                if(privateTest){
                    val device=FirebaseMessaging.getInstance().token.await()
                    data["privateTest"]="true"
                    data["body"]="Push is working on this phone."
                    status="Sending a private test to this phone…"
                    ctx.channel()
                    host?.moveTaskToBack(true)
                    kotlinx.coroutines.delay(3500)
                    pushFromOwner(account.uid,bearer,data,false,device)
                    status="Firebase accepted the private test."
                }else if(probe)status="Connected · Firebase accepted the test. No messages sent."
                else {
                    status="Publishing…"
                    val db=FirebaseFirestore.getInstance()
                    val payload=mutableMapOf<String,Any>()
                    payload.putAll(data)
                    payload["at"]=FieldValue.serverTimestamp()
                    val batch=db.batch()
                    if(update){
                        payload["code"]=code.toInt()
                        batch.set(db.document("simyNews/latest"),payload)
                    }
                    batch.set(db.document("simyNews/announcement"),payload)
                    batch.set(db.collection("simyHistory").document(data.getValue("id")),payload)
                    batch.commit().await()
                    published=true
                    pushFromOwner(account.uid,bearer,data,false)
                    status="Push accepted by Firebase."
                    title="";body="";update=false
                }
            }catch(e:Exception){
                status=(if(published)"Posted in app. Push not confirmed. " else "")+
                    ((e as? PushProblem)?.reason ?: "Check the network, permission and 15-second send interval.")
            }finally{busy=false;privateTest=false}
        }
    },failed={status=it;busy=false;privateTest=false})
    var confirm by remember {mutableStateOf(false)}
    Column(Modifier.fillMaxWidth().glass().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Label("Admin · Announcements",17,true)
        HistoryButton()
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            OutlinedButton({busy=true;privateTest=false;checking=true;status="Authorizing…";connect()},enabled=!busy){Text("Connect push")}
            TextButton({busy=true;privateTest=true;checking=true;status="Checking…";connect()},enabled=!busy){Text("Test phone")}
        }
        if(status.isNotEmpty())Label(status,13,c=soft)
        Label("Send to everyone who opted in.",13,c=soft)
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            Box(Modifier.weight(1f)){ Label("Attach app update",14,true) }
            Switch(update,{update=it},enabled=!busy)
        }
        if(update){
            Label(release?.let {"GitHub · "+it.tag+" · Simy.apk"} ?: "No release loaded. Toggle to retry.",12,c=soft)
        }
        OutlinedTextField(title,{title=it.take(60)},Modifier.fillMaxWidth(),singleLine=true,label={Text("Title")},enabled=!busy)
        OutlinedTextField(body,{body=it.take(300)},Modifier.fillMaxWidth(),minLines=2,maxLines=5,label={Text("Message")},enabled=!busy)
        Button({confirm=true},enabled=valid && !busy && title.isNotBlank() && body.isNotBlank()){Text("Review notification")}
    }
    if(confirm)AlertDialog(onDismissRequest={confirm=false},
        title={Text("Send to all subscribers?")},text={Text(title+"\n\n"+body+if(update)"\nBuild "+code+"\n"+link else "")},
        dismissButton={TextButton({confirm=false}){Text("Cancel")}},
        confirmButton={TextButton({
            confirm=false
            busy=true
            privateTest=false
            checking=false
            status="Authorizing…"
            connect()
        }){Text("Send")}})
}
