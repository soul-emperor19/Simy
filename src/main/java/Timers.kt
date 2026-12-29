package app.simy.study

import android.content.SharedPreferences
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import java.util.Locale

private val presets = listOf(30,60,90,120,180)

fun Study.restoreDuration(){
    val old = prefs.getInt("minutes",30)
    val remaining = prefs.getInt("left",old*60)
    end = prefs.getLong("end",0L)
    // Preserve a legacy countdown only while running or paused.
    minutes = if(old in presets || end!=0L || remaining in 1 until old*60) old else 30
    left = if(minutes==old) remaining else minutes*60
}

class Watch(private val prefs:SharedPreferences, private val boot:Int){
    private var bank=prefs.getLong("watchTime",0)
    private var since=prefs.getLong("watchStart",-1)
    var running by mutableStateOf(since>=0)
        private set
    init {
        if(running && prefs.getInt("watchBoot",-1)!=boot){
            bank+=(System.currentTimeMillis()-prefs.getLong("watchWall",System.currentTimeMillis())).coerceAtLeast(0)
            since=SystemClock.elapsedRealtime()
            save()
        }
    }
    fun elapsed()=bank+if(running)(SystemClock.elapsedRealtime()-since).coerceAtLeast(0) else 0L
    var seconds by mutableLongStateOf(elapsed()/1000)
    private fun save(){
        prefs.edit().putLong("watchTime",bank).putLong("watchStart",since)
            .putLong("watchWall",System.currentTimeMillis()).putInt("watchBoot",boot).apply()
    }
    fun toggle(){
        if(running){
            bank=elapsed()
            since=-1
        } else since=SystemClock.elapsedRealtime()
        running=since>=0
        seconds=elapsed()/1000
        save()
    }
    fun reset(){
        bank=0
        since=-1
        running=false
        seconds=0
        save()
    }
}

internal fun clockText(t:Long,alwaysHours:Boolean=true):String =
    if(alwaysHours || t>=3600) String.format(Locale.ROOT,"%02d:%02d:%02d",t/3600,t/60%60,t%60)
    else String.format(Locale.ROOT,"%02d:%02d",t/60,t%60)

@Composable private fun Digits(seconds:Long,large:Boolean){
    BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
        val clock=clockText(seconds)
        val available=maxWidth.value/LocalDensity.current.fontScale
        val font=minOf(if(large)116f else 52f,available/(clock.length*.64f))
        Text(clock,fontSize=font.sp,lineHeight=(font*1.16f).sp,fontWeight=FontWeight.Bold,
            letterSpacing=(-0.5).sp,
            style=LocalTextStyle.current.copy(fontFeatureSettings="tnum"),maxLines=1)
    }
}

@Composable private fun WatchActions(m:Study){
    val w=m.watch
    Row(horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
        Action({m.watchCommand()}){Text(if(w.running)"Pause" else if(w.seconds>0)"Resume" else "Start")}
        Action({m.watchCommand(true)},plain=true,enabled=!w.running){Text("Reset")}
    }
}

@Composable private fun ImmersiveWatch(m:Study,focus:Boolean,close:()->Unit){
    val w=m.watch
    val running=if(focus)m.end!=0L else w.running
    val host=androidx.activity.compose.LocalActivity.current ?: return
    val view=LocalView.current
    BackHandler(onBack=close)
    DisposableEffect(view){
        val bars=WindowCompat.getInsetsController(host.window,view)
        val previous=bars.systemBarsBehavior
        bars.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            bars.systemBarsBehavior=previous
        }
    }
    DisposableEffect(view,running){
        val before=view.keepScreenOn
        view.keepScreenOn=running
        onDispose {view.keepScreenOn=before}
    }
    val accent=purple
    val ink=lavender
    val style=m.wall.toFloat()
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xff0c0e15)).drawBehind{
        backdropWash(accent,style)
        drawRect(Brush.radialGradient(listOf(accent.copy(.24f),Color.Transparent),
            androidx.compose.ui.geometry.Offset(size.width*.87f,size.height*.38f),size.minDimension*.86f))
    }.displayCutoutPadding().padding(16.dp)){
        val compact=maxHeight<400.dp
        Column(Modifier.align(Alignment.Center).widthIn(max=760.dp).fillMaxWidth()
            .glass().verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=if(compact)18.dp else 34.dp),
            horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(if(compact)12.dp else 26.dp)){
            if(!compact)Icon(if(focus)Icons.Rounded.Schedule else Icons.Rounded.Timer,null,
                Modifier.size(44.dp).background(ink.copy(.12f),CircleShape).padding(10.dp),tint=ink)
            if(focus){
                Label(if(m.left==0)"Session complete" else if(running)"Focus Timer  ·  Running" else "Focus Timer",16,true,lavender)
                Digits(m.left.toLong(),true)
                LinearProgressIndicator(progress={m.left/(m.minutes*60f)},modifier=Modifier.fillMaxWidth(.86f),color=ink,trackColor=ink.copy(.16f))
                FocusActions(m)
            } else {
            Label(if(w.running)"Stopwatch  ·  Running" else if(w.seconds>0)"Stopwatch  ·  Paused" else "Stopwatch",15,true,lavender)
            Digits(w.seconds,true)
            WatchActions(m)
            }
        }
        IconButton(close,Modifier.align(Alignment.TopEnd).glass()){
            Icon(Icons.Rounded.FullscreenExit,"Exit full screen")
        }
    }
}

