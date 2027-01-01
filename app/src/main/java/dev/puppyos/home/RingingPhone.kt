package dev.puppyos.home

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.painterResource
import kotlin.math.PI
import kotlin.math.sin

internal const val RING_CYCLE = 2.2
internal const val RING_BURST = 1.36
internal data class RingFrame(val phone: PhoneProjection, val seconds: Float)

private val amber = Color(0xFFFFAB38)
private val ivory = Color(0xFFFFF9DB)
private val caramel = Color(0xFFAA4813)

// Read the frame only during drawing. The handset drives the timing, so the
// effect pauses with the room and doesn't recompose the slider every frame.
@Composable
internal fun RingingPhone(scene: PuppyScene) {
    val paw = painterResource(R.drawable.ic_paw)
    val animate = remember { ValueAnimator.areAnimatorsEnabled() }
    Canvas(Modifier.fillMaxSize()) {
        val (phone, elapsed) = scene.ringFrame ?: return@Canvas
        if (phone.x !in 0f..size.width || phone.y !in 0f..size.height) return@Canvas
        val w = phone.width
        val handset = Offset(phone.x, phone.y - phone.height * .34f)
        val t = if (animate) elapsed else .34f
        // Two pulses per shake burst. Let the paw hover during the quiet beat.
        val beat = (RING_BURST / 2).toFloat()
        val pulse = sin(PI * (t / beat).coerceAtMost(2f)).let { (it * it).toFloat() }
        val pawCenter = handset - Offset(0f, w * (.45f + .07f * pulse))
        val glow = w * (.34f + .06f * pulse)
        drawCircle(Brush.radialGradient(listOf(amber, amber.copy(alpha = 0f)), pawCenter, glow),
            glow, pawCenter, alpha = .55f + .32f * pulse)

        for (side in listOf(-1f, 1f)) {
            val ear = handset + Offset(side * w * .36f, 0f)
            for (i in 0..2) {
                val phase = ((t - i * .095f) / beat).coerceIn(0f, 2f)
                val strength = sin(PI * phase).let { (it * it).toFloat() }
                val r = w * (.23f + .108f * i + .035f * strength)
                val box = Size(2 * r, 2 * r)
                val corner = ear - Offset(r, r)
                val start = if (side > 0) -61f else 174f
                val opacity = .24f + .76f * strength
                fun arc(color: Color, thickness: Float, alpha: Float) {
                    drawArc(color, start, 67f, false, corner, box, alpha * opacity,
                        Stroke(w * thickness, cap = StrokeCap.Round))
                }
                arc(caramel, .076f, .42f)
                arc(amber, .056f, 1f)
                arc(ivory, .033f, 1f)
            }
        }
        fun printPaw(scale: Float, color: Color) {
            val d = w * scale * (1f + .1f * pulse)
            translate(pawCenter.x - d / 2, pawCenter.y - d / 2) {
                with(paw) { draw(Size(d, d), colorFilter = ColorFilter.tint(color)) }
            }
        }
        printPaw(.32f, caramel)
        printPaw(.29f, ivory)
    }
}
