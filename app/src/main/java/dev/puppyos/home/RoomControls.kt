package dev.puppyos.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal data class RoomAtmosphere(
    val ceilingLight: Boolean = true,
    val pendantLight: Boolean = true,
    val curtainOpen: Float = 1f
) {
    val anyLightOn: Boolean get() = ceilingLight || pendantLight
    val allLightsOn: Boolean get() = ceilingLight && pendantLight
    val curtainsMostlyOpen: Boolean get() = curtainOpen >= .5f

    fun toggleAllLights(): RoomAtmosphere =
        if (anyLightOn) copy(ceilingLight = false, pendantLight = false)
        else copy(ceilingLight = true, pendantLight = true)
}

/** Hit-testing for the 3-gang smart wall switch mounted on the -x cream wall in art/room.py. */
internal class WallSwitch(private val bounds: Bounds) {
    fun hit(camera: RoomCamera, x: Float, y: Float, width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0) return false
        val eye = camera.eye.rotated(-Fetch.FRONT)
        val focal = height / (2 * camera.tanHalfFov)
        val ray = camera.toWorld(Point((x - width * .5) / focal, 1.0, (height * .5 - y) / focal))
            .rotated(-Fetch.FRONT) - eye
        val planeX = bounds.high.x
        if (eye.x <= planeX || ray.x >= 0) return false
        val t = (planeX - eye.x) / ray.x
        if (t <= 0) return false
        val p = eye + ray * t
        val pad = .42
        return p.d in (bounds.low.d - pad)..(bounds.high.d + pad) &&
            p.h in (bounds.low.h - pad)..(bounds.high.h + pad)
    }
}

private val LightAmber = Color(0xffb8651b)
private val LampWarm = Color(0xffb85124)
private val CurtainTeal = Color(0xff1f7062)
private val SwitchCloseRed = Color(0xffd63b30)

@Composable
private fun AllLightsIcon(active: Boolean, tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val w = size.width
        val stroke = 2.dp.toPx()
        val c = Offset(w * .5f, w * .46f)
        val r = w * .22f
        if (active) {
            drawCircle(tint.copy(alpha = .24f), r * 1.45f, c)
        }
        drawCircle(tint, r, c, style = Stroke(stroke))
        for (i in 0..7) {
            val a = i * PI / 4
            val dir = Offset(cos(a).toFloat(), sin(a).toFloat())
            drawLine(tint, c + dir * (r + w * .08f), c + dir * (r + w * .18f), stroke * .85f, StrokeCap.Round)
        }
        drawLine(tint, Offset(w * .38f, w * .80f), Offset(w * .62f, w * .80f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(w * .42f, w * .91f), Offset(w * .58f, w * .91f), stroke, StrokeCap.Round)
    }
}

@Composable
private fun CeilingLightIcon(active: Boolean, tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val w = size.width
        val stroke = 2.dp.toPx()
        // Ceiling bar
        drawLine(tint, Offset(w * .14f, w * .20f), Offset(w * .86f, w * .20f), stroke, StrokeCap.Round)
        // Flush dome
        val dome = Path().apply {
            moveTo(w * .24f, w * .22f)
            cubicTo(w * .24f, w * .60f, w * .76f, w * .60f, w * .76f, w * .22f)
            close()
        }
        if (active) drawPath(dome, tint.copy(alpha = .28f))
        drawPath(dome, tint, style = Stroke(stroke))
        if (active) {
            drawLine(tint, Offset(w * .50f, w * .66f), Offset(w * .50f, w * .86f), stroke * .9f, StrokeCap.Round)
            drawLine(tint, Offset(w * .30f, w * .62f), Offset(w * .22f, w * .78f), stroke * .9f, StrokeCap.Round)
            drawLine(tint, Offset(w * .70f, w * .62f), Offset(w * .78f, w * .78f), stroke * .9f, StrokeCap.Round)
        }
    }
}

