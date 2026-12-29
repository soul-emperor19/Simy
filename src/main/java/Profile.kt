package app.simy.study

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.ApiException
import kotlinx.coroutines.launch

val palettes=listOf(
    "Iris" to Color(0xff9896cd),
    "Ocean" to Color(0xff729ac6),
    "Sage" to Color(0xff80ae9b),
    "Rose" to Color(0xffca899c),
    "Honey" to Color(0xffd4a367),
    "Mist" to Color(0xff7db2bd),
    "Violet" to Color(0xffa77bf3),
    "Coral" to Color(0xffe08a7c),
    "Mint" to Color(0xff6bc9a8),
    "Amber" to Color(0xffe0b45c),
    "Sky" to Color(0xff6fb3e8),
    "Slate" to Color(0xff98a4b8)
)

@Composable fun Portrait(id:Int,size:Dp,active:Boolean){
    val mod=Modifier.size(size).border(2.dp,if(active) lavender else Color.White.copy(.15f),CircleShape)
        .padding(if(active)4.dp else 1.dp).clip(CircleShape)
    if(id<0) Image(painterResource(R.drawable.sky),"Twilight",mod,contentScale=ContentScale.Crop,alignment=Alignment.CenterEnd)
    else {
        val sheet=ImageBitmap.imageResource(R.drawable.avatars)
        val n=sheet.width/3
        val tile=remember(sheet,id){BitmapPainter(sheet,IntOffset(id%3*n,id/3*n),IntSize(n,n))}
        Image(tile,"Avatar ${id+1}",mod)
    }
}

@Composable private fun Panel(content:@Composable ColumnScope.()->Unit){
    Column(Modifier.fillMaxWidth().glass().animateContentSize().padding(18.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp),content=content)
}