@Composable fun TimerHost(m:Study){
    TimerPermission(m)
    val w=m.watch
    if(FocusAlarm.ringing){
        AlertDialog(onDismissRequest={FocusAlarm.silence()},title={Text("Focus session complete")},
            confirmButton={TextButton({FocusAlarm.silence()}){Text("Stop alarm")}})
    }
    var full by rememberSaveable(m.email){mutableStateOf(false)}
    LaunchedEffect(w,w.running,m.page){
        while(w.running && m.page==2){
            val time=w.elapsed()
            w.seconds=time/1000
            delay(1000-time%1000)
        }
    }
    Crossfade(if(m.page!=2)0 else if(m.focusFull)2 else if(full)1 else 0,animationSpec=tween(230),label="Full screen"){expanded->
        if(expanded!=0) ImmersiveWatch(m,expanded==2){full=false;m.focusFull=false}
        else App(m){
            val cardH=(androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp*.30f).coerceIn(240.dp,310.dp)
            Column(
                Modifier.fillMaxWidth().heightIn(min=cardH).glass().padding(horizontal=16.dp,vertical=18.dp),
                horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.SpaceBetween
            ){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Icon(Icons.Rounded.Timer,null,tint=lavender)
                    Spacer(Modifier.width(9.dp))
                    Box(Modifier.weight(1f)){Label("Stopwatch",18,true)}
                    IconButton({full=true}){Icon(Icons.Rounded.Fullscreen,"Full screen stopwatch",tint=lavender)}
                }
                Digits(w.seconds,false)
                WatchActions(m)
            }
        }
    }
}

@Composable fun FocusPresets(m:Study){
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
        presets.forEachIndexed { i,n->
            val selected=m.minutes==n
            val tint by animateColorAsState(if(selected)lavender else Color.White.copy(.065f),label="Duration")
            Box(Modifier.weight(if(n==90)1.36f else 1f).heightIn(min=44.dp).background(tint,CircleShape)
                .clickable(enabled=m.end==0L){m.resetFocus(n)},
                contentAlignment=Alignment.Center){
                Label(listOf("30m","1h","1h 30m","2h","3h")[i],13,true,if(selected)Color(0xff15161c) else soft)
            }
        }
    }
}

@Composable fun CountdownText(t:Int,ringSize:Dp=220.dp){
    val text=clockText(t.toLong(),false)
    val size=(ringSize.value*(if(t>=3600).165f else .21f)).coerceIn(28f,48f).sp
    Row(verticalAlignment=Alignment.CenterVertically){
        text.forEachIndexed { idx, ch ->
            if(ch==':'){
                Text(":",fontSize=size,fontWeight=FontWeight.Bold,color=Color.White)
            } else {
                key(text.length,idx){
                    AnimatedContent(
                        targetState=ch,
                        transitionSpec={
                            (slideInVertically(tween(220)){ it/2 }+fadeIn(tween(180))) togetherWith
                                (slideOutVertically(tween(200)){ -it/2 }+fadeOut(tween(140)))
                        },
                        label="Digit$idx"
                    ){ d ->
                        Text(
                            "$d",
                            fontSize=size,
                            fontWeight=FontWeight.Bold,
                            color=Color.White,
                            style=LocalTextStyle.current.copy(fontFeatureSettings="tnum")
                        )
                    }
                }
            }
        }
    }
}



@Composable fun FocusActions(m:Study){
    val running=m.end!=0L
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp,Alignment.CenterHorizontally),
        verticalAlignment=Alignment.CenterVertically){
        if(running){
            Row(
                Modifier.background(lavender.copy(alpha=.16f),CircleShape)
                    .border(1.dp,lavender.copy(alpha=.35f),CircleShape)
                    .padding(horizontal=18.dp,vertical=10.dp),
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(6.dp)
            ){
                Icon(Icons.Rounded.Lock,null,Modifier.size(16.dp),tint=lavender)
                Label("Focus locked",14,true,lavender)
            }
        } else {
            Action({m.toggleFocus()}){Text("Start")}
        }
        Action(plain=true,onClick={m.resetFocus()}){Text("Reset")}
    }
}
