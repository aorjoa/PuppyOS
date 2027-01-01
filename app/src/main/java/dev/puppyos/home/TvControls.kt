package dev.puppyos.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val FullscreenTint = Color(0xff1f7062)
private val PowerTint = Color(0xffbd392c)
private val CloseRed = Color(0xffd63b30)

@Composable
private fun PlayMark() {
    Canvas(Modifier.size(28.dp, 20.dp)) {
        drawRoundRect(Color(0xffff0033), cornerRadius = CornerRadius(5.dp.toPx()))
        drawPath(Path().apply {
            moveTo(size.width * .4f, size.height * .27f)
            lineTo(size.width * .4f, size.height * .73f)
            lineTo(size.width * .69f, size.height * .5f)
            close()
        }, Color.White)
    }
}

@Composable
private fun FullscreenMark(expanded: Boolean, tint: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 2.1.dp.toPx()
        val arm = w * .26f
        val inset = w * .10f
        if (expanded) {
            // Four inward corners to indicate exiting fullscreen back to Room View.
            val inner = w * .34f
            for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
                val cx = if (sx < 0) inner else w - inner
                val cy = if (sy < 0) inner else h - inner
                drawLine(tint, Offset(cx, cy), Offset(cx + sx * arm, cy), stroke, StrokeCap.Round)
                drawLine(tint, Offset(cx, cy), Offset(cx, cy + sy * arm), stroke, StrokeCap.Round)
            }
        } else {
            // Four outward corners to indicate expanding to fullscreen.
            for (i in 0..1) for (j in 0..1) {
                val x = if (i == 0) inset else w - inset
                val y = if (j == 0) inset else h - inset
                val dx = if (i == 0) arm else -arm
                val dy = if (j == 0) arm else -arm
                drawLine(tint, Offset(x, y), Offset(x + dx, y), stroke, StrokeCap.Round)
                drawLine(tint, Offset(x, y), Offset(x, y + dy), stroke, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun PowerMark(tint: Color = PowerTint) {
    Canvas(Modifier.size(22.dp)) {
        val stroke = 2.1.dp.toPx()
        drawArc(tint, -54f, 288f, false, style = Stroke(stroke, cap = StrokeCap.Round))
        drawLine(tint, Offset(center.x, 0f), center, stroke, StrokeCap.Round)
    }
}

@Composable
internal fun TvPower(powerOff: () -> Unit) {
    IconButton(onClick = powerOff, modifier = Modifier.semantics { contentDescription = "Turn off TV" }) {
        PowerMark()
    }
}

@Composable
private fun TvActionCircle(
    label: String,
    tint: Color,
    enabled: Boolean,
    active: Boolean,
    glass: Color,
    rim: BorderStroke,
    scale: Float,
    description: String,
    stateLabel: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit
) {
    val bg = when {
        !enabled -> glass.copy(alpha = .54f)
        active -> Color(0xebe4f5f0)
        else -> glass
    }
    val border = when {
        !enabled -> BorderStroke(1.dp, Color.White.copy(alpha = .45f))
        active -> BorderStroke(1.5.dp, tint.copy(alpha = .48f))
        else -> rim
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = bg,
        border = border,
        shadowElevation = if (enabled) 6.dp else 2.dp,
        modifier = modifier
            .size(94.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = ((scale - .72f) / .28f).coerceIn(0f, 1f)
            }
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
                if (stateLabel != null) stateDescription = stateLabel
            }
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            icon()
            Spacer(Modifier.height(6.dp))
            Text(
                label,
                color = if (enabled) tint else Ink.copy(alpha = .38f),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun TvMenu(
    browse: () -> Unit,
    fullscreen: () -> Unit,
    powerOff: () -> Unit,
    dismiss: () -> Unit,
    canFullscreen: Boolean = false,
    isFullScreen: Boolean = false
) {
    BackHandler(onBack = dismiss)
    val outside = remember { MutableInteractionSource() }
    val glass = Color(0xe8fffaf2)
    val rim = BorderStroke(1.2.dp, Color.White.copy(alpha = .85f))
    val scales = remember { List(4) { Animatable(.72f) } }
    LaunchedEffect(Unit) {
        scales.forEachIndexed { index, anim ->
            launch {
                delay(index * 36L)
                anim.animateTo(1f, spring(dampingRatio = .68f, stiffness = Spring.StiffnessMediumLow))
            }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = .20f))
            .clickable(outside, indication = null, onClick = dismiss)
            .safeDrawingPadding()
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        // Arc layout: YouTube (left), Fullscreen (top-center), Turn off (right),
        // with a small red X circle nestled below the center.
        Box(Modifier.size(width = 300.dp, height = 174.dp)) {
            TvActionCircle(
                label = "YouTube",
                tint = Ink,
                enabled = true,
                active = false,
                glass = glass,
                rim = rim,
                scale = scales[0].value,
                description = "Open YouTube",
                onClick = browse,
                modifier = Modifier.offset(x = 0.dp, y = 58.dp)
            ) { PlayMark() }

            TvActionCircle(
                label = if (isFullScreen) "Room View" else "Fullscreen",
                tint = FullscreenTint,
                enabled = canFullscreen,
                active = isFullScreen,
                glass = glass,
                rim = rim,
                scale = scales[1].value,
                description = if (isFullScreen) "Exit fullscreen to Room View" else "Fullscreen",
                stateLabel = if (canFullscreen) (if (isFullScreen) "Fullscreen" else "Room View") else "Unavailable",
                onClick = fullscreen,
                modifier = Modifier.offset(x = 103.dp, y = 0.dp)
            ) {
                FullscreenMark(
                    expanded = isFullScreen,
                    tint = if (canFullscreen) FullscreenTint else Ink.copy(alpha = .34f)
                )
            }

            TvActionCircle(
                label = "Turn off",
                tint = PowerTint,
                enabled = true,
                active = false,
                glass = glass,
                rim = rim,
                scale = scales[2].value,
                description = "Turn off TV",
                onClick = powerOff,
                modifier = Modifier.offset(x = 206.dp, y = 58.dp)
            ) { PowerMark(PowerTint) }

            val closeScale = scales[3].value
            Surface(
                onClick = dismiss,
                shape = CircleShape,
                color = Color(0xf0fdeceb),
                border = BorderStroke(1.6.dp, CloseRed.copy(alpha = .75f)),
                shadowElevation = 5.dp,
                modifier = Modifier
                    .offset(x = 126.dp, y = 122.dp)
                    .size(48.dp)
                    .graphicsLayer {
                        scaleX = closeScale
                        scaleY = closeScale
                        alpha = ((closeScale - .72f) / .28f).coerceIn(0f, 1f)
                    }
                    .semantics { contentDescription = "Close TV menu" }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(16.dp)) {
                        val stroke = 2.5.dp.toPx()
                        drawLine(CloseRed, Offset.Zero, Offset(size.width, size.height), stroke, StrokeCap.Round)
                        drawLine(CloseRed, Offset(size.width, 0f), Offset(0f, size.height), stroke, StrokeCap.Round)
                    }
                }
            }
        }
    }
}

@Composable
internal fun Modifier.onTvLongPress(enabled: Boolean, onLongPress: () -> Unit): Modifier {
    val active by rememberUpdatedState(enabled)
    val trigger by rememberUpdatedState(onLongPress)
    return pointerInput(Unit) {
        // Observe before WebView consumes the tap. Leave scrubbing and ordinary taps alone.
        awaitEachGesture {
            val down = awaitFirstDown(false, PointerEventPass.Initial)
            if (!active) return@awaitEachGesture
            val finished = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val point = event.changes.singleOrNull() ?: break
                    if (!point.pressed || (point.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                true
            }
            if (finished == null && active) {
                trigger()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    }
}

@Composable
internal fun TvScreen(
    isFullScreen: Boolean,
    toggleFullScreen: () -> Unit,
    browse: () -> Unit,
    powerOff: () -> Unit,
    canFullscreen: Boolean = true,
    onMenuOpen: () -> Unit = {},
    onOutsideTap: (() -> Unit)? = null,
    screenAlpha: Float = 1f,
    content: @Composable BoxScope.() -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val outsideSource = remember { MutableInteractionSource() }
    val tvSource = remember { MutableInteractionSource() }
    val backdropAlpha by animateFloatAsState(
        targetValue = if (isFullScreen) 1f else 0f,
        animationSpec = tween(240, easing = FastOutSlowInEasing),
        label = "tvBackdropAlpha"
    )
    val rootModifier = Modifier
        .fillMaxSize()
        .background(Color.Black.copy(alpha = backdropAlpha))
        .let { m ->
            if (!isFullScreen && !menu && onOutsideTap != null) {
                m.clickable(outsideSource, indication = null, onClick = onOutsideTap)
            } else m
        }
        .onTvLongPress(enabled = !menu) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onMenuOpen()
            menu = true
        }
    BoxWithConstraints(rootModifier, contentAlignment = Alignment.Center) {
        val ratio = constraints.maxWidth.toDouble() / constraints.maxHeight
        val width = maxWidth * Television.widthFraction(ratio).toFloat()
        val screenModifier = if (isFullScreen) {
            Modifier.fillMaxSize().displayCutoutPadding().imePadding()
        } else {
            Modifier.width(width).aspectRatio(Television.ASPECT.toFloat())
                .clickable(tvSource, indication = null) {}
        }
        Surface(
            screenModifier.graphicsLayer { alpha = screenAlpha },
            color = if (isFullScreen) Color.Black else Color(0xff141416),
            contentColor = Color.White
        ) {
            Box(contentAlignment = Alignment.Center, content = content)
        }
        if (menu) {
            TvMenu(
                browse = {
                    menu = false
                    browse()
                },
                fullscreen = {
                    menu = false
                    toggleFullScreen()
                },
                powerOff = {
                    menu = false
                    powerOff()
                },
                dismiss = { menu = false },
                canFullscreen = canFullscreen,
                isFullScreen = isFullScreen
            )
        }
    }
}
