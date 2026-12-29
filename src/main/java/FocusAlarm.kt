package app.simy.study

import android.app.*
import android.content.*
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.*
import androidx.compose.runtime.*
import java.time.*

class FocusAlarm:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        if(intent.action in setOf(Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_MY_PACKAGE_REPLACED,AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)){
            val accounts=LocalAccounts(context)
            val id=accounts.current
            val due=accounts.profile(id).getLong("end",0)
            if(due>System.currentTimeMillis())schedule(context,id,due)
            return
        }
        val prefs=LocalAccounts(context).profile(intent.getStringExtra("account") ?: return)
        val deadline=intent.getLongExtra("due",0)
        if(deadline==0L || prefs.getLong("end",0)!=deadline)return
        if(LocalAccounts(context).current==intent.getStringExtra("account")){
            TimerCards.finish(context)
            stopAppLock(context)
        }
        val pending=goAsync()
        sound(context,prefs,deadline)
        Handler(Looper.getMainLooper()).postDelayed({pending.finish()},7800)
    }

    companion object {
        private var tone:Ringtone?=null
        var ringing by mutableStateOf(false)
            private set
        fun silence(){
            runCatching { tone?.stop() }
            tone=null
            ringing=false
        }
        fun sound(context:Context,prefs:SharedPreferences,due:Long){
            if(prefs.getLong("sounded",0)==due || System.currentTimeMillis()-due>60000)return
            prefs.edit().putLong("sounded",due).apply()
            silence()
            try {
            val uri=RingtoneManager.getActualDefaultRingtoneUri(context,RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val player=RingtoneManager.getRingtone(context,uri) ?: return
            player.audioAttributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            if(Build.VERSION.SDK_INT>=28)player.isLooping=true
            tone=player
            ringing=true
            player.play()
            Handler(Looper.getMainLooper()).postDelayed({if(tone===player)silence()},7000)
            } catch(_:RuntimeException){ silence() }
        }

        fun schedule(context:Context,account:String,due:Long){
            val manager=context.getSystemService(AlarmManager::class.java)
            val intent=Intent(context,FocusAlarm::class.java).setAction("focus."+android.net.Uri.encode(account))
                .putExtra("account",account).putExtra("due",due)
            val operation=PendingIntent.getBroadcast(context,0,intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            if(due<=System.currentTimeMillis()){manager.cancel(operation);return}
            try {
                if(Build.VERSION.SDK_INT<31 || manager.canScheduleExactAlarms()){
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,operation)
                    return
                }
            } catch(_:SecurityException){ /* Exact access can change between check and call. */ }
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due,operation)
        }
    }
}

// Keep whole minutes compatible with existing charts, retaining fractional minutes separately.
private fun SharedPreferences.Editor.addTime(p:SharedPreferences,key:String,ms:Long){
    val value=p.getLong("remainder:$key",0)+ms
    putInt(key,p.getInt(key,0)+(value/60000).toInt())
    putLong("remainder:$key",value%60000)
}

fun Study.bookTime(force:Boolean=false){
    val now=System.currentTimeMillis()
    val elapsed=watch.elapsed()
    val cursor=prefs.getLong("watchBooked",0L)
    val watchDelta=(elapsed-cursor).coerceAtLeast(0L)
    val complete=end!=0L && now>=end
    val zone=ZoneId.systemDefault()
    val todayKey="day:$today"

    // Live Focus Timer elapsed tracking (avoid double-counting when Stopwatch is also running)
    val segStart=if(end>0) prefs.getLong("segmentStart",end-minutes*60000L) else 0L
    val focusCursor=if(end>0) maxOf(prefs.getLong("focusBooked",segStart),segStart) else 0L
    val focusNow=if(end>0) minOf(now,end) else 0L
    val focusDelta=if(end>0 && !watch.running) (focusNow-focusCursor).coerceAtLeast(0L) else 0L

    val totalDelta=watchDelta+focusDelta
    if(complete || watchDelta>=60000L || focusDelta>=60000L || (force && totalDelta>0)){
        val changes=prefs.edit().putLong("watchBooked",elapsed)
        if(end>0) changes.putLong("focusBooked",focusNow)
        var overlap=prefs.getLong("overlap",0L)
        if(end>0 && watchDelta>0){
            val wStart=now-watchDelta
            val common=minOf(now,end)-maxOf(wStart,segStart)
            overlap+=common.coerceAtLeast(0L)
        }
        val byDate=mutableMapOf<LocalDate,Long>()
        if(totalDelta>0){
            val start=now-totalDelta
            var from=start
            while(from<now){
                val date=Instant.ofEpochMilli(from).atZone(zone).toLocalDate()
                val until=minOf(now,date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
                byDate[date]=(byDate[date]?:0L)+(until-from)
                from=until
            }
        }
        if(complete){
            FocusAlarm.sound(getApplication(),prefs,end)
            end=0
            left=0
            overlap=0
            changes.putLong("end",0).putInt("left",0).putLong("focusBooked",0)
        }
        byDate.forEach{(day,amount)->changes.addTime(prefs,"day:$day",amount)}
        if(totalDelta>0) changes.addTime(prefs,"total",totalDelta)
        changes.putLong("overlap",overlap).apply()
    }
    val watchPending=(elapsed-prefs.getLong("watchBooked",0)).coerceAtLeast(0)
    val focusPending=if(end>0 && !watch.running){
        val fCur=maxOf(prefs.getLong("focusBooked",segStart),segStart)
        (minOf(now,end)-fCur).coerceAtLeast(0)
    } else 0L
    val pending=watchPending+focusPending
    val midnight=today.atStartOfDay(zone).toInstant().toEpochMilli()
    val daily=prefs.getLong("remainder:$todayKey",0)+minOf(pending,(now-midnight).coerceAtLeast(0))
    val lifetime=prefs.getLong("remainder:total",0)+pending
    studied=prefs.getInt(todayKey,0)+(daily/60000).toInt()
    total=prefs.getInt("total",0)+(lifetime/60000).toInt()
    todaySeconds=(daily%60000/1000).toInt()
    totalSeconds=(lifetime%60000/1000).toInt()
}

fun Study.toggleFocus(){
    // Strict focus mode: once started, cannot be paused until session ends.
    if(end!=0L) return
    bookTime(true)
    FocusAlarm.silence()
    if(left==0)left=minutes*60
    val now=System.currentTimeMillis()
    prefs.edit().putLong("segmentStart",now).putLong("focusBooked",now).apply()
    end=now+left*1000L
    persist(paused=false)
}

fun Study.resetFocus(duration:Int=minutes){
    val wasRunning=end!=0L
    bookTime(true)
    FocusAlarm.silence()
    minutes=if(duration in listOf(30,60,90,120,180))duration else 30
    left=minutes*60
    val now=System.currentTimeMillis()
    if(wasRunning){
        // If already running, reset restarts the countdown while keeping it running (never stops).
        prefs.edit().putLong("overlap",0).putLong("segmentStart",now).putLong("focusBooked",now).apply()
        end=now+left*1000L
    } else {
        end=0
        prefs.edit().putLong("overlap",0).putLong("focusBooked",0).apply()
    }
    persist(paused=false)
}

fun studyLabel(mins:Int,seconds:Int)=when{
    mins>=60 -> "${mins/60}h ${mins%60}m"
    mins>0 -> "${mins}m ${seconds}s"
    else -> "${seconds}s"
}
