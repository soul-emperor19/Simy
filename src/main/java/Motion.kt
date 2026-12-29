package app.simy.study

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private fun Modifier.response(source:MutableInteractionSource)=composed {
    val hovered by source.collectIsHoveredAsState()
    var down by remember { mutableStateOf(false) }
    LaunchedEffect(source){
        var release:Job?=null
        source.interactions.collect {
            when(it){
                is PressInteraction.Press -> { release?.cancel(); down=true }
                is PressInteraction.Release -> release=launch { delay(52); down=false }
                is PressInteraction.Cancel -> down=false
                else -> Unit
            }
        }
    }
    val zoom by animateFloatAsState(
        when { down -> .947f; hovered -> 1.023f; else -> 1f },
        if(down) tween(85, easing=LinearOutSlowInEasing) else spring(.62f,520f),
        label="Touch scale")
    val light by animateFloatAsState(if(hovered && !down) 1f else 0f,tween(155),label="Lift")
    graphicsLayer {
        scaleX=zoom
        scaleY=zoom
        translationY=-2.dp.toPx()*light
        alpha=1f-(1f-zoom).coerceAtLeast(0f)*1.5f
    }
}

fun Modifier.liquid(action:()->Unit)=composed {
    val source=remember { MutableInteractionSource() }
    response(source).clickable(interactionSource=source,indication=null,onClick=action)
}

@Composable fun Action(onClick:()->Unit,enabled:Boolean=true,plain:Boolean=false,content:@Composable RowScope.()->Unit){
    val source=remember { MutableInteractionSource() }
    val mod=Modifier.response(source).animateContentSize()
    if(plain) TextButton(onClick,mod,enabled,interactionSource=source,content=content)
    else Button(onClick,mod,enabled,interactionSource=source,content=content)
}

@Composable fun Glyph(onClick:()->Unit,content:@Composable ()->Unit){
    val source=remember { MutableInteractionSource() }
    IconButton(onClick,Modifier.response(source),interactionSource=source,content=content)
}

fun AnimatedContentTransitionScope<Int>.pageMotion():ContentTransform {
    val direction=if(targetState>initialState) 1 else -1
    val glide=CubicBezierEasing(.18f,.85f,.22f,1f)
    val enter=fadeIn(tween(215,55)) + slideInHorizontally(tween(375,easing=glide)){direction*it/4} +
        scaleIn(tween(365,easing=glide),initialScale=.955f)
    val exit=fadeOut(tween(145)) + slideOutHorizontally(tween(245,easing=glide)){-direction*it/7} +
        scaleOut(tween(220),targetScale=.96f)
    return enter togetherWith exit
}

@Composable fun Dock(m:Study){
    val ids=listOf(0,1,6,5)
    val selected=ids.indexOf(m.page)
    val slot by animateFloatAsState(selected.coerceAtLeast(0).toFloat(),spring(.78f,430f),label="Tab glide")
    val visible by animateFloatAsState(if(selected<0)0f else 1f,tween(140),label="Tab visibility")
    BoxWithConstraints(Modifier.fillMaxWidth().glass().background(Color(0x2e10121a)).padding(vertical=9.dp)){
        val width=maxWidth/4
        Box(Modifier.offset { IntOffset((width.toPx()*(slot+.5f)-29.dp.toPx()).toInt(),0) }
            .size(58.dp,32.dp).graphicsLayer { alpha=visible }
            .background(Brush.verticalGradient(listOf(lavender.copy(.33f),lavender.copy(.13f))),CircleShape)
            .border(1.dp,Color.White.copy(.26f),CircleShape))
        Row(Modifier.fillMaxWidth()){
            ids.forEachIndexed { i,id ->
                val active=selected==i
                val tint by animateColorAsState(if(active)lavender else soft,tween(190),label="Tab tint")
                val pop by animateFloatAsState(if(active)1.11f else 1f,spring(.5f,520f),label="Tab icon")
                Column(Modifier.weight(1f).liquid{m.page=id},horizontalAlignment=Alignment.CenterHorizontally){
                    Box(Modifier.size(58.dp,32.dp),contentAlignment=Alignment.Center){
                        Icon(listOf(Icons.Rounded.Home,Icons.Rounded.EventAvailable,Icons.Rounded.Settings,Icons.Rounded.PersonOutline)[i],
                            null,Modifier.graphicsLayer{scaleX=pop;scaleY=pop},tint=tint)
                    }
                    Spacer(Modifier.height(4.dp))
                    Label(listOf("Home","Planner","Settings","Profile")[i],12,active,tint)
                }
            }
        }
    }
}
