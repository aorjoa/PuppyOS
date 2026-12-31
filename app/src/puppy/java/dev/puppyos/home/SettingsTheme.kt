package dev.puppyos.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val Coal = Color(0xff191b20)
internal val Graphite = Color(0xff454955)
internal val Chestnut = Color(0xff8a451e)
internal val Blue = Color(0xff206ddc)
internal val Periwinkle = Color(0xffe2edff)
internal val Apricot = Color(0xffffe4d2)
internal val Lavender = Color(0xffeae6ff)
internal val Shell = Color(0xfffaf2ed)
internal val Rule = Color(0xffeae5e2)

internal enum class Symbol(val data: String, val solid: Boolean = false) {
    Wifi("M1 8.2Q12 -1.3 23 8.2L20.5 10.9Q12 3.8 3.5 10.9Z M5.3 12.8Q12 7.2 18.7 12.8L16.3 15.4Q12 11.9 7.7 15.4Z M9.4 17.2Q12 15 14.6 17.2L12 20.1Z", true),
    Devices("M12 18H4Q2 18 2 16V6Q2 4 4 4H20Q22 4 22 6V9M15 10H21V20H15ZM17.8 17.5h.4"),
    Apps("M3 5a2 2 0 1 0 4 0a2 2 0 1 0-4 0M10 5a2 2 0 1 0 4 0a2 2 0 1 0-4 0M17 5a2 2 0 1 0 4 0a2 2 0 1 0-4 0M3 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0M10 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0M17 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0M3 19a2 2 0 1 0 4 0a2 2 0 1 0-4 0M10 19a2 2 0 1 0 4 0a2 2 0 1 0-4 0M17 19a2 2 0 1 0 4 0a2 2 0 1 0-4 0",true),
    Battery("M9 1H15V4H17Q19 4 19 6V20Q19 22 17 22H7Q5 22 5 20V6Q5 4 7 4H9Z",true),
    Mobile("M2 20V16L6 12V20ZM9 20V12L13 8V20ZM16 20V7L21 2V20Z",true),
    Hotspot("M5.7 18.4a9 9 0 1 1 12.6 0M8.6 15.5a5 5 0 1 1 6.8 0M11 12a1 1 0 1 1 2 0a1 1 0 1 1-2 0"),
    Airplane("M2 8L6 11H10L6 2H9L15 11H20Q24 12.6 20 14H15L9 22H6L10 14H6L2 17H1L2 12.5L1 8Z",true),
    Sim("M4 8L10 2H19Q20 2 20 4V20Q20 21 19 21H5Q4 21 4 20ZM9 11V12M15 11V12M9 16V17M15 16V17"),
    Search("M16 16L21 21M3 10a7 7 0 1 0 14 0a7 7 0 1 0-14 0"),
    Back("M21 12H3M11 4L3 12L11 20"),
    Shield("M12 2L21 6V11Q20 19 12 22Q4 19 3 11V6ZM8 12L11 15L16 9"),
    Storage("M5 4H19L22 14V19H2V14ZM2 14H22M6 16.6H7"),
    Info("M2 12a10 10 0 1 0 20 0a10 10 0 1 0-20 0M12 11V17M12 7V7.4"),
    Moon("M20 15A9 9 0 0 1 9 3A9.5 9.5 0 1 0 20 15Z"),
    Paw(""),
    Code("M7 6L1.8 12L7 18M17 6L22.2 12L17 18M14 3L10 21"),
    Phone(""),
    Controls("M3 7H6M12 7H21M3 17H12M18 17H21M6 7a3 3 0 1 0 6 0a3 3 0 1 0-6 0M12 17a3 3 0 1 0 6 0a3 3 0 1 0-6 0"),
    Sun("M7 12a5 5 0 1 0 10 0a5 5 0 1 0-10 0M12 2V4M12 20V22M2 12H4M20 12H22M5 5L6.5 6.5M17.5 17.5L19 19M5 19L6.5 17.5M17.5 6.5L19 5"),
    Bluetooth("M6 6L17 17L11 22V2L17 7L6 18"),
    Volume("M3 9H7L12 5V19L7 15H3ZM16 9Q19 12 16 15M19 6Q25 12 19 18"),
    Bell("M4 17H20L18 14V10a6 6 0 0 0-12 0V14ZM10 20Q12 22 14 20M12 2V4"),
    Lock("M5 10H19V21H5ZM8 10V7a4 4 0 0 1 8 0V10M12 14V17"),
    Home("M3 10L12 3L21 10V21H15V14H9V21H3Z"),
    Chevron("M10 7L15 12L10 17")
}

