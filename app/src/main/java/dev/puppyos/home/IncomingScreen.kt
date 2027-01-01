package dev.puppyos.home

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import kotlin.math.roundToInt

@Composable
internal fun IncomingScreen(caller: String, status: String, scene: PuppyScene?, respond: (Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight && maxWidth >= 620.dp
        val window = LocalActivity.current?.window
        if (window != null) DisposableEffect(window, wide) {
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            val status = bars.isAppearanceLightStatusBars
            val navigation = bars.isAppearanceLightNavigationBars
            val contrast = window.isNavigationBarContrastEnforced
            bars.isAppearanceLightStatusBars = false
            if (!wide) {
                bars.isAppearanceLightNavigationBars = false
                window.isNavigationBarContrastEnforced = false
            }
            onDispose {
                bars.isAppearanceLightStatusBars = status
                bars.isAppearanceLightNavigationBars = navigation
                window.isNavigationBarContrastEnforced = contrast
            }
        }
        if (scene == null) {
            Image(painterResource(R.drawable.puppy_start), null, Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
        }
        // Keep the room and ringing receiver visible between the name and controls.
        val shade = if (wide) Brush.horizontalGradient(
            0f to Color(0xe80c111b), .35f to Color(0xbf111520), .64f to Color(0x2214151d)
        ) else Brush.verticalGradient(
            0f to Color(0xce0e1420), .17f to Color(0xa0161922), .4f to Color(0x11131920),
            .56f to Color(0x14131920), .77f to Color(0xb914151f), 1f to Color(0xed0d101a)
        )
        Box(Modifier.fillMaxSize().background(shade))
        if (scene != null) RingingPhone(scene)
        Box(Modifier.fillMaxSize().safeDrawingPadding(),
            contentAlignment = if (wide) AbsoluteAlignment.CenterLeft else Alignment.Center) {
            Column(Modifier.fillMaxWidth(if (wide) .47f else 1f)
                .widthIn(max = 476.dp).fillMaxHeight().verticalScroll(rememberScrollState())
                .padding(horizontal = if (wide) 18.dp else 26.dp,
                    vertical = if (wide) 16.dp else 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.weight(if (wide) .25f else .055f))
                BasicText(caller, maxLines = 1, style = TextStyle(
                    fontWeight = FontWeight.Medium, color = Color.White, letterSpacing = (-.9).sp,
                    textAlign = TextAlign.Center, shadow = Shadow(Color(0x42000000), Offset(0f,2f),8f)),
                    autoSize = TextAutoSize.StepBased(15.sp, if (wide) 33.sp else 40.sp, 1.sp))
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(painterResource(R.drawable.handset),null,Modifier.size(15.dp),Color.White.copy(.82f))
                    Text(status,color = Color.White.copy(.88f),fontSize = 18.sp)
                }
                Spacer(Modifier.height(20.dp))
                Spacer(Modifier.weight(1f))
                CallSlider(respond)
                if (wide) Spacer(Modifier.weight(.25f))
            }
        }
    }
}