@Composable fun Profile(m:Study)=key(m.email){
    var mode by remember { mutableIntStateOf(1) }
    var edit by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(m.name) }
    var tagline by remember { mutableStateOf(m.prefs.getString("tagline","Student · Dream Big ✨")!!) }
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val firebaseReady=remember { FirebaseSync.isReady(ctx) }
    val guest=m.email.isEmpty()
    val peach=Color(0xffe4bea0)
    val sage=Color(0xff83c6a1)
    val tasks=remember(m.data){ m.items.filter{!it.has("answer")} }
    val goalsDone=tasks.count{it.optBoolean("done")}
    val totalLabel=when {
        m.total<=0 -> "0m"
        m.total<60 -> "${m.total}m"
        m.total%60==0 -> "${m.total/60}h"
        else -> "${m.total/60}h ${m.total%60}m"
    }
    // 1. Hero Profile Card (Avatar + Edit badge, Name, Tagline, School pill)
    Column(
        Modifier.fillMaxWidth().glass().animateContentSize().padding(18.dp),
        verticalArrangement=Arrangement.spacedBy(14.dp)
    ){
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(16.dp)
        ){
            Box(Modifier.size(96.dp).liquid{edit=!edit;name=m.name}){
                Box(
                    Modifier.fillMaxSize().clip(CircleShape)
                        .background(Brush.radialGradient(listOf(lavender.copy(.35f),Color.Transparent))),
                    contentAlignment=Alignment.Center
                ){
                    Crossfade(m.avatar,label="Portrait"){ Portrait(it,88.dp,true) }
                }
                Box(
                    Modifier.align(Alignment.BottomEnd).size(30.dp)
                        .clip(CircleShape)
                        .background(Color(0xff161923))
                        .border(1.5.dp,lavender.copy(.55f),CircleShape),
                    contentAlignment=Alignment.Center
                ){
                    Icon(Icons.Rounded.Edit,"Edit profile",Modifier.size(15.dp),tint=Color.White)
                }
            }
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)){
                Label(m.name,24,true)
                Label(tagline,13,c=soft.copy(alpha=.88f))
            }
        }
        AnimatedVisibility(edit){
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)){
                OutlinedTextField(
                    value=name,
                    onValueChange={
                        val clean=it.take(24)
                        name=clean
                        if(clean.isNotBlank()){
                            m.name=clean.trim()
                            m.customize()
                        }
                    },
                    Modifier.fillMaxWidth(),
                    singleLine=true,
                    shape=RoundedCornerShape(15.dp),
                    label={Text("Display name")}
                )
                OutlinedTextField(
                    value=tagline,
                    onValueChange={
                        val clean=it.take(40)
                        tagline=clean
                        m.prefs.edit().putString("tagline",clean.trim().ifBlank{"Student · Dream Big ✨"}).apply()
                    },
                    Modifier.fillMaxWidth(),
                    singleLine=true,
                    shape=RoundedCornerShape(15.dp),
                    label={Text("Tagline")}
                )
                Label("Choose your avatar",14,true,lavender)
                repeat(2){r->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        repeat(5){j->
                            val id=r*5+j-1
                            Box(Modifier.weight(1f).liquid{m.avatar=id;m.customize()},contentAlignment=Alignment.Center){
                                Portrait(id,52.dp,m.avatar==id)
                            }
                        }
                    }
                }
            }
        }
    }

    // 2. 3-Column Stats Glass Bar (Total Study | Goals Done | Day Streak)
    Row(
        Modifier.fillMaxWidth().glass().padding(horizontal=10.dp,vertical=16.dp),
        verticalAlignment=Alignment.CenterVertically
    ){
        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)){
            Icon(Icons.AutoMirrored.Rounded.MenuBook,null,Modifier.size(22.dp),tint=lavender)
            Label(totalLabel,19,true)
            Label("Total Study",11,c=soft.copy(alpha=.8f))
        }
        VerticalDivider(Modifier.height(50.dp),color=Color.White.copy(.14f))
        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)){
            Icon(Icons.Rounded.CheckCircle,null,Modifier.size(22.dp),tint=sage)
            Label("$goalsDone",19,true)
            Label("Goals Done",11,c=soft.copy(alpha=.8f))
        }
        VerticalDivider(Modifier.height(50.dp),color=Color.White.copy(.14f))
        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)){
            StreakFlame(m.streak,22.dp)
            Label("${m.streak}",19,true)
            Label("Day Streak",11,c=soft.copy(alpha=.8f))
        }
    }

    // 3. Account / Sign In / Sign Up Card
    Panel {
        if(guest){
            Label("Account",17,true)
            Label("Guest profile · Stored locally on this device",12,c=soft.copy(alpha=.75f))
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(.35f),CircleShape).padding(4.dp)){
                listOf("Sign in","Sign up").forEachIndexed { i,title ->
                    val selected=mode==i+1
                    val color by animateColorAsState(if(selected)purple.copy(.31f) else Color.Transparent,label="Account tab")
                    Box(Modifier.weight(1f).liquid{mode=i+1}.background(color,CircleShape).padding(vertical=11.dp),contentAlignment=Alignment.Center){
                        Label(title,15,true)
                    }
                }
            }
            Login(m,mode==2)
        } else {
            Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        Label("Account",15,true)
                        val st=FirebaseSync.syncStatus
                        if(firebaseReady && st!="Idle"){
                            Box(
                                Modifier.clip(CircleShape)
                                    .background(if(st=="Synced")sage.copy(.18f) else lavender.copy(.14f))
                                    .border(1.dp,if(st=="Synced")sage.copy(.35f) else lavender.copy(.28f),CircleShape)
                                    .padding(horizontal=8.dp,vertical=2.dp)
                            ){
                                Label(if(st=="Synced")"Synced ✓" else st,10,true,if(st=="Synced")sage else lavender)
                            }
                        }
                    }
                    Label(m.email,12,c=soft.copy(alpha=.75f))
                }
                Action({
                    FirebaseSync.signOut(ctx)
                    m.switchTo("")
                },plain=true){Text("Sign out")}
            }
            AdminPanel(m)
            if(m.accounts.profile("").getString("data","[]")!="[]" || m.accounts.profile("").getInt("total",0)>0){
                TextButton({FirebaseSync.mergeGuestIntoCurrent(m)}){Text("Import study data from guest")}
            }
        }
    }
}

