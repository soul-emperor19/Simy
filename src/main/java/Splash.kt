package app.simy.study

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun AppEntry(m: Study) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val appPrefs = remember { ctx.getSharedPreferences("simy_onboarding", 0) }
    var stage by remember { mutableIntStateOf(0) } // 0 = splash, 1 = name/guest, 2 = main app

    LaunchedEffect(Unit) {
        delay(if(appPrefs.getBoolean("onboarded",false)) 180L else 900L)
        val done = appPrefs.getBoolean("onboarded", false)
        stage = if (done) 2 else 1
    }

    Crossfade(targetState = stage, animationSpec = tween(260), label = "AppEntry") { current ->
        when (current) {
            0 -> SplashScreen(m)
            1 -> WelcomeScreen(m) { chosenName ->
                m.name = chosenName
                m.customize()
                appPrefs.edit().putBoolean("onboarded", true).apply()
                stage = 2
            }
            else -> TimerHost(m)
        }
    }
}

@Composable
private fun SplashScreen(m: Study) {
    val hue = purple
    val tint = lavender
    val peach = Color(0xffe4bea0)
    val inf = rememberInfiniteTransition(label = "Splash")
    val pulse by inf.animateFloat(
        0.95f,
        1.08f,
        infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "LogoPulse"
    )
    val progress = remember { Animatable(0f) }
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enter.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(820, easing = FastOutSlowInEasing))
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xff0c0e15))
            .drawBehind { backdropWash(hue, m.wall.toFloat()) }
            .windowInsetsPadding(WindowInsets.systemBars),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 32.dp)
                .graphicsLayer {
                    alpha = enter.value
                    translationY = (1f - enter.value) * 26.dp.toPx()
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(Modifier.size(134.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .requiredSize(176.dp)
                        .graphicsLayer {
                            scaleX = pulse
                            scaleY = pulse
                            alpha = 0.55f
                        }
                        .background(
                            Brush.radialGradient(
                                listOf(tint.copy(0.42f), hue.copy(0.18f), Color.Transparent)
                            )
                        )
                )
                Box(
                    Modifier
                        .size(106.dp)
                        .clip(CircleShape)
                        .glass()
                        .padding(18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.simy),
                        contentDescription = "Simy logo",
                        modifier = Modifier.fillMaxSize().clip(CircleShape)
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "Simy",
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp,
                    color = Color.White
                )
                Label("Your Study, Our Priority", 14, c = soft.copy(0.85f), align = TextAlign.Center)
            }
        }

        // Sleek bottom loading progress bar over 3s
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 42.dp)
                .width(170.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(0.12f))
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.value)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(listOf(hue, tint, peach)))
                )
            }
            Label("Loading your study space…", 11, c = soft.copy(0.6f), align = TextAlign.Center)
        }
    }
}

@Composable
private fun WelcomeScreen(m: Study, onContinue: (String) -> Unit) {
    val hue = purple
    val tint = lavender
    val peach = Color(0xffe4bea0)
    var name by remember { mutableStateOf("") }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xff0c0e15))
            .drawBehind { backdropWash(hue, m.wall.toFloat()) }
            .windowInsetsPadding(WindowInsets.systemBars)
            .imePadding()
            .padding(22.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .glass()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(peach.copy(0.16f))
                    .border(1.dp, peach.copy(0.35f), RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(30.dp), tint = peach)
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Label("Welcome to Simy ✨", 24, true, align = TextAlign.Center)
                Label(
                    "Enter your name to personalize your study space, or continue as a guest.",
                    13,
                    c = soft.copy(0.82f),
                    align = TextAlign.Center
                )
            }

            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(24) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Label("Your name", 14, c = soft.copy(0.55f)) },
                leadingIcon = { Icon(Icons.Rounded.PersonOutline, null, tint = tint) },
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tint.copy(0.75f),
                    unfocusedBorderColor = Color.White.copy(0.18f),
                    focusedContainerColor = Color.White.copy(0.06f),
                    unfocusedContainerColor = Color.White.copy(0.04f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = tint
                )
            )

            val canStart = name.isNotBlank()
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        if (canStart) Brush.linearGradient(listOf(lerp(hue, Color.White, 0.25f), hue))
                        else Brush.linearGradient(listOf(Color.White.copy(0.09f), Color.White.copy(0.06f)))
                    )
                    .border(
                        1.dp,
                        if (canStart) Color.White.copy(0.35f) else Color.White.copy(0.12f),
                        RoundedCornerShape(16.dp)
                    )
                    .clickable(enabled = canStart) { onContinue(name.trim()) },
                contentAlignment = Alignment.Center
            ) {
                Label(
                    "Get Started",
                    15,
                    true,
                    if (canStart) Color(0xff141720) else soft.copy(0.55f),
                    TextAlign.Center
                )
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(0.06f))
                    .border(1.dp, Color.White.copy(0.16f), RoundedCornerShape(16.dp))
                    .clickable { onContinue(name.trim().ifBlank { "Guest" }) },
                contentAlignment = Alignment.Center
            ) {
                Label("Continue as Guest", 14, true, tint, TextAlign.Center)
            }
        }
    }
}