@Composable
private fun CallSlider(respond: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    val latestResponse by rememberUpdatedState(respond)
    BoxWithConstraints(Modifier.widthIn(max = 382.dp).fillMaxWidth().height(80.dp),
        contentAlignment = Alignment.Center) {
        val travel = (constraints.maxWidth - constraints.maxHeight).coerceAtLeast(1).toFloat()
        // Capture the starting paw on the fixed track. Crossing the other paw
        // during a swipe must never change which action will be submitted.
        var selected by remember(travel) { mutableStateOf<Boolean?>(null) }
        var drag by remember(travel) { mutableFloatStateOf(0f) }
        val returning by animateFloatAsState(drag, spring(.88f, 440f), label = "Return paw")
        val offset = if (selected != null) drag else returning.coerceIn(-1f,1f)
        val progress = kotlin.math.abs(offset)
        val green = Color(0xff0caa55)
        val red = Color(0xffed3448)
        val accent = if (offset >= 0) green else red
        Box(Modifier.fillMaxSize().clip(CircleShape)
            .background(Brush.verticalGradient(listOf(Color(0x49ffffff), Color(0x21ffffff))))
            .background(accent.copy(alpha = progress * .58f))
            .border(1.dp, Brush.verticalGradient(listOf(Color(0x80ffffff), Color(0x32ffffff))), CircleShape)
            .pointerInput(travel) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = down.position.x
                    val answer = when {
                        start <= size.height -> true
                        start >= size.width - size.height -> false
                        else -> return@awaitEachGesture
                    }
                    down.consume()
                    selected = answer
                    drag = 0f
                    val released = horizontalDrag(down.id) { change ->
                        val delta = (change.position.x - start) / travel
                        drag = if (answer) delta.coerceIn(0f,1f) else delta.coerceIn(-1f,0f)
                        change.consume()
                    }
                    val complete = released && kotlin.math.abs(drag) >= .80f
                    drag = 0f
                    selected = null
                    if (complete) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        latestResponse(answer)
                    }
                }
            }, contentAlignment = Alignment.Center) {
            SlideGuide(Modifier.graphicsLayer { alpha = (1f - 4f * progress).coerceIn(0f,1f) })
            if (progress > .38f) {
                Text(if (offset > 0) "Answer" else "Decline",
                    Modifier.align(if (offset > 0) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
                        .padding(horizontal = 24.dp)
                        .alpha(((progress - .38f) * 4f).coerceIn(0f,1f)),
                    color = Color.White, fontWeight = FontWeight.Medium, fontSize = 18.sp)
            }
            for (answer in listOf(true,false)) {
                val moving = if (answer) offset > 0f else offset < 0f
                val distance = if (moving) offset * travel else 0f
                val fade = if (moving) 1f else (1f - progress * 2.5f).coerceIn(0f,1f)
                Box(Modifier.align(if (answer) AbsoluteAlignment.CenterLeft else AbsoluteAlignment.CenterRight)
                    .absoluteOffset { IntOffset(distance.roundToInt(), 0) }
                    .padding(5.dp).size(70.dp).alpha(fade).shadow(4.dp, CircleShape)
                    .background(Color.White)
                    .border(2.dp, if (answer) green else red, CircleShape)
                    .semantics {
                        val label = if (answer) "Answer call" else "Decline call"
                        contentDescription = label
                        role = Role.Button
                        onClick(label) { latestResponse(answer); true }
                    }, contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_paw), null, Modifier.size(38.dp),
                        tint = if (answer) green else red)
                    if (!answer) Canvas(Modifier.fillMaxSize()) {
                        val a = Offset(size.width*.155f, size.height*.845f)
                        val b = Offset(size.width*.845f, size.height*.155f)
                        drawLine(Color.White, a, b, 6.dp.toPx(), StrokeCap.Round)
                        drawLine(red, a, b, 3.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideGuide(modifier: Modifier) {
    val pulse = rememberInfiniteTransition(label = "Swipe hint").animateFloat(
        0f, 1f, infiniteRepeatable(tween(1500, delayMillis = 420, easing = LinearEasing)),
        label = "Inward chevrons")
    Row(modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for (side in listOf(1,-1)) {
            Canvas(Modifier.size(24.dp)) {
                for (i in 0..1) {
                    val x = center.x + side * (i - .5f) * 8.dp.toPx()
                    val light = (1f - kotlin.math.abs(pulse.value - (.31f + i*.25f))*3f).coerceIn(0f,1f)
                    val color = Color.White.copy(.38f + .57f * light)
                    for (y in listOf(-1,1)) {
                        drawLine(color, Offset(x - side*3.dp.toPx(),center.y + y*6.dp.toPx()),
                            Offset(x + side*3.dp.toPx(),center.y),2.dp.toPx(),StrokeCap.Round)
                    }
                }
            }
            if (side == 1) Text("slide",color=Color.White,fontSize=20.sp,letterSpacing=(-.3).sp)
        }
    }
}