@Composable fun Settings(m:Study)=key(m.email){
    Panel {
        Row(verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.weight(1f)){Label("Daily study goal",17,true)}
            Label("${m.goalMinutes/60}h / day",14,true,lavender)
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(.055f))
                .border(1.dp,Color.White.copy(.12f),RoundedCornerShape(16.dp))
                .padding(4.dp),
            verticalArrangement=Arrangement.spacedBy(4.dp)
        ){
            listOf(listOf(1,2,3,4,5),listOf(6,7,8,9,10)).forEach { row ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    row.forEach { hrs ->
                        val mins=hrs*60
                        val selected=m.goalMinutes==mins
                        Box(
                            Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                .then(
                                    if(selected) Modifier
                                        .background(Brush.linearGradient(listOf(lerp(purple,Color.White,.28f),purple.copy(.88f))))
                                        .border(1.dp,Color.White.copy(.35f),RoundedCornerShape(12.dp))
                                    else Modifier
                                )
                                .liquid{m.setGoal(mins)}
                                .padding(vertical=9.dp),
                            contentAlignment=Alignment.Center
                        ){
                            Label("${hrs}h",13,b=selected,c=if(selected)Color(0xff141720) else soft)
                        }
                    }
                }
            }
        }
    }
    Panel {
        Row(verticalAlignment=Alignment.CenterVertically){
            Box(Modifier.weight(1f)){Label("Colour theme",17,true)}
            Label(palettes[m.theme].first,14,true,lavender)
        }
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
            palettes.chunked(6).forEachIndexed { rowIdx, rowItems ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    rowItems.forEachIndexed { colIdx, (_, color) ->
                        val i=rowIdx*6+colIdx
                        Box(Modifier.size(43.dp).liquid{m.theme=i;m.customize()}
                            .border(2.dp,if(m.theme==i)Color.White else Color.Transparent,CircleShape)
                            .padding(4.dp).background(Brush.linearGradient(listOf(lerp(color,Color.White,.42f),color,lerp(color,Color.Black,.28f))),CircleShape),contentAlignment=Alignment.Center){
                            if(m.theme==i)Icon(Icons.Rounded.Check,"Selected",Modifier.size(20.dp),tint=Color(0xff141519))
                        }
                    }
                }
            }
        }
        Label("Background",17,true)
        val walls=listOf("Dawn","Waves","Halo","Aurora","Cosmos","Prism")
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
            walls.chunked(3).forEachIndexed { rowIdx, rowItems ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    rowItems.forEachIndexed { colIdx, title ->
                        val i=rowIdx*3+colIdx
                        val hue=purple
                        val dark=Color(0xff101216)
                        Box(
                            Modifier.weight(1f).height(72.dp).liquid{m.wall=i;m.customize()}
                                .clip(RoundedCornerShape(17.dp)).background(dark).drawBehind{
                                    backdropWash(hue,i.toFloat())
                                }.border(1.5.dp,if(m.wall==i)lavender else Color.White.copy(.14f),RoundedCornerShape(17.dp)).padding(8.dp),
                            contentAlignment=Alignment.BottomCenter
                        ){
                            Label(title,12,true)
                        }
                    }
                }
            }
        }
    }
    AppLockPanel(m)
    Panel {
        val updates=LocalUpdates.current
        AnnouncementOption()
        HistoryButton()
        HorizontalDivider()
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Label("Simy "+BuildConfig.VERSION_NAME,15,true)
                Label("Build "+BuildConfig.VERSION_CODE,12,c=soft)
            }
            TextButton({updates.check()}){Text(updates.label)}
        }
    }
}

