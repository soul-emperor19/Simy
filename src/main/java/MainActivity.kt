package app.simy.study

import android.app.Application
import androidx.compose.animation.*
import java.time.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.lifecycle.*
import com.airbnb.lottie.compose.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

internal fun readRows(raw:String):List<JSONObject>{
    val array=runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    val ids=mutableSetOf<String>()
    return (0 until array.length()).mapNotNull { i ->
        array.optJSONObject(i)?.apply {
            val id=optString("rowId")
            if(id.isBlank() || !ids.add(id)) put("rowId",java.util.UUID.randomUUID().toString())
        }
    }
}

class Study(app:Application): AndroidViewModel(app) {
    val accounts=LocalAccounts(app)
    var email by mutableStateOf(accounts.current)
    var prefs=accounts.profile(email)
    private val boot=android.provider.Settings.Global.getInt(app.contentResolver,android.provider.Settings.Global.BOOT_COUNT,0)
    var watch by mutableStateOf(Watch(prefs,boot))
    var todaySeconds by mutableIntStateOf(0)
    var totalSeconds by mutableIntStateOf(0)
    var focusFull by mutableStateOf(false)
    var avatar by mutableIntStateOf(prefs.getInt("avatar",-1).coerceIn(-1,8))
    var theme by mutableIntStateOf(prefs.getInt("theme",0).coerceIn(palettes.indices))
    var wall by mutableIntStateOf(prefs.getInt("wall",0))
    var goalMinutes by mutableIntStateOf(prefs.getInt("goalMinutes",DAILY_GOAL))
    fun setGoal(mins:Int){
        goalMinutes=mins.coerceIn(30,960)
        prefs.edit().putInt("goalMinutes",goalMinutes).apply()
        FirebaseSync.pushAsync(this)
    }
    fun customize(){
        prefs.edit().putInt("avatar",avatar).putInt("theme",theme).putInt("wall",wall).putString("name",name).apply()
        FirebaseSync.pushAsync(this)
    }
    fun switchTo(id:String){
        bookTime(true)
        FocusAlarm.silence()
        stopAppLock(getApplication())
        accounts.select(id)
        email=id
        prefs=accounts.profile(id)
        watch=Watch(prefs,boot)
        name=prefs.getString("name","Student")!!
        avatar=prefs.getInt("avatar",-1).coerceIn(-1,8)
        theme=prefs.getInt("theme",0).coerceIn(palettes.indices)
        wall=prefs.getInt("wall",0)
        data=prefs.getString("data","[]")!!
        restoreDuration()
        left=prefs.getInt("left",minutes*60)
        end=prefs.getLong("end",0)
        total=prefs.getInt("total",0)
        goalMinutes=prefs.getInt("goalMinutes",DAILY_GOAL)
        studied=prefs.getInt("day:$today",0)
        tick()
        if(end>0)FocusAlarm.schedule(getApplication(),email,end)
        TimerCards.sync(this)
        startAppLock(getApplication(),end)
    }
    var page by mutableIntStateOf(0)
    var name by mutableStateOf(prefs.getString("name","Student")!!)
    var data by mutableStateOf(prefs.getString("data","[]")!!)
    val items by derivedStateOf { readRows(data) }
    fun save(rows:List<JSONObject>){
        if(runCatching { JSONArray(data) }.isFailure) prefs.edit().putString("dataRecovery",data).apply()
        data=JSONArray(rows.map { row ->
            if(row.has("rowId")) row else JSONObject(row.toString()).put("rowId",java.util.UUID.randomUUID().toString())
        }).toString()
        prefs.edit().putString("data",data).apply()
        FirebaseSync.pushAsync(this)
    }
    var minutes by mutableIntStateOf(30)
    var left by mutableIntStateOf(prefs.getInt("left",minutes*60))
    var end by mutableLongStateOf(prefs.getLong("end",0))
    var total by mutableIntStateOf(prefs.getInt("total",0))
    fun persist(paused:Boolean=false){
        prefs.edit().putInt("minutes",minutes).putInt("left",left)
            .putLong("end",end).putBoolean("focusPaused",paused).apply()
        FocusAlarm.schedule(getApplication(),email,end)
        TimerCards.sync(this)
        when{
            end>System.currentTimeMillis() -> startAppLock(getApplication(),end)
            left==0 -> unlockAppLock(getApplication())
            isAppLockSessionHeld(getApplication()) -> lockAppLockPaused(getApplication(),left)
            else -> stopAppLock(getApplication())
        }
    }
    var today by mutableStateOf(LocalDate.now())
    var studied by mutableIntStateOf(prefs.getInt("day:$today",0))
    val streak: Int get() {
        var date=if(studied>0) today else today.minusDays(1)
        var days=0
        while(prefs.getInt("day:$date",0)>0){
            days++
            date=date.minusDays(1)
        }
        return days
    }
    fun tick(){
        val now=LocalDate.now()
        if(today!=now){
            today=now
            studied=prefs.getInt("day:$today",0)
        }
        val wasRunning=end!=0L
        bookTime()
        if(wasRunning && end==0L){
            TimerCards.sync(this,finished=true)
            unlockAppLock(getApplication())
            FirebaseSync.pushAsync(this)
        }
        if(end!=0L)left=((end-System.currentTimeMillis()+999)/1000).coerceAtLeast(0).toInt()
    }
    init { restoreDuration(); tick(); if(end>0)FocusAlarm.schedule(app,email,end) }
}