@Composable
private fun PendantLampIcon(active: Boolean, tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val w = size.width
        val stroke = 2.dp.toPx()
        drawLine(tint, Offset(w * .50f, w * .08f), Offset(w * .50f, w * .34f), stroke, StrokeCap.Round)
        val shade = Path().apply {
            moveTo(w * .38f, w * .34f)
            lineTo(w * .62f, w * .34f)
            lineTo(w * .82f, w * .68f)
            lineTo(w * .18f, w * .68f)
            close()
        }
        if (active) drawPath(shade, tint.copy(alpha = .26f))
        drawPath(shade, tint, style = Stroke(stroke))
        if (active) {
            drawCircle(tint, w * .09f, Offset(w * .50f, w * .74f))
            drawLine(tint, Offset(w * .34f, w * .82f), Offset(w * .28f, w * .92f), stroke * .85f, StrokeCap.Round)
            drawLine(tint, Offset(w * .66f, w * .82f), Offset(w * .72f, w * .92f), stroke * .85f, StrokeCap.Round)
        }
    }
}

@Composable
private fun CurtainIcon(openFraction: Float, tint: Color) {
    Canvas(Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 2.dp.toPx()
        // Rod
        drawLine(tint, Offset(w * .08f, h * .16f), Offset(w * .92f, h * .16f), stroke, StrokeCap.Round)
        // Left & right drape width reflects live curtain open/close fraction.
        val drape = w * (.18f + .24f * (1f - openFraction.coerceIn(0f, 1f)))
        drawRoundRect(
            tint.copy(alpha = .22f),
            Offset(w * .12f, h * .22f),
            Size(drape, h * .68f),
            CornerRadius(3.dp.toPx())
        )
        drawRoundRect(
            tint,
            Offset(w * .12f, h * .22f),
            Size(drape, h * .68f),
            CornerRadius(3.dp.toPx()),
            style = Stroke(stroke * .85f)
        )
        drawRoundRect(
            tint.copy(alpha = .22f),
            Offset(w * .88f - drape, h * .22f),
            Size(drape, h * .68f),
            CornerRadius(3.dp.toPx())
        )
        drawRoundRect(
            tint,
            Offset(w * .88f - drape, h * .22f),
            Size(drape, h * .68f),
            CornerRadius(3.dp.toPx()),
            style = Stroke(stroke * .85f)
        )
    }
}

