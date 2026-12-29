package app.simy.study

import android.app.*
import android.content.*
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*

class SimyApp:Application(){
    val study by lazy { Study(this) }
}

fun Study.watchCommand(stop:Boolean=false){
    if(stop){
        bookTime(true)
        watch.reset()
        prefs.edit().putLong("watchBooked",0).apply()
    } else {
        watch.toggle()
        bookTime(true)
    }
    TimerCards.sync(this)
}

class TimerControl:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val m=(context.applicationContext as SimyApp).study
        if(intent.getStringExtra("owner")!=m.email)return
        m.tick()
        val focus=intent.getBooleanExtra("focus",false)
        val active=if(focus)m.end!=0L else m.watch.running
        when(intent.action){
            "stop" -> if(focus)m.resetFocus() else m.watchCommand(true)
            "pause","resume" -> {
                if(active!=(intent.action=="pause"))return
                if(focus){
                    if(m.left>0)m.toggleFocus()
                } else m.watchCommand()
            }
        }
    }
}

object TimerCards {
    private const val channel="timer_controls"
    private const val focusId=301
    private const val watchId=302
    fun finish(context:Context){
        sync((context.applicationContext as SimyApp).study, true)
    }
    fun sync(m:Study,finished:Boolean=false){
        val app=m.getApplication<Application>()
        val manager=app.getSystemService(NotificationManager::class.java)
        if(!manager.areNotificationsEnabled())return
        manager.createNotificationChannel(NotificationChannel(channel,"Live timers",NotificationManager.IMPORTANCE_DEFAULT).apply{
            description="Stopwatch and focus sessions with playback controls"
            lockscreenVisibility=Notification.VISIBILITY_PUBLIC
            setSound(null,null)
            enableVibration(false)
            setShowBadge(false)
        })
        val panels=mutableListOf<RemoteViews>()
        val expanded=RemoteViews(app.packageName,R.layout.timer_rows)
        val compact=RemoteViews(app.packageName,R.layout.dual_timer)
        val hasFocus=!finished && (m.end>System.currentTimeMillis() ||
            (m.end==0L && m.prefs.getBoolean("focusPaused",false) && m.left>0))
        for(focus in listOf(true,false)){
            if(focus && !hasFocus)continue
            val id=if(focus)focusId else watchId
            val running=if(focus)m.end!=0L else m.watch.running
            val elapsed=m.watch.elapsed()
            val paused=if(focus)m.prefs.getBoolean("focusPaused",false) && m.left>0 else elapsed>0
            if(!running && !paused){
                continue
            }
            fun action(verb:String):PendingIntent {
                val intent=Intent(app,TimerControl::class.java).setAction(verb)
                    .putExtra("focus",focus).putExtra("owner",m.email)
                val pi=PendingIntent.getBroadcast(app,id,intent,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                return pi
            }
            val name=if(focus)"Focus Timer" else "Stopwatch"
            val time=if(focus)m.left.toLong() else elapsed/1000
            val toggle=action(if(running)"pause" else "resume")
            val stop=action("stop")
            val panel=RemoteViews(app.packageName,R.layout.live_timer).apply{
                setTextViewText(R.id.title,name)
                setViewVisibility(R.id.clock,if(running)View.VISIBLE else View.GONE)
                setViewVisibility(R.id.frozen,if(running)View.GONE else View.VISIBLE)
                setTextViewText(R.id.frozen,clockText(time))
                val base=SystemClock.elapsedRealtime() + if(focus)m.end-System.currentTimeMillis() else -elapsed
                setChronometerCountDown(R.id.clock,focus)
                setChronometer(R.id.clock,base,null,running)
                setTextViewText(R.id.toggle,if(running)"Pause" else "Resume")
                setOnClickPendingIntent(R.id.toggle,toggle)
                setOnClickPendingIntent(R.id.stop,stop)
            }
            expanded.apply {
                val c=if(focus)R.id.clock else R.id.second_clock
                val f=if(focus)R.id.frozen else R.id.second_frozen
                val t=if(focus)R.id.toggle else R.id.second_toggle
                setTextViewText(if(focus)R.id.title else R.id.second_title,name)
                setViewVisibility(c,if(running)View.VISIBLE else View.GONE)
                setViewVisibility(f,if(running)View.GONE else View.VISIBLE)
                setTextViewText(f,clockText(time))
                setChronometerCountDown(c,focus)
                setChronometer(c,SystemClock.elapsedRealtime() + (if(focus)m.end-System.currentTimeMillis() else -elapsed),null,running)
                setTextViewText(t,if(running)"Pause" else "Resume")
                setOnClickPendingIntent(t,toggle)
                setOnClickPendingIntent(if(focus)R.id.stop else R.id.second_stop,stop)
            }
            panels.add(panel)
            val clockId=if(focus)R.id.focusClock else R.id.watchClock
            val frozenId=if(focus)R.id.focusPaused else R.id.watchPaused
            compact.setViewVisibility(clockId,if(running)View.VISIBLE else View.GONE)
            compact.setViewVisibility(frozenId,if(running)View.GONE else View.VISIBLE)
            compact.setTextViewText(frozenId,clockText(time))
            compact.setChronometerCountDown(clockId,focus)
            compact.setChronometer(clockId,SystemClock.elapsedRealtime() +
                (if(focus)m.end-System.currentTimeMillis() else -elapsed),null,running)
        }
        manager.cancel(watchId)
        if(panels.isEmpty()){manager.cancel(focusId);return}
        val open=Intent(app,MainActivity::class.java).setAction("app.simy.OPEN_TIMER")
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val card=Notification.Builder(app,channel)
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setCustomContentView(if(panels.size==2)compact else panels.first())


            .setSmallIcon(if(hasFocus)R.drawable.ic_focus else R.drawable.ic_watch)
            .setContentTitle(if(panels.size==2)"Study timers" else if(hasFocus)"Focus Timer" else "Stopwatch")
            .setShowWhen(false)
            .setColor(Color.rgb(117,160,170)).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory("stopwatch").setOnlyAlertOnce(true).setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(app,focusId,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        if(panels.size==2)card.setCustomBigContentView(expanded)
        if(hasFocus && m.end!=0L && panels.size==1)card.setTimeoutAfter((m.end-System.currentTimeMillis()).coerceAtLeast(1))
        try {manager.notify(focusId,card.build())} catch(_:SecurityException){return}
    }
}

@Composable fun TimerPermission(m:Study){
    val app=m.getApplication<Application>()
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){
        if(it)TimerCards.sync(m)
    }
    LaunchedEffect(m.page){
        if(m.page==2 && Build.VERSION.SDK_INT>=33){
            val options=app.getSharedPreferences("timerOptions",0)
            if(!app.getSystemService(NotificationManager::class.java).areNotificationsEnabled()
                && !options.getBoolean("asked",false)){
                options.edit().putBoolean("asked",true).apply()
                request.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