val lavender:Color @Composable get()=MaterialTheme.colorScheme.primary
val soft=Color(0xffcaceDA)
val purple:Color @Composable get()=MaterialTheme.colorScheme.secondary
val shape=RoundedCornerShape(28.dp)
val titles=listOf("Home","Study Planner","Study Timer","Progress Analytics","Study Assistant","Profile","Settings")
val descriptions=listOf("Plan your study\nand stay on track","Stay focused and\navoid distractions","Track your study\nand see improvement","Build flashcards and\nquiz yourself")

class MainActivity: ComponentActivity(){
    val model get()=(application as SimyApp).study
    override fun onNewIntent(intent:android.content.Intent){
        super.onNewIntent(intent)
        if(intent.action=="app.simy.OPEN_TIMER")model.page=2
        StreakReminder.schedule(this)
    }
    override fun onResume(){
        super.onResume()
        model.tick()
        FirebaseSync.pullAsync(model)
        startAppLock(this,model.end)
        if(model.end==0L && isAppLockSessionHeld(this)) lockAppLockPaused(this,model.left)
        TimerCards.sync(model)
    }
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        if(intent.action=="app.simy.OPEN_TIMER")model.page=2
        StreakReminder.schedule(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED){
                while(isActive){model.tick();delay(500)}
            }
        }
        enableEdgeToEdge(statusBarStyle=SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            val accent by animateColorAsState(palettes[model.theme].second,tween(390),label="Palette")
            MaterialTheme(colorScheme=darkColorScheme(primary=lerp(accent,Color.White,.35f),onPrimary=Color(0xff171a21),secondary=accent)){
                CompositionLocalProvider(LocalContentColor provides Color.White){ DirectUpdates { AppEntry(model) } }
            }
        }
    }
}

fun Modifier.glass()=composed {
    val hue=lavender
    val edge=Brush.linearGradient(0f to Color.White.copy(.72f),.19f to hue.copy(.26f),
        .46f to Color.White.copy(.065f),.78f to hue.copy(.18f),1f to Color.White.copy(.52f))
    clip(shape).drawWithCache {
        val w=size.width
        val h=size.height
        val film=Brush.linearGradient(listOf(Color.White.copy(.115f),Color.White.copy(.032f),
            Color(0x10161a25),hue.copy(.115f)))
        val rim=Brush.verticalGradient(0f to Color.White.copy(.16f),.05f to Color.Transparent,
            .92f to Color.Transparent,1f to hue.copy(.095f))
        val light=Brush.radialGradient(listOf(Color.White.copy(.20f),Color.Transparent),
            Offset(w*.09f,-h*.14f),size.minDimension*.52f)
        val reflection=Brush.radialGradient(listOf(hue.copy(.19f),Color.Transparent),
            Offset(w*.86f,h*1.19f),size.minDimension*.65f)
        onDrawBehind {
            drawRect(Color(0x47131823))
            drawRect(film)
            drawRect(rim)
            drawRect(light)
            drawRect(reflection)
        }
    }.border(1.dp,edge,shape)
}