@Composable private fun Login(m:Study,create:Boolean){
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember(create) { mutableStateOf("") }
    var visible by remember(create) { mutableStateOf(false) }
    var error by remember(create) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    val corners=RoundedCornerShape(17.dp)
    if(create) OutlinedTextField(username,{username=it.take(24)},Modifier.fillMaxWidth(),singleLine=true,shape=corners,label={Text("Your name")})
    OutlinedTextField(email,{email=it.take(254)},Modifier.fillMaxWidth(),singleLine=true,shape=corners,
        label={Text("Email")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Email))
    OutlinedTextField(password,{password=it},Modifier.fillMaxWidth(),singleLine=true,shape=corners,
        label={Text("Password")},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),
        visualTransformation=if(visible)VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon={Glyph({visible=!visible}){Icon(if(visible)Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,"Toggle password")}})
    if(error.isNotEmpty())Label(error,13,c=Color(0xffffb3bb))
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val firebaseReady=remember { FirebaseSync.isReady(ctx) }
    val googleLauncher=rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ){ res ->
        val task=GoogleSignIn.getSignedInAccountFromIntent(res.data)
        try {
            val account=task.getResult(ApiException::class.java)
            val idToken=account.idToken
            if(idToken.isNullOrBlank()){
                error="Google sign-in failed: missing token."
                busy=false
            } else {
                busy=true
                scope.launch {
                    try {
                        val result=FirebaseSync.signInWithGoogleToken(idToken)
                        result.onSuccess { (gEmail, gName) ->
                            m.switchTo(gEmail)

                            if(gName.isNotBlank() && (m.name.isBlank() || m.name=="Guest" || m.name=="Student")){
                                m.name=gName.take(24)
                                m.prefs.edit().putString("name",m.name).apply()
                            }
                            FirebaseSync.pullAsync(m)
                            error=""
                        }.onFailure {
                            error=it.localizedMessage ?: "Google sign-in failed."
                        }
                    } finally { busy=false }
                }
            }
        } catch (e: ApiException) {
            busy=false
            if(e.statusCode!=12501) error="Google sign-in failed (${e.statusCode})."
        }
    }
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    Button({
        focus.clearFocus()
        val id=email.trim().lowercase()
        error=when {
            create && username.isBlank()->"Enter your name."
            !android.util.Patterns.EMAIL_ADDRESS.matcher(id).matches()->"Enter a valid email address."
            password.length<8 || password.isBlank()->"Use at least 8 characters."
            else->""
        }
        if(error.isEmpty()){
            busy=true
            scope.launch {
                try {
                    val result=if(firebaseReady){
                        FirebaseSync.authenticate(ctx,id,password,create,username.trim())
                    } else {
                        m.accounts.authenticate(id,password,create,username.trim(),m.avatar,m.theme,m.wall)
                    }
                    if(result==null){
                        m.switchTo(id)

                        if(create && username.isNotBlank()){
                            m.name=username.trim()
                            m.customize()
                        }
                        if(firebaseReady){
                            if(create) FirebaseSync.pushAsync(m) else FirebaseSync.pullAsync(m)
                        }
                    } else error=result
                } finally {busy=false}
            }
        }
    },Modifier.fillMaxWidth().height(49.dp),enabled=!busy){
        if(busy)CircularProgressIndicator(Modifier.size(22.dp)) else Text(if(create)"Create account" else "Sign in")
    }
    if(!create && firebaseReady){
        TextButton(
            onClick={
                val id=email.trim().lowercase()
                if(!android.util.Patterns.EMAIL_ADDRESS.matcher(id).matches()){
                    error="Enter your email above to reset password."
                } else {
                    busy=true
                    scope.launch {
                        try {
                            val res=FirebaseSync.sendPasswordReset(ctx,id)
                            error=res ?: "Password reset link sent to $id."
                        } finally { busy=false }
                    }
                }
            },
            enabled=!busy
        ){
            Label("Forgot password?",12,true,lavender)
        }
    }
    if(firebaseReady){
        Row(
            Modifier.fillMaxWidth().padding(vertical=2.dp),
            verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)
        ){
            HorizontalDivider(Modifier.weight(1f),color=Color.White.copy(.12f))
            Label("OR",11,c=soft.copy(.6f))
            HorizontalDivider(Modifier.weight(1f),color=Color.White.copy(.12f))
        }
        Box(
            Modifier.fillMaxWidth().height(48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(.08f))
                .border(1.dp,Color.White.copy(.20f),RoundedCornerShape(16.dp))
                .clickable(enabled=!busy){
                    error=""
                    val intent=FirebaseSync.googleSignInIntent(ctx)
                    if(intent!=null){
                        busy=true
                        googleLauncher.launch(intent)
                    } else {
                        error="Google Sign-In config missing in google-services.json."
                    }
                },
            contentAlignment=Alignment.Center
        ){
            Row(
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(10.dp)
            ){
                Box(
                    Modifier.size(22.dp).clip(CircleShape).background(Color.White),
                    contentAlignment=Alignment.Center
                ){
                    Label("G",13,true,Color(0xff1a73e8))
                }
                Label("Continue with Google",14,true,Color.White)
            }
        }
    }
    Label(
        if(firebaseReady)"Synced with Firebase cloud. All streaks, goals, tasks & progress stay linked to your account."
        else "Local mode · Add google-services.json to enable Firebase cloud sync.",
        12,
        c=soft
    )
}