@Composable
internal fun IconLine(symbol: Symbol, color: Color, size: Dp = 23.dp) {
    if (symbol == Symbol.Phone) {
        Icon(painterResource(R.drawable.handset), null, Modifier.size(size), tint = color)
        return
    }
    if (symbol == Symbol.Paw) {
        Paw(color, Modifier.size(size))
        return
    }
    val shape = remember(symbol) { PathParser().parsePathString(symbol.data).toPath() }
    Canvas(Modifier.size(size)) {
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            drawPath(shape, color, style = if (symbol.solid) Fill else
                Stroke(if (symbol == Symbol.Search) 2.4f else 1.95f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun Paw(color: Color, modifier: Modifier) {
    Icon(painterResource(R.drawable.ic_paw), null, modifier, tint = color)
}

@Composable
internal fun Badge(symbol: Symbol, ink: Color, tint: Color) {
    Box(Modifier.size(40.dp, 37.dp).background(
        Brush.linearGradient(listOf(tint, tint.copy(alpha = .8f))), RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center) {
        IconLine(symbol, ink, 21.dp)
    }
}

// Align the sheet and the background wave just above the tips of the paws.
internal const val PuppySheetEdge = .95f
internal const val PuppyAspect = 1962f / 801f

@Composable
internal fun PuppyHeader(modifier: Modifier, height: Dp, wide: Boolean) {
    val width = height * PuppyAspect
    Box(modifier.height(height)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height * PuppySheetEdge
            val wave = Path().apply {
                moveTo(0f,h)
                cubicTo(.16f*w, .12f*h, .22f*w, .26f*h, .50f*w, .65f*h)
                cubicTo(.73f*w, .96f*h, .80f*w, .51f*h, w, .31f*h)
                lineTo(w, h)
                close()
            }
            drawPath(wave, Brush.horizontalGradient(listOf(
                Color(0x00efceb5), Color(0xffefd3bd), Color(0xfff6deca), Color(0xffefd1b9))))
        }
        val center = if (wide) Alignment.BottomCenter else Alignment.BottomEnd
        Box(Modifier.align(center).padding(end = if (wide) 0.dp else 11.dp).width(width).fillMaxHeight()) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val pen = (h * .043f).coerceAtMost(5.dp.toPx())
                for (i in 0..2) {
                    val x = .82f + .049f*i
                    val y = .12f + .12f*i
                    drawLine(Chestnut, Offset(w*x, h*y),
                        Offset(w*(x + .026f + .019f*i), h*(y - .13f + .066f*i)), pen, StrokeCap.Round)
                }
            }
            Image(painterResource(R.drawable.settings_puppy), null, Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun SettingsBackdrop(menuOnly: Boolean, content: @Composable BoxWithConstraintsScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
        Color(0xfffaece2), Color(0xfffcf8f7), Color(0xfffcf9f8), Shell)))) {
        if (maxWidth >= 620.dp) {
            Paw(Color(0x55bd7c49), Modifier.padding(start = maxWidth * .31f).offset(y = (-3).dp)
                .size(61.dp).rotate(-20f))
            Paw(Color(0x55bd7c49), Modifier.align(Alignment.TopEnd).offset(x = (-51).dp, y = 23.dp)
                .size(38.dp).rotate(22f))
        } else {
            Paw(Color(0x40bd7c49), Modifier.padding(start = maxWidth * (if (menuOnly) .41f else .08f))
                .offset(y = if (menuOnly) 5.dp else 25.dp)
                .size(if (menuOnly && maxWidth < 380.dp) 26.dp else 36.dp).rotate(20f))
        }
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), content = content)
    }
}