fun androidx.compose.ui.graphics.drawscope.DrawScope.backdropWash(hue:Color,style:Float){
    val w=size.width
    val h=size.height
    val peach=Color(0xffd9a688)
    val ice=lerp(hue,Color.White,.42f)
    fun pool(x:Float,y:Float,r:Float,c:Color){
        drawRect(Brush.radialGradient(listOf(c,Color.Transparent),Offset(w*x,h*y),w*r))
    }
    fun fold(y:Float,tilt:Float,strength:Float,tint:Color=hue){
        val path=Path().apply{
            moveTo(0f,h*y)
            cubicTo(w*.42f,h*(y-.21f),w*.63f,h*(y+tilt+.13f),w,h*(y+tilt))
            lineTo(w,h)
            lineTo(0f,h)
            close()
        }
        drawPath(path,Brush.verticalGradient(listOf(tint.copy(strength),Color.Transparent),
            h*(y-.09f),h*(y+.12f)))
    }
    when(style.toInt().coerceIn(0,5)){
        1 -> { // Waves: layered translucent silk waves with glowing crests
            drawRect(Brush.verticalGradient(listOf(Color(0xff090d16),Color(0xff0c111e),Color(0xff090b12))))
            pool(.50f,.12f,.90f,ice.copy(.22f))
            pool(.85f,.58f,.78f,peach.copy(.20f))
            val depths=listOf(.34f,.50f,.67f,.83f)
            depths.forEachIndexed { idx, baseY ->
                val wave=Path().apply{
                    moveTo(0f,h*baseY)
                    val lift=if(idx%2==0) -.09f else .09f
                    cubicTo(w*.30f,h*(baseY+lift),w*.68f,h*(baseY-lift),w,h*(baseY+.02f))
                    lineTo(w,h)
                    lineTo(0f,h)
                    close()
                }
                val col=when(idx){
                    0 -> ice.copy(.14f)
                    1 -> hue.copy(.22f)
                    2 -> lerp(hue,Color(0xff5de4c7),.35f).copy(.20f)
                    else -> peach.copy(.18f)
                }
                drawPath(wave,Brush.verticalGradient(listOf(col,Color.Transparent),h*(baseY-.06f),h))
            }
        }
        2 -> { // Halo: luxury glowing eclipse rings behind the glass panes
            drawRect(Brush.verticalGradient(listOf(Color(0xff0b0c12),Color(0xff10111a),Color(0xff090a10))))
            val center=Offset(w*.50f,h*.36f)
            pool(.50f,.36f,.95f,hue.copy(.30f))
            pool(.88f,.84f,.72f,peach.copy(.22f))
            drawCircle(
                Brush.radialGradient(listOf(Color.Transparent,hue.copy(.26f),Color.Transparent),center,w*.56f),
                radius=w*.56f,center=center
            )
            drawCircle(
                color=ice.copy(.24f),
                radius=w*.34f,
                center=center,
                style=Stroke(width=1.5f*density)
            )
            drawCircle(
                color=peach.copy(.18f),
                radius=w*.47f,
                center=center,
                style=Stroke(width=1.1f*density)
            )
            drawCircle(
                color=hue.copy(.14f),
                radius=w*.62f,
                center=center,
                style=Stroke(width=0.9f*density)
            )
        }
        3 -> { // Aurora: flowing vertical northern lights ribbons
            drawRect(Brush.verticalGradient(listOf(Color(0xff0b1220),Color(0xff0c0e15),Color(0xff0f101a))))
            pool(.18f,.12f,.95f,Color(0xff5de4c7).copy(.26f))
            pool(.78f,.22f,.90f,hue.copy(.34f))
            pool(.50f,.72f,.85f,ice.copy(.18f))
            val ribbon=Path().apply{
                moveTo(0f,h*.18f)
                cubicTo(w*.32f,h*.04f,w*.68f,h*.36f,w,h*.16f)
                lineTo(w,h*.52f)
                cubicTo(w*.62f,h*.68f,w*.34f,h*.34f,0f,h*.50f)
                close()
            }
            drawPath(ribbon,Brush.horizontalGradient(listOf(Color(0xff5de4c7).copy(.22f),hue.copy(.28f),peach.copy(.16f))))
            fold(.74f,-.08f,.20f,Color(0xff5de4c7))
        }
        4 -> { // Cosmos: deep twilight nebula + crisp subtle stars
            drawRect(Brush.verticalGradient(listOf(Color(0xff080912),Color(0xff121024),Color(0xff0b0c14))))
            pool(.22f,.24f,.85f,hue.copy(.36f))
            pool(.84f,.76f,.82f,peach.copy(.24f))
            pool(.65f,.18f,.55f,ice.copy(.22f))
            val stars=listOf(
                Triple(.12f,.10f,1.4f),Triple(.28f,.19f,1.1f),Triple(.44f,.08f,1.6f),
                Triple(.67f,.14f,1.2f),Triple(.86f,.22f,1.8f),Triple(.19f,.38f,1.3f),
                Triple(.52f,.31f,1.0f),Triple(.79f,.41f,1.5f),Triple(.35f,.54f,1.2f),
                Triple(.91f,.58f,1.4f),Triple(.14f,.66f,1.7f),Triple(.61f,.69f,1.1f),
                Triple(.42f,.82f,1.5f),Triple(.76f,.88f,1.3f),Triple(.24f,.91f,1.2f)
            )
            stars.forEach { (sx,sy,sr) ->
                drawCircle(Color.White.copy(.55f),sr*density,Offset(w*sx,h*sy))
            }
            pool(.50f,.50f,.42f,hue.copy(.14f))
        }
        5 -> { // Prism: crisp diagonal glass light beams
            drawRect(Brush.linearGradient(listOf(Color(0xff0c0e15),Color(0xff141624),Color(0xff0a0c13))))
            pool(.08f,.08f,.88f,ice.copy(.28f))
            pool(.92f,.90f,.84f,peach.copy(.26f))
            val beam1=Path().apply{
                moveTo(w*.12f,0f); lineTo(w*.46f,0f); lineTo(w*.18f,h); lineTo(0f,h); close()
            }
            val beam2=Path().apply{
                moveTo(w*.56f,0f); lineTo(w*.92f,0f); lineTo(w*.52f,h); lineTo(w*.24f,h); close()
            }
            drawPath(beam1,Brush.verticalGradient(listOf(ice.copy(.18f),hue.copy(.06f),Color.Transparent)))
            drawPath(beam2,Brush.verticalGradient(listOf(Color.White.copy(.10f),peach.copy(.15f),hue.copy(.08f))))
            fold(.84f,-.16f,.16f,ice)
        }
        else -> { // Dawn / Dusk / Haze
            val s=style.coerceIn(0f,2f)
            pool(.05f+s*.4f,.05f,.94f,hue.copy(.34f))
            pool(1.03f,.35f+s*.19f,.74f,peach.copy(.22f))
            pool(.1f,.81f-s*.17f,.76f,hue.copy(.29f))
            pool(1f,1f,.68f,hue.copy(.19f))
            fold(.31f+s*.08f,-.13f,.19f)
            fold(.79f-s*.07f,-.19f,.26f)
        }
    }
}

