package app.simy.study

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.provider.Settings
import android.view.WindowManager
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.drawable.GradientDrawable
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ChevronRight
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val LOCK_PREFS = "applock_prefs"
private const val KEY_LOCK_ENABLED = "lock_enabled"
private const val KEY_LOCK_APPS = "lock_apps"
private const val KEY_LOCK_END = "lock_end"
private const val KEY_LOCK_SESSION_ACTIVE = "lock_session_active"
private const val KEY_LOCK_REMAINING_SEC = "lock_remaining_sec"
private const val LOCK_CHANNEL = "simy_app_lock"

fun isAppLockEnabled(ctx: Context): Boolean =
    ctx.getSharedPreferences(LOCK_PREFS, 0).getBoolean(KEY_LOCK_ENABLED, false)

fun setAppLockEnabled(ctx: Context, enabled: Boolean) {
    ctx.getSharedPreferences(LOCK_PREFS, 0).edit().putBoolean(KEY_LOCK_ENABLED, enabled).apply()
}

fun getLockedPackages(ctx: Context): Set<String> =
    ctx.getSharedPreferences(LOCK_PREFS, 0).getStringSet(KEY_LOCK_APPS, emptySet())?.toSet() ?: emptySet()

fun setLockedPackages(ctx: Context, pkgs: Set<String>) {
    ctx.getSharedPreferences(LOCK_PREFS, 0).edit().putStringSet(KEY_LOCK_APPS, pkgs).apply()
}

fun hasUsageAccess(ctx: Context): Boolean {
    val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val mode = if (Build.VERSION.SDK_INT in 29..35) {
        ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
    } else {
        @Suppress("DEPRECATION")
        ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
    }
    return mode == AppOpsManager.MODE_ALLOWED
}

fun hasOverlayPermission(ctx: Context): Boolean =
    Settings.canDrawOverlays(ctx)


private var activeUntil by mutableLongStateOf(0)
private var startFailed by mutableStateOf(false)
private var appLockHeld by mutableStateOf(false)

fun isAppLockSessionHeld(ctx: Context): Boolean =
    ctx.getSharedPreferences(LOCK_PREFS, 0).getBoolean(KEY_LOCK_SESSION_ACTIVE, false)

private fun essentials(c:Context):Set<String>{
    val homes=c.packageManager.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0)
    return setOf(c.packageName,"com.android.settings","com.android.systemui","com.android.phone",
        "com.android.dialer","com.google.android.dialer","com.android.emergency",
        "com.android.permissioncontroller","com.google.android.permissioncontroller",
        c.getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage.orEmpty()) +
        homes.map{it.activityInfo.packageName}
}

fun startAppLock(ctx:Context,endTimeMs:Long){
    if(!isAppLockEnabled(ctx) || getLockedPackages(ctx).isEmpty() ||
        !hasUsageAccess(ctx) || !hasOverlayPermission(ctx)){
        stopAppLock(ctx)
        return
    }
    val prefs=ctx.getSharedPreferences(LOCK_PREFS,0)
    if(endTimeMs<=System.currentTimeMillis()){
        if(prefs.getBoolean(KEY_LOCK_SESSION_ACTIVE,false)){
            appLockHeld=true
            if(activeUntil==0L){
                startFailed=runCatching{ctx.startForegroundService(Intent(ctx,AppLockService::class.java))}.isFailure
            }
        } else {
            stopAppLock(ctx)
        }
        return
    }
    prefs.edit()
        .putLong(KEY_LOCK_END,endTimeMs)
        .putBoolean(KEY_LOCK_SESSION_ACTIVE,true)
        .putInt(KEY_LOCK_REMAINING_SEC,0)
        .apply()
    appLockHeld=true
    if(activeUntil==endTimeMs)return
    startFailed=runCatching{ctx.startForegroundService(Intent(ctx,AppLockService::class.java))}.isFailure
}

fun lockAppLockPaused(ctx:Context,remainingSec:Int){
    val prefs=ctx.getSharedPreferences(LOCK_PREFS,0)
    if(!prefs.getBoolean(KEY_LOCK_SESSION_ACTIVE,false))return
    if(!isAppLockEnabled(ctx) || getLockedPackages(ctx).isEmpty() ||
        !hasUsageAccess(ctx) || !hasOverlayPermission(ctx))return
    prefs.edit()
        .putLong(KEY_LOCK_END,0L)
        .putInt(KEY_LOCK_REMAINING_SEC,remainingSec.coerceAtLeast(0))
        .apply()
    appLockHeld=true
    activeUntil=-1L
    startFailed=runCatching{ctx.startForegroundService(Intent(ctx,AppLockService::class.java))}.isFailure
}