@Composable
private fun SwitchCircleButton(
    label: String,
    active: Boolean,
    tint: Color,
    glass: Color,
    rim: BorderStroke,
    scale: Float,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit
) {
    val bg = if (active) Color(0xeefff3df) else glass
    val border = if (active) BorderStroke(1.5.dp, tint.copy(alpha = .50f)) else rim
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = bg,
        border = border,
        shadowElevation = 6.dp,
        modifier = modifier
            .size(94.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = ((scale - .72f) / .28f).coerceIn(0f, 1f)
            }
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Switch
                stateDescription = if (active) "On" else "Off"
            }
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            icon()
            Spacer(Modifier.height(5.dp))
            Text(
                label,
                color = if (active) tint else Ink.copy(alpha = .64f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                if (active) "On" else "Off",
                color = if (active) tint.copy(alpha = .78f) else Ink.copy(alpha = .42f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun RoomSwitchPanel(
    state: RoomAtmosphere,
    onChange: (RoomAtmosphere) -> Unit,
    dismiss: () -> Unit
) {
    BackHandler(onBack = dismiss)
    val outside = remember { MutableInteractionSource() }
    val glass = Color(0xe8fffaf2)
    val rim = BorderStroke(1.2.dp, Color.White.copy(alpha = .85f))
    val scales = remember { List(5) { Animatable(.72f) } }
    LaunchedEffect(Unit) {
        scales.forEachIndexed { index, anim ->
            launch {
                delay(index * 32L)
                anim.animateTo(1f, spring(dampingRatio = .70f, stiffness = Spring.StiffnessMediumLow))
            }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = .14f))
            .clickable(outside, indication = null, onClick = dismiss)
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .widthIn(max = 330.dp)
                .clickable(remember { MutableInteractionSource() }, indication = null) {}
        ) {
            // Top arc of 3 tactile light switches: Ceiling (left), All Lights (center elevated), Lamp (right).
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Top
            ) {
                SwitchCircleButton(
                    label = "Ceiling",
                    active = state.ceilingLight,
                    tint = LightAmber,
                    glass = glass,
                    rim = rim,
                    scale = scales[0].value,
                    description = "Ceiling light",
                    onClick = { onChange(state.copy(ceilingLight = !state.ceilingLight)) },
                    modifier = Modifier.padding(top = 20.dp)
                ) {
                    CeilingLightIcon(
                        active = state.ceilingLight,
                        tint = if (state.ceilingLight) LightAmber else Ink.copy(alpha = .48f)
                    )
                }

                SwitchCircleButton(
                    label = "All Lights",
                    active = state.anyLightOn,
                    tint = LightAmber,
                    glass = glass,
                    rim = rim,
                    scale = scales[1].value,
                    description = "All room lights",
                    onClick = { onChange(state.toggleAllLights()) }
                ) {
                    AllLightsIcon(
                        active = state.anyLightOn,
                        tint = if (state.anyLightOn) LightAmber else Ink.copy(alpha = .48f)
                    )
                }

                SwitchCircleButton(
                    label = "Lamp",
                    active = state.pendantLight,
                    tint = LampWarm,
                    glass = glass,
                    rim = rim,
                    scale = scales[2].value,
                    description = "Reading pendant lamp",
                    onClick = { onChange(state.copy(pendantLight = !state.pendantLight)) },
                    modifier = Modifier.padding(top = 20.dp)
                ) {
                    PendantLampIcon(
                        active = state.pendantLight,
                        tint = if (state.pendantLight) LampWarm else Ink.copy(alpha = .48f)
                    )
                }
            }

            // Curtain control card with quick Open/Close toggle and live slider.
            val curtainScale = scales[3].value
            val pct = (state.curtainOpen * 100f).roundToInt()
            val curtainStatus = when {
                pct >= 96 -> "Open"
                pct <= 4 -> "Closed"
                else -> "$pct% open"
            }
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = glass,
                border = rim,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = curtainScale
                        scaleY = curtainScale
                        alpha = ((curtainScale - .72f) / .28f).coerceIn(0f, 1f)
                    }
            ) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CurtainIcon(state.curtainOpen, CurtainTeal)
                            Column {
                                Text(
                                    "Curtains",
                                    color = Ink,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    curtainStatus,
                                    color = CurtainTeal,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        Surface(
                            onClick = {
                                val next = if (state.curtainsMostlyOpen) 0f else 1f
                                onChange(state.copy(curtainOpen = next))
                            },
                            shape = CircleShape,
                            color = Color(0xebe4f5f0),
                            border = BorderStroke(1.dp, CurtainTeal.copy(alpha = .40f))
                        ) {
                            Text(
                                if (state.curtainsMostlyOpen) "Close" else "Open",
                                color = CurtainTeal,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Slider(
                        value = state.curtainOpen,
                        onValueChange = { onChange(state.copy(curtainOpen = it.coerceIn(0f, 1f))) },
                        colors = SliderDefaults.colors(
                            thumbColor = CurtainTeal,
                            activeTrackColor = CurtainTeal,
                            inactiveTrackColor = CurtainTeal.copy(alpha = .20f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { contentDescription = "Curtain opening" }
                    )
                }
            }

            // Bottom close X circle matching TvMenu.
            val closeScale = scales[4].value
            Surface(
                onClick = dismiss,
                shape = CircleShape,
                color = Color(0xf0fdeceb),
                border = BorderStroke(1.6.dp, SwitchCloseRed.copy(alpha = .75f)),
                shadowElevation = 5.dp,
                modifier = Modifier
                    .size(48.dp)
                    .graphicsLayer {
                        scaleX = closeScale
                        scaleY = closeScale
                        alpha = ((closeScale - .72f) / .28f).coerceIn(0f, 1f)
                    }
                    .semantics { contentDescription = "Close room switches" }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(16.dp)) {
                        val stroke = 2.5.dp.toPx()
                        drawLine(SwitchCloseRed, Offset.Zero, Offset(size.width, size.height), stroke, StrokeCap.Round)
                        drawLine(SwitchCloseRed, Offset(size.width, 0f), Offset(0f, size.height), stroke, StrokeCap.Round)
                    }
                }
            }
        }
    }
}