@Composable fun Label(s:String,n:Int=14,b:Boolean=false,c:Color=Color.White,align:TextAlign=TextAlign.Start){
    Text(
        s,
        fontSize=n.sp,
        lineHeight=(n*1.3).sp,
        fontFamily=FontFamily.SansSerif,
        fontWeight=if(b) FontWeight.Bold else FontWeight.Medium,
        letterSpacing=if(n>=24) (-0.5).sp else if(b) (-0.2).sp else 0.15.sp,
        textAlign=align,
        color=c
    )
}

internal val GAP = 14.dp

@Composable fun App(m:Study,watch:@Composable ()->Unit){
    val p=m.page
    val drift=animateFloatAsState(when(p){0->0f;1,3,5->-1f;else->1f},tween(480,easing=FastOutSlowInEasing),label="Backdrop shift")
    val hue=purple
    val icons=listOf(R.raw.icon0,R.raw.icon1,R.raw.icon2,R.raw.icon3).map { id ->
        rememberLottieComposition(LottieCompositionSpec.RawRes(id))
    }
    androidx.activity.compose.BackHandler(p!=0){m.page=0}
    Box(Modifier.fillMaxSize().background(Color(0xff0c0e15))){
        Crossfade(
            targetState=m.wall,
            animationSpec=tween(460,easing=FastOutSlowInEasing),
            label="BackdropCrossfade",
            modifier=Modifier.fillMaxSize()
        ){ wallId ->
            Box(Modifier.fillMaxSize().graphicsLayer {
                scaleX=1.025f
                scaleY=1.025f
                translationX=size.width*.009f*drift.value
                translationY=size.height*.005f*drift.value
            }.drawBehind{
                backdropWash(hue,wallId.toFloat())
            })
        }
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer()
            .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),contentAlignment=Alignment.TopCenter){
        val density=LocalDensity.current
        var dockHeight by remember { mutableIntStateOf(0) }
        // The dock stays behind the IME. Only resize content for the remaining overlap.
        val occupied=with(density){ dockHeight.toDp() } + GAP
        Column(Modifier.widthIn(max=680.dp).fillMaxSize().padding(GAP),verticalArrangement=Arrangement.spacedBy(GAP)){
            AnimatedContent(p,Modifier.weight(1f).fillMaxWidth()
                .consumeWindowInsets(PaddingValues(bottom=occupied))
                .imePadding().clipToBounds(),transitionSpec={pageMotion()},label="Screens"){ screen ->
                if(screen==0) {
                    BoxWithConstraints(Modifier.fillMaxSize()){
                        if(maxHeight>=600.dp && androidx.compose.ui.platform.LocalDensity.current.fontScale<=1.15f){
                            Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(GAP)){
                                Home(m,icons,fill=true)
                            }
                        } else {
                            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(GAP)){
                                Home(m,icons,fill=false)
                            }
                        }
                    }
                } else if(screen==1 || screen==3 || screen==4 || (screen==2 && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp>=640 && androidx.compose.ui.platform.LocalDensity.current.fontScale<=1.15f)) {
                    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(GAP)){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Glyph({m.page=0}){Icon(Icons.Rounded.Close,"Home")}
                            Label(titles[screen],24,true)
                        }
                        when(screen){
                            1 -> StudyPlanner(m)
                            2 -> {
                                watch()
                                Column(
                                    Modifier.weight(1f).fillMaxWidth().glass().padding(horizontal=16.dp,vertical=14.dp),
                                    verticalArrangement=Arrangement.spacedBy(10.dp),
                                    horizontalAlignment=Alignment.CenterHorizontally
                                ){
                                    FocusPanel(m,constrainHeight=true)
                                }
                            }
                            3 -> ProgressAnalytics(m)
                            else -> StudyAssistant(m)
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(GAP)){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Glyph({m.page=0}){Icon(Icons.Rounded.Close,"Home")}
                            Label(if(screen==2)"Study timers" else titles[screen],24,true)
                        }
                        if(screen==2) watch()
                        when(screen){
                            5 -> Profile(m)
                            6 -> Settings(m)
                            else -> Column(Modifier.fillMaxWidth().glass().padding(if(screen==2)14.dp else 20.dp),verticalArrangement=Arrangement.spacedBy(GAP)){
                                FocusPanel(m)
                            }
                        }
                    }
                }
            }
            Box(Modifier.onSizeChanged { dockHeight=it.height }) { Dock(m) }
        }
    }
    }
}