fun unlockAppLock(ctx:Context){
    val prefs=ctx.getSharedPreferences(LOCK_PREFS,0)
    prefs.edit()
        .putLong(KEY_LOCK_END,0L)
        .putBoolean(KEY_LOCK_SESSION_ACTIVE,false)
        .putInt(KEY_LOCK_REMAINING_SEC,0)
        .apply()
    ctx.stopService(Intent(ctx,AppLockService::class.java))
    activeUntil=0L
    appLockHeld=false
    startFailed=false
}

fun stopAppLock(ctx:Context){
    // Never unlock while a Focus Timer session is still active/incomplete.
    if(isAppLockSessionHeld(ctx)){
        appLockHeld=true
        return
    }
    val prefs=ctx.getSharedPreferences(LOCK_PREFS,0)
    if(prefs.getLong(KEY_LOCK_END,0)!=0L || activeUntil!=0L){
        prefs.edit().putLong(KEY_LOCK_END,0L).putInt(KEY_LOCK_REMAINING_SEC,0).apply()
        ctx.stopService(Intent(ctx,AppLockService::class.java))
    }
    activeUntil=0L
    appLockHeld=false
    startFailed=false
}

private data class Choice(val pkg:String,val label:String,val info:android.content.pm.ResolveInfo)

private fun choices(ctx:Context):List<Choice>{
    val pm=ctx.packageManager
    val excluded=essentials(ctx)
    return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),0)
        .filterNot{it.activityInfo.packageName in excluded}
        .distinctBy{it.activityInfo.packageName}
        .map{Choice(it.activityInfo.packageName,it.loadLabel(pm).toString(),it)}
        .sortedBy{it.label.lowercase()}
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable fun AppLockPanel(m:Study){
    val ctx=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var enabled by remember{mutableStateOf(isAppLockEnabled(ctx))}
    var selected by remember{mutableStateOf(getLockedPackages(ctx)-essentials(ctx))}
    var usage by remember{mutableStateOf(hasUsageAccess(ctx))}
    var overlay by remember{mutableStateOf(hasOverlayPermission(ctx))}
    var choosing by remember{mutableStateOf(false)}
    var query by remember{mutableStateOf("")}
    var draft by remember{mutableStateOf(selected)}
    val apps by produceState<List<Choice>?>(null,choosing){
        if(choosing) value=withContext(Dispatchers.IO){choices(ctx)}
    }
    val bringIntoView=remember{BringIntoViewRequester()}
    val chevronAngle by animateFloatAsState(if(choosing)90f else 0f,spring(.75f,420f),label="Chevron")

    BackHandler(choosing){choosing=false}

    LaunchedEffect(choosing){
        if(choosing){
            draft=selected
            delay(260)
            bringIntoView.bringIntoView()
        } else {
            query=""
        }
    }
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver{_,event->
            if(event==Lifecycle.Event.ON_RESUME){
                usage=hasUsageAccess(ctx)
                overlay=hasOverlayPermission(ctx)
            }
        }
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer)}
    }
    LaunchedEffect(enabled,selected,usage,overlay,m.end){
        appLockHeld=isAppLockSessionHeld(ctx)
        if(enabled && selected.isNotEmpty() && usage && overlay){
            if(m.end>0) startAppLock(ctx,m.end)
            else if(isAppLockSessionHeld(ctx)) lockAppLockPaused(ctx,m.left)
        } else if(!isAppLockSessionHeld(ctx)){
            stopAppLock(ctx)
        }
    }
    val sessionLocked=appLockHeld || isAppLockSessionHeld(ctx)
    LaunchedEffect(sessionLocked){
        // Keep picker usable so users can add new apps, while preventing removals.
    }
    val status=when{
        !enabled -> "Off · Block distractions during focus"
        selected.isEmpty() -> "Choose apps to block"
        !usage || !overlay -> "Permission needed"
        sessionLocked && m.end==0L -> "Locked · Add more apps · Resume to unlock"
        sessionLocked -> "Locked · You can add apps, not remove them"
        m.end==0L -> "Ready for your next focus session"
        startFailed -> "Couldn’t start · Try again"
        activeUntil==m.end -> "Active · Unlocks when focus ends"
        else -> "Starting…"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoView)
            .glass()
            .animateContentSize(spring(dampingRatio=0.82f,stiffness=360f))
            .padding(horizontal=16.dp,vertical=12.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)
    ){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Icon(if(enabled)Icons.Rounded.Lock else Icons.Rounded.LockOpen,null,tint=lavender,modifier=Modifier.size(21.dp))
            Column(Modifier.weight(1f)){
                Label("App Lock",17,true)
                Label(status,12,c=soft)
            }
            Switch(
                checked=enabled,
                onCheckedChange={enabled=it;setAppLockEnabled(ctx,it);if(!it)choosing=false},
                enabled=!sessionLocked
            )
        }
        if(enabled){
            HorizontalDivider(color=Color.White.copy(.1f))
            Row(
                Modifier.fillMaxWidth().liquid{choosing=!choosing}.heightIn(min=44.dp),
                verticalAlignment=Alignment.CenterVertically
            ){
                Box(Modifier.weight(1f)){
                    Label(if(sessionLocked)"Add apps to lock" else "Choose apps",15,true)
                }
                Label("${if(choosing)draft.size else selected.size} locked",13,c=lavender)
                Icon(
                    Icons.Rounded.ChevronRight,
                    null,
                    modifier=Modifier.graphicsLayer{rotationZ=chevronAngle},
                    tint=soft
                )
            }
            AnimatedVisibility(
                visible=choosing,
                enter=fadeIn(tween(220))+expandVertically(spring(dampingRatio=0.82f,stiffness=360f)),
                exit=fadeOut(tween(150))+shrinkVertically(tween(220))
            ){
                Column(
                    Modifier.fillMaxWidth().padding(top=4.dp),
                    verticalArrangement=Arrangement.spacedBy(10.dp)
                ){
                    Label(
                        if(sessionLocked)
                            "You can lock more apps now. Already locked apps cannot be removed until Focus Timer reaches 00:00."
                        else
                            "Only these apps are covered while Focus Timer runs. Phone and Settings stay available.",
                        12,c=soft
                    )
                    OutlinedTextField(
                        query,
                        {query=it},
                        Modifier.fillMaxWidth(),
                        singleLine=true,
                        placeholder={Text("Search apps")},
                        leadingIcon={Icon(Icons.Rounded.Search,null)},
                        shape=RoundedCornerShape(16.dp)
                    )
                    val visible=remember(apps,query,selected){
                        apps.orEmpty()
                            .filter{it.label.contains(query.trim(),true)}
                            .sortedByDescending{it.pkg in selected}
                    }
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(min=120.dp,max=320.dp),
                        verticalArrangement=Arrangement.spacedBy(2.dp)
                    ){
                        if(visible.isEmpty()) item {
                            Box(Modifier.fillMaxWidth().padding(vertical=18.dp),contentAlignment=Alignment.Center){
                                Label(if(apps==null)"Loading apps…" else "No matching apps",13,c=soft)
                            }
                        }
                        items(visible,key={it.pkg}){app->
                            val pinned=sessionLocked && app.pkg in selected
                            val checked=pinned || app.pkg in draft
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(enabled=!pinned){
                                        draft=if(checked) draft-app.pkg else draft+app.pkg
                                    }
                                    .heightIn(min=52.dp)
                                    .padding(horizontal=2.dp),
                                verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(12.dp)
                            ){
                                AndroidView(
                                    factory={android.widget.ImageView(it).apply{setImageDrawable(app.info.loadIcon(it.packageManager))}},
                                    modifier=Modifier.size(32.dp)
                                )
                                Column(Modifier.weight(1f)){
                                    Text(app.label,maxLines=1,overflow=TextOverflow.Ellipsis)
                                    if(pinned) Label("Locked until 00:00",11,c=lavender)
                                }
                                if(pinned){
                                    Icon(Icons.Rounded.Lock,"Locked",Modifier.size(18.dp),tint=lavender)
                                    Spacer(Modifier.width(4.dp))
                                } else {
                                    Checkbox(checked,null)
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedButton({choosing=false},Modifier.weight(1f)){ Text("Cancel") }
                        Button({
                            val valid=apps.orEmpty().map{it.pkg}.toSet()
                            selected=if(sessionLocked){
                                // Add-only while locked: previously locked apps can never be removed.
                                selected + draft.intersect(valid)
                            } else {
                                draft.intersect(valid)
                            }
                            setLockedPackages(ctx,selected)
                            if(sessionLocked){
                                if(m.end>0L) startAppLock(ctx,m.end)
                                else lockAppLockPaused(ctx,m.left)
                            }
                            choosing=false
                        },Modifier.weight(1.6f),enabled=apps!=null){
                            val finalCount=if(sessionLocked) (selected+draft).size else draft.size
                            Text(if(sessionLocked)"Lock · $finalCount apps" else "Save · $finalCount selected")
                        }
                    }
                }
            }
            if(!usage || !overlay){
                Label(if(!usage)"Usage access lets Simy detect the app you open."
                    else "Allow Simy to cover selected apps during focus.",13,c=soft)
                OutlinedButton({
                    val action=if(!usage)Settings.ACTION_USAGE_ACCESS_SETTINGS else Settings.ACTION_MANAGE_OVERLAY_PERMISSION
                    runCatching{ctx.startActivity(Intent(action,Uri.parse("package:"+ctx.packageName)))}
                        .onFailure{ctx.startActivity(Intent(action))}
                },Modifier.fillMaxWidth()){Text(if(!usage)"Allow usage access" else "Allow display over apps")}
            }
        }
    }
}

class AppLockService:Service(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var monitor:Job?=null
    private var cover:LinearLayout?=null
    private var clock:TextView?=null
    private var covered:String?=null
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    override fun onBind(intent:Intent?):IBinder?=null

    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val nm=getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(LOCK_CHANNEL,"Focus protection",NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,701,timerIntent(),PendingIntent.FLAG_IMMUTABLE)
        startForeground(701,Notification.Builder(this,LOCK_CHANNEL)
            .setContentTitle("App Lock is on").setContentText("Selected apps are blocked during focus.")
            .setSmallIcon(R.drawable.ic_focus).setContentIntent(open).setOngoing(true).build())
        monitor?.cancel()
        monitor=scope.launch{
            try { monitorApps() }
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){startFailed=true}
            finally {
                if(isActive){
                    hideCover()
                    activeUntil=0L
                    stopSelfResult(startId)
                }
            }
        }
        return START_STICKY
    }

    private var activeLockedPkg:String?=null
    private val activeLockedInstances=mutableSetOf<String>()

    private suspend fun monitorApps(){
        val usage=getSystemService(UsageStatsManager::class.java)
        val power=getSystemService(android.os.PowerManager::class.java)
        val keyguard=getSystemService(android.app.KeyguardManager::class.java)
        val prefs=getSharedPreferences(LOCK_PREFS,0)
        val excluded=essentials(this)
        val launchers=packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),0
        ).map{it.activityInfo.packageName}.toSet()
        var last=System.currentTimeMillis()-10000
        var checked=0L
        while(kotlinx.coroutines.currentCoroutineContext().isActive){
            val now=System.currentTimeMillis()
            val end=prefs.getLong(KEY_LOCK_END,0L)
            val held=prefs.getBoolean(KEY_LOCK_SESSION_ACTIVE,false)
            val remainingSec=prefs.getInt(KEY_LOCK_REMAINING_SEC,0)
            val packages=getLockedPackages(this)-excluded
            if(held && end>0L && now>=end){
                // Focus Timer genuinely reached zero -> unlock!
                unlockAppLock(this)
                return
            }
            if((!held && end<=now) || !isAppLockEnabled(this) || packages.isEmpty())return
            if(now-checked>=2000){
                if(!hasUsageAccess(this) || !hasOverlayPermission(this))return
                checked=now
            }
            appLockHeld=held
            activeUntil=if(end>now) end else -1L
            if(!power.isInteractive || keyguard.isKeyguardLocked){
                hideCover()
                activeLockedPkg=null
                activeLockedInstances.clear()
                delay(500)
                continue
            }
            val start=last
            var newestTs=last
            val nextLocked=withContext(Dispatchers.IO){
                val events=usage.queryEvents(start,now+1)
                val event=UsageEvents.Event()
                while(events!=null && events.hasNextEvent()){
                    events.getNextEvent(event)
                    if(event.timeStamp>newestTs) newestTs=event.timeStamp
                    val pkg=event.packageName ?: continue
                    if(pkg=="com.android.systemui") continue
                    val instanceKey="$pkg/${event.className ?: ""}"
                    when(event.eventType){
                        UsageEvents.Event.ACTIVITY_RESUMED -> {
                            if(pkg in packages){
                                activeLockedInstances.add(instanceKey)
                                activeLockedPkg=pkg
                            } else if(pkg !in launchers){
                                // Real non-launcher app resumed -> user left locked app.
                                activeLockedInstances.clear()
                                activeLockedPkg=null
                            }
                            // Ignore bare launcher ACTIVITY_RESUMED: Motorola QuickstepLauncher
                            // emits RESUMED->PAUSED on bottom gesture pill tap while the locked
                            // app stays visible and un-paused underneath.
                        }
                        UsageEvents.Event.ACTIVITY_PAUSED,
                        UsageEvents.Event.ACTIVITY_STOPPED -> {
                            if(pkg in packages){
                                activeLockedInstances.remove(instanceKey)
                            }
                        }
                    }
                }
                if(activeLockedInstances.isEmpty()) null
                else activeLockedPkg?.takeIf { p -> activeLockedInstances.any { it.startsWith("$p/") } }
                    ?: activeLockedInstances.first().substringBefore('/')
            }
            last=(newestTs+1L).coerceAtLeast(start)
            activeLockedPkg=nextLocked
            if(nextLocked!=null && nextLocked in packages){
                if(covered!=nextLocked)showCover(nextLocked)
                if(end>now){
                    val seconds=(end-now+999)/1000
                    clock?.let { if(it.tag!=seconds) { it.tag=seconds; it.text=clockText(seconds) } }
                } else {
                    val label=if(remainingSec>0) "${clockText(remainingSec.toLong())} · Paused" else "Focus paused"
                    clock?.let { if(it.tag!=label) { it.tag=label; it.text=label } }
                }
            } else hideCover()
            delay(if(end>now) minOf(250L,(end-now).coerceAtLeast(1L)) else 250L)
        }
    }

    private fun timerIntent()=Intent(this,MainActivity::class.java)
        .setAction("app.simy.OPEN_TIMER")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    private fun showCover(pkg:String){
        hideCover()
        val name=runCatching{packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg,0)).toString()}
            .getOrDefault("This app")
        val dp=resources.displayMetrics.density
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            gravity=Gravity.CENTER
            isClickable=true
            setOnTouchListener { _, _ -> true }
            setPadding((26*dp).toInt(),(48*dp).toInt(),(26*dp).toInt(),(48*dp).toInt())
            background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(0xff2d3043.toInt(),0xff101116.toInt()))
        }
        fun line(value:String,size:Float,color:Int=0xfffafaff.toInt()):TextView{
            val label=TextView(this).apply{
                text=value
                textSize=size
                setTextColor(color)
                gravity=Gravity.CENTER
                setPadding(0,(9*dp).toInt(),0,(9*dp).toInt())
            }
            panel.addView(label)
            return label
        }
        line("Simy   ·   Focus mode",16f,0xffc4bdf4.toInt())
        line("$name is blocked",24f)
        line("Available when your focus session ends",14f,0xffcacedA.toInt())
        clock=line("",40f)
        line("Back to Focus Timer",16f,0xff181622.toInt()).apply{
            background=GradientDrawable().apply{setColor(0xffcec8ff.toInt());cornerRadius=26*dp}
            setPadding((24*dp).toInt(),(14*dp).toInt(),(24*dp).toInt(),(14*dp).toInt())
            setOnClickListener{
                activeLockedPkg=null
                activeLockedInstances.clear()
                hideCover()
                startActivity(timerIntent())
            }
        }
        line("Go home",16f).apply{
            setPadding(0,(18*dp).toInt(),0,(18*dp).toInt())
            setOnClickListener{
                activeLockedPkg=null
                activeLockedInstances.clear()
                hideCover()
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        val flags=WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val params=WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            android.graphics.PixelFormat.OPAQUE
        ).apply {
            title="Simy Focus"
            if(Build.VERSION.SDK_INT>=30){
                fitInsetsTypes=0
                layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                val bounds=windows.maximumWindowMetrics.bounds
                width=bounds.width()
                height=bounds.height()
            } else if(Build.VERSION.SDK_INT>=28){
                layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            gravity=Gravity.TOP or Gravity.START
            x=0
            y=0
        }
        windows.addView(panel,params)
        cover=panel
        covered=pkg
    }

    private fun hideCover(){
        cover?.let{if(it.isAttachedToWindow)windows.removeViewImmediate(it)}
        cover=null
        covered=null
        clock=null
    }
    override fun onDestroy(){
        scope.cancel()
        hideCover()
        activeUntil=0
        super.onDestroy()
    }
}