@Composable fun ColumnScope.Home(m:Study,
    icons:List<LottieCompositionResult>,fill:Boolean){
    val pulse=remember { Animatable(0f) }
    LaunchedEffect(Unit){pulse.animateTo(1f,tween(2400,easing=LinearEasing))}
    Row(verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){
            Label("Hello,",15,c=soft)
            Label(m.name+" ✨",27,true)
            Label("Your Study, Our Priority",13,c=soft)
        }
        Box(Modifier.liquid{m.page=5}){
            Portrait(m.avatar,58.dp,true)
            Box(Modifier.align(Alignment.BottomEnd).size(14.dp).background(Color(0xff83c6a1),CircleShape).border(2.dp,Color.Black,CircleShape))
        }
    }
    DailyCard(m)
    Column(
        Modifier.then(if(fill) Modifier.weight(1f) else Modifier),
        verticalArrangement=Arrangement.spacedBy(GAP)
    ){
        repeat(2){r->
            Row(
                Modifier.then(if(fill) Modifier.weight(1f) else Modifier.height(IntrinsicSize.Min)),
                horizontalArrangement=Arrangement.spacedBy(GAP)
            ){
                repeat(2){j->
                    val i=r*2+j
                    val anim by icons[i]
                    Column(
                        Modifier.weight(1f).then(if(fill) Modifier.fillMaxHeight() else Modifier.fillMaxHeight().heightIn(min=176.dp))
                            .liquid{m.page=i+1}.glass().padding(horizontal=14.dp,vertical=16.dp),
                        verticalArrangement=Arrangement.spacedBy(10.dp,Alignment.CenterVertically),
                        horizontalAlignment=Alignment.CenterHorizontally
                    ){
                        val ink=if(i==1 || i==3) Color(0xffe4bea0) else lavender
                        Box(
                            Modifier.size(86.dp)
                                .background(Brush.radialGradient(listOf(ink.copy(alpha=.30f),ink.copy(alpha=.09f),Color.Transparent))),
                            contentAlignment=Alignment.Center
                        ){

                            LottieAnimation(anim,progress={pulse.value},modifier=Modifier.size(62.dp)
                                .graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}
                                .drawWithContent{drawContent();drawRect(lerp(ink,Color.White,.22f),blendMode=BlendMode.SrcIn)})
                        }
                        Column(
                            horizontalAlignment=Alignment.CenterHorizontally,
                            verticalArrangement=Arrangement.spacedBy(5.dp)
                        ){
                            Label(titles[i+1],17,true,align=TextAlign.Center)
                            Label(descriptions[i],13,c=soft.copy(alpha=.88f),align=TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@Composable fun ColumnScope.FocusPanel(m:Study,constrainHeight:Boolean=false){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Icon(Icons.Rounded.Schedule,null,tint=lavender)
                Spacer(Modifier.width(9.dp))
                Box(Modifier.weight(1f)){Label("Focus Timer",18,true)}
                IconButton({m.focusFull=true}){Icon(Icons.Rounded.Fullscreen,"Full screen focus timer",tint=lavender)}
            }
            FocusPresets(m)
            BoxWithConstraints(
                Modifier.fillMaxWidth()
                    .then(if(constrainHeight) Modifier.weight(1f) else Modifier)
                    .padding(horizontal=8.dp,vertical=4.dp),
                contentAlignment=Alignment.Center
            ){
                val byWidth=maxWidth*.62f
                val byHeight=if(constraints.hasBoundedHeight && maxHeight!=Dp.Infinity) maxHeight-8.dp else 198.dp
                val ringSize=minOf(byWidth,byHeight).coerceIn(112.dp,198.dp)
                val fraction by animateFloatAsState(m.left/(60f*m.minutes),tween(460),label="Countdown")
                val stroke=(ringSize*.028f).coerceIn(4.dp,6.dp)
                Box(Modifier.size(ringSize),contentAlignment=Alignment.Center){
                    CircularProgressIndicator(progress={fraction},modifier=Modifier.fillMaxSize(),strokeWidth=stroke,color=lavender,trackColor=Color.White.copy(.1f))
                    if(m.end!=0L)Box(Modifier.fillMaxSize()){Beam()}
                    CountdownText(m.left,ringSize)
                }
            }
            if(m.left==0)Label("Session complete ✨",c=lavender)
            FocusActions(m)
}

internal const val DAILY_GOAL = 360

@Composable fun DailyCard(m:Study){
    val hue=purple
    val time=m.studied
    val progress=((time+m.todaySeconds/60f)/m.goalMinutes).coerceAtMost(1f)
    val arc by animateFloatAsState(progress,tween(750),label="Daily progress")
    Row(Modifier.fillMaxWidth().heightIn(min=216.dp).liquid{m.page=3}.glass().background(Brush.horizontalGradient(
        listOf(hue.copy(.095f),Color.Transparent,hue.copy(.035f))))
        .padding(horizontal=10.dp,vertical=28.dp),
        verticalAlignment=Alignment.CenterVertically){
        BoxWithConstraints(Modifier.weight(1f).padding(horizontal=10.dp),contentAlignment=Alignment.Center){
            val ringSize=maxWidth.coerceIn(104.dp,148.dp)
            val pctSize=(ringSize.value*.215f).toInt().coerceIn(20,28)
            val subSize=(ringSize.value*.09f).toInt().coerceIn(10,12)
            Box(Modifier.size(ringSize),contentAlignment=Alignment.Center){
                Canvas(Modifier.fillMaxSize()){
                    val width=(size.minDimension*.082f).coerceIn(7.dp.toPx(),11.dp.toPx())
                    val radius=(size.minDimension-width)/2
                    drawCircle(Color.White.copy(.105f),radius,style=Stroke(width))
                    drawArc(Brush.linearGradient(listOf(lerp(hue,Color.White,.6f),hue,lerp(hue,Color.White,.4f))),
                        -90f,360f*arc,false,center-Offset(radius,radius),
                        androidx.compose.ui.geometry.Size(radius*2,radius*2),style=Stroke(width,cap=StrokeCap.Round))
                }
                Column(horizontalAlignment=Alignment.CenterHorizontally){
                    Label("${(progress*100).toInt()}%",pctSize,true)
                    Label("Today's Goal",subSize,c=soft)
                }
            }
        }
        VerticalDivider(Modifier.height(126.dp),color=Color(0x21ffffff))
        Column(Modifier.weight(1.05f).padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(24.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.size(30.dp),contentAlignment=Alignment.Center){
                    StreakFlame(m.streak,30.dp)
                }
                Spacer(Modifier.width(10.dp))
                Label("${m.streak} ",17,true)
                Label("Day Streak",16,c=soft)
            }
            Row {
                Box(Modifier.size(30.dp),contentAlignment=Alignment.Center){
                    Icon(Icons.Rounded.Schedule,null,Modifier.size(29.dp),tint=lavender)
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Label(studyLabel(time,m.todaySeconds),19,true)
                    Label("Study Time",14,c=soft)
                }
            }
        }
    }
}

@Composable fun StreakFlame(streak:Int,size:Dp=30.dp){
    val active=streak>0
    if(!active){
        Icon(Icons.Rounded.LocalFireDepartment,null,Modifier.size(size),tint=Color(0xffe4b392).copy(alpha=.55f))
        return
    }
    val inf=rememberInfiniteTransition(label="StreakFlame")
    val flicker by inf.animateFloat(0f,1f,infiniteRepeatable(tween(520,easing=FastOutSlowInEasing),RepeatMode.Reverse),label="Flicker")
    val sway by inf.animateFloat(-5f,5f,infiniteRepeatable(tween(680,easing=FastOutSlowInEasing),RepeatMode.Reverse),label="Sway")
    val glow by inf.animateFloat(.32f,.68f,infiniteRepeatable(tween(780,easing=FastOutSlowInEasing),RepeatMode.Reverse),label="Glow")
    val flameColor=lerp(Color(0xffff7a3d),Color(0xffffcf5c),flicker)
    Box(Modifier.size(size),contentAlignment=Alignment.Center){
        Box(
            Modifier.requiredSize(size*1.45f)
                .graphicsLayer{
                    scaleX=.92f+flicker*.22f
                    scaleY=.92f+flicker*.22f
                    alpha=glow
                }
                .background(Brush.radialGradient(listOf(Color(0xffff9a3c),Color(0xffff5e2b).copy(alpha=.35f),Color.Transparent)))
        )
        Icon(
            Icons.Rounded.LocalFireDepartment,
            null,
            Modifier.size(size).graphicsLayer{
                transformOrigin=TransformOrigin(.5f,.92f)
                scaleX=1.04f-flicker*.08f
                scaleY=.94f+flicker*.16f
                rotationZ=sway
            },
            tint=flameColor
        )
    }
}

@Composable fun Beam(){
    val tint=lavender
    val angle by rememberInfiniteTransition(label="Session").animateFloat(0f,360f,
        infiniteRepeatable(tween(7200,easing=LinearEasing)),label="Light")
    Canvas(Modifier.fillMaxSize()){
        rotate(angle){
            drawArc(Brush.sweepGradient(listOf(Color.Transparent,tint,Color.Transparent,Color.Transparent)),
                0f,240f,false,style=Stroke(4.dp.toPx()))
        }
    }
}
