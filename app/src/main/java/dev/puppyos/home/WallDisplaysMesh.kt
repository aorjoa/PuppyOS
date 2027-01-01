package dev.puppyos.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndexBuffer
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Scene
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.VertexBuffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders the 3 self-illuminated smart wall displays mounted above the living room TV:
 *  - Left (+x):   Air Quality Monitor (AQI ring gauge, status, PM2.5)
 *  - Center:      Digital 7-segment LED Clock & Date
 *  - Right (-x):  Current Weather & 3-Day Forecast
 *
 * Uses a single 1472x384 RGBA texture atlas uploaded to Filament ONLY when the clock second ticks
 * or live AQI/weather data updates (zero per-frame overhead between ticks).
 */
internal class WallDisplaysMesh(
    private val engine: Engine,
    private val scene: Scene,
    baseUnlitMaterial: MaterialInstance
) {
    companion object {
        private const val AQI_W = 384
        private const val CLOCK_W = 704
        private const val WEATHER_W = 384
        private const val ATLAS_W = AQI_W + CLOCK_W + WEATHER_W // 1472
        private const val ATLAS_H = 384
    }

    private val entity: Int = EntityManager.get().create()
    private val vertexBuffer: VertexBuffer
    private val indexBuffer: IndexBuffer
    private val material: MaterialInstance
    private val texture: Texture
    private val bitmap: Bitmap = Bitmap.createBitmap(ATLAS_W, ATLAS_H, Bitmap.Config.ARGB_8888)
    private val canvas: Canvas = Canvas(bitmap)
    private val pixelBuf: ByteBuffer = ByteBuffer.allocateDirect(ATLAS_W * ATLAS_H * 4).order(ByteOrder.nativeOrder())

    private var data: WallGadgetData = WallGadgetData()
    private var lastRenderedSecond: Long = -1L
    private var dataDirty = true
    private var destroyed = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    init {
        val cx = 3.91
        val d = -7.842
        val zc = 6.18
        val hh = 0.525 // display height 1.05 inside 1.18 bezel

        data class QuadSpec(val centerX: Double, val halfW: Double, val u0: Float, val u1: Float)
        val specs = listOf(
            QuadSpec(cx + 1.74, 0.525, 0f, AQI_W.toFloat() / ATLAS_W),
            QuadSpec(cx, 0.985, AQI_W.toFloat() / ATLAS_W, (AQI_W + CLOCK_W).toFloat() / ATLAS_W),
            QuadSpec(cx - 1.74, 0.525, (AQI_W + CLOCK_W).toFloat() / ATLAS_W, 1f)
        )

        // Interleaved: POSITION (3f), UV0 (2f), COLOR (4f), TANGENTS (4f) -> 13 floats = 52 bytes/vertex.
        val stride = 13 * 4
        val vbuf = ByteBuffer.allocateDirect(specs.size * 4 * stride).order(ByteOrder.nativeOrder())
        val ibuf = ByteBuffer.allocateDirect(specs.size * 6 * 2).order(ByteOrder.nativeOrder())
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        specs.forEachIndexed { qIdx, q ->
            // Viewer faces -d, so viewer's left is +x and right is -x.
            val corners = listOf(
                Point(q.centerX + q.halfW, d, zc + hh) to (q.u0 to 0f), // TL
                Point(q.centerX - q.halfW, d, zc + hh) to (q.u1 to 0f), // TR
                Point(q.centerX - q.halfW, d, zc - hh) to (q.u1 to 1f), // BR
                Point(q.centerX + q.halfW, d, zc - hh) to (q.u0 to 1f)  // BL
            )
            for ((roomPt, uv) in corners) {
                val w = roomPt.rotated(Fetch.FRONT)
                val fx = w.x.toFloat()
                val fy = w.h.toFloat()
                val fz = (-w.d).toFloat()
                minX = minOf(minX, fx); maxX = maxOf(maxX, fx)
                minY = minOf(minY, fy); maxY = maxOf(maxY, fy)
                minZ = minOf(minZ, fz); maxZ = maxOf(maxZ, fz)
                vbuf.putFloat(fx).putFloat(fy).putFloat(fz)
                vbuf.putFloat(uv.first).putFloat(uv.second)
                vbuf.putFloat(1f).putFloat(1f).putFloat(1f).putFloat(1f)
                vbuf.putFloat(0f).putFloat(0f).putFloat(0f).putFloat(1f)
            }
            val base = (qIdx * 4).toShort()
            for (offset in shortArrayOf(0, 3, 2, 0, 2, 1)) {
                ibuf.putShort((base + offset).toShort())
            }
        }
        vbuf.flip()
        ibuf.flip()

        vertexBuffer = VertexBuffer.Builder()
            .vertexCount(specs.size * 4)
            .bufferCount(1)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, stride)
            .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, 12, stride)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 0, VertexBuffer.AttributeType.FLOAT4, 20, stride)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 36, stride)
            .build(engine)
        vertexBuffer.setBufferAt(engine, 0, vbuf)

        indexBuffer = IndexBuffer.Builder()
            .indexCount(specs.size * 6)
            .bufferType(IndexBuffer.Builder.IndexType.USHORT)
            .build(engine)
        indexBuffer.setBuffer(engine, ibuf)

        texture = Texture.Builder()
            .width(ATLAS_W)
            .height(ATLAS_H)
            .levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.SRGB8_A8)
            .build(engine)

        material = MaterialInstance.duplicate(baseUnlitMaterial, "WallDisplays")
        val mat = material.material
        val sampler = TextureSampler(
            TextureSampler.MinFilter.LINEAR,
            TextureSampler.MagFilter.LINEAR,
            TextureSampler.WrapMode.CLAMP_TO_EDGE
        )
        if (mat.hasParameter("baseColorFactor")) {
            material.setParameter("baseColorFactor", 1f, 1f, 1f, 1f)
        }
        if (mat.hasParameter("baseColorIndex")) {
            material.setParameter("baseColorIndex", 0)
        }
        if (mat.hasParameter("baseColorMap")) {
            material.setParameter("baseColorMap", texture, sampler)
        }

        val box = Box(
            (minX + maxX) * .5f, (minY + maxY) * .5f, (minZ + maxZ) * .5f,
            (maxX - minX) * .5f + .05f, (maxY - minY) * .5f + .05f, (maxZ - minZ) * .5f + .05f
        )
        RenderableManager.Builder(1)
            .boundingBox(box)
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vertexBuffer, indexBuffer, 0, specs.size * 6)
            .material(0, material)
            .culling(true)
            .castShadows(false)
            .receiveShadows(false)
            .build(engine, entity)
        scene.addEntity(entity)
        redrawAndUpload(System.currentTimeMillis() / 1000L)
    }

    fun updateData(next: WallGadgetData) {
        if (next != data) {
            data = next
            dataDirty = true
        }
    }

    /** Gently dims the OLED brightness in a pitch-dark room while keeping it crisp and legible. */
    fun setAmbientBrightness(roomLightLevel: Float) {
        if (destroyed) return
        val b = .84f + .16f * roomLightLevel.coerceIn(0f, 1f)
        if (material.material.hasParameter("baseColorFactor")) {
            material.setParameter("baseColorFactor", b, b, b, 1f)
        }
    }

    /** Called on the Choreographer render thread. Re-renders only once per second or on data update. */
    fun updateIfNeeded() {
        if (destroyed) return
        val sec = System.currentTimeMillis() / 1000L
        if (!dataDirty && sec == lastRenderedSecond) return
        dataDirty = false
        redrawAndUpload(sec)
    }

    private fun redrawAndUpload(epochSec: Long) {
        lastRenderedSecond = epochSec
        drawAqiTile(0f, 0f, AQI_W.toFloat(), ATLAS_H.toFloat())
        drawClockTile(AQI_W.toFloat(), 0f, CLOCK_W.toFloat(), ATLAS_H.toFloat(), epochSec)
        drawWeatherTile((AQI_W + CLOCK_W).toFloat(), 0f, WEATHER_W.toFloat(), ATLAS_H.toFloat())

        pixelBuf.clear()
        bitmap.copyPixelsToBuffer(pixelBuf)
        pixelBuf.flip()
        texture.setImage(
            engine,
            0,
            Texture.PixelBufferDescriptor(pixelBuf, Texture.Format.RGBA, Texture.Type.UBYTE)
        )
    }

    private fun drawGlassBackdrop(x: Float, y: Float, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            x, y, x + w * .3f, y + h,
            intArrayOf(0xFF171C23.toInt(), 0xFF0E1217.toInt(), 0xFF0B0E12.toInt()),
            floatArrayOf(0f, .52f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(x, y, x + w, y + h, paint)
        paint.shader = null
        // Subtle top glass edge highlight
        paint.color = 0x16FFFFFF
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        canvas.drawRoundRect(RectF(x + 8f, y + 8f, x + w - 8f, y + h - 8f), 26f, 26f, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawAqiTile(x: Float, y: Float, w: Float, h: Float) {
        drawGlassBackdrop(x, y, w, h)
        val (status, colorInt) = WallGadgetDefaults.aqiCategory(data.aqi)
        val cx = x + w * .5f
        val cy = y + h * .46f
        val r = 114f
        val oval = RectF(cx - r, cy - r, cx + r, cy + r)

        // Track ring (open bottom arc: 135 deg -> 270 deg sweep)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 20f
        paint.color = 0xFF232A34.toInt()
        canvas.drawArc(oval, 135f, 270f, false, paint)

        // Progress arc with subtle outer glow
        val frac = (data.aqi / 150f).coerceIn(.12f, 1f)
        val sweep = 270f * frac
        paint.color = (colorInt and 0x00FFFFFF) or 0x40000000
        paint.strokeWidth = 32f
        canvas.drawArc(oval, 135f, sweep, false, paint)
        paint.color = colorInt
        paint.strokeWidth = 20f
        canvas.drawArc(oval, 135f, sweep, false, paint)
        paint.style = Paint.Style.FILL

        // Center text: AQI / Value / Status
        boldPaint.textAlign = Paint.Align.CENTER
        boldPaint.color = 0xFFB8C6D4.toInt()
        boldPaint.textSize = 27f
        canvas.drawText("AQI", cx, cy - 46f, boldPaint)

        boldPaint.color = colorInt
        boldPaint.textSize = if (data.aqi >= 100) 76f else 92f
        canvas.drawText("${data.aqi}", cx, cy + 28f, boldPaint)

        boldPaint.color = colorInt
        boldPaint.textSize = if (status.length >= 9) 22f else 26f
        canvas.drawText(status, cx, cy + 64f, boldPaint)

        // Bottom PM2.5 readout
        val pmVal = data.pm25.roundToInt()
        boldPaint.textAlign = Paint.Align.CENTER
        boldPaint.color = 0xFFE6EEF6.toInt()
        boldPaint.textSize = 27f
        canvas.drawText("PM2.5  $pmVal \u00B5g/m\u00B3", cx, y + h - 30f, boldPaint)
    }

    private fun drawClockTile(x: Float, y: Float, w: Float, h: Float, epochSec: Long) {
        drawGlassBackdrop(x, y, w, h)
        val cal = Calendar.getInstance().apply { timeInMillis = epochSec * 1000L }
        val hour24 = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val isPm = hour24 >= 12
        val hourDisplay = if (data.use24Hour) hour24 else {
            val h12 = hour24 % 12
            if (h12 == 0) 12 else h12
        }

        val h1 = hourDisplay / 10
        val h2 = hourDisplay % 10
        val m1 = minute / 10
        val m2 = minute % 10
        val showLeadingZero = data.use24Hour || h1 > 0

        val digitW = 104f
        val digitH = 192f
        val digitGap = 24f
        val colonW = 42f
        val amPmSpace = if (data.use24Hour) 0f else 56f
        val totalW = digitW * 4 + digitGap * 2 + colonW + amPmSpace
        val startX = x + (w - totalW) * .5f
        val topY = y + 60f

        drawSevenSegment(startX, topY, digitW, digitH, if (showLeadingZero) h1 else -1)
        drawSevenSegment(startX + digitW + digitGap, topY, digitW, digitH, h2)

        // Blinking LED colon dots
        val colonX = startX + digitW * 2 + digitGap + colonW * .5f
        val blinkOn = (epochSec % 2L) == 0L
        val dotColor = if (blinkOn) 0xFFEAF6FF.toInt() else 0xFF3E4B59.toInt()
        val glowColor = if (blinkOn) 0x448CE6FF else 0x00000000
        for (dy in listOf(digitH * .32f, digitH * .68f)) {
            if (blinkOn) {
                paint.color = glowColor
                canvas.drawCircle(colonX, topY + dy, 16f, paint)
            }
            paint.color = dotColor
            canvas.drawCircle(colonX, topY + dy, 9.5f, paint)
        }

        val minStartX = startX + digitW * 2 + digitGap + colonW
        drawSevenSegment(minStartX, topY, digitW, digitH, m1)
        drawSevenSegment(minStartX + digitW + digitGap, topY, digitW, digitH, m2)

        if (!data.use24Hour) {
            boldPaint.textAlign = Paint.Align.LEFT
            boldPaint.color = 0xFFDCE9F5.toInt()
            boldPaint.textSize = 32f
            canvas.drawText(
                if (isPm) "PM" else "AM",
                minStartX + digitW * 2 + digitGap + 14f,
                topY + digitH - 6f,
                boldPaint
            )
        }

        // Bottom Date string (e.g. THU, DEC 31)
        val dateStr = SimpleDateFormat("EEE, MMM d", Locale.US).format(cal.time).uppercase(Locale.US)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.color = 0xFFD8E3EE.toInt()
        textPaint.textSize = 36f
        canvas.drawText(dateStr, x + w * .5f, y + h - 42f, textPaint)
    }

    /** Draws a crisp hexagonal 7-segment LED digit with subtle dark ghost segments for unlit bars. */
    private fun drawSevenSegment(x: Float, y: Float, w: Float, h: Float, digit: Int) {
        // Segment bitmask: a(top)=0, b(tr)=1, c(br)=2, d(bot)=3, e(bl)=4, f(tl)=5, g(mid)=6
        val masks = intArrayOf(
            0b0111111, // 0
            0b0000110, // 1
            0b1011011, // 2
            0b1001111, // 3
            0b1100110, // 4
            0b1101101, // 5
            0b1111101, // 6
            0b0000111, // 7
            0b1111111, // 8
            0b1101111  // 9
        )
        val mask = if (digit in 0..9) masks[digit] else 0
        val t = 18f // bar thickness
        val g = 4.5f // miter gap
        val midY = y + h * .5f

        fun hBar(x0: Float, x1: Float, cy: Float): Path = Path().apply {
            val ht = t * .5f
            moveTo(x0, cy)
            lineTo(x0 + ht, cy - ht)
            lineTo(x1 - ht, cy - ht)
            lineTo(x1, cy)
            lineTo(x1 - ht, cy + ht)
            lineTo(x0 + ht, cy + ht)
            close()
        }

        fun vBar(cx: Float, y0: Float, y1: Float): Path = Path().apply {
            val ht = t * .5f
            moveTo(cx, y0)
            lineTo(cx + ht, y0 + ht)
            lineTo(cx + ht, y1 - ht)
            lineTo(cx, y1)
            lineTo(cx - ht, y1 - ht)
            lineTo(cx - ht, y0 + ht)
            close()
        }

        val ht = t * .5f
        val paths = arrayOf(
            hBar(x + ht + g, x + w - ht - g, y + ht),               // a: top
            vBar(x + w - ht, y + ht + g, midY - g),                 // b: top-right
            vBar(x + w - ht, midY + g, y + h - ht - g),             // c: bottom-right
            hBar(x + ht + g, x + w - ht - g, y + h - ht),           // d: bottom
            vBar(x + ht, midY + g, y + h - ht - g),                 // e: bottom-left
            vBar(x + ht, y + ht + g, midY - g),                     // f: top-left
            hBar(x + ht + g, x + w - ht - g, midY)                  // g: middle
        )

        paint.style = Paint.Style.FILL
        for (i in 0..6) {
            val lit = ((mask shr i) and 1) == 1
            if (lit) {
                // Soft cyan-white LED bloom halo
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 9f
                paint.color = 0x3A8AE4FF
                canvas.drawPath(paths[i], paint)
                paint.style = Paint.Style.FILL
                paint.color = 0xFFF0F9FF.toInt()
                canvas.drawPath(paths[i], paint)
            } else {
                paint.color = 0xFF1D232B.toInt()
                canvas.drawPath(paths[i], paint)
            }
        }
    }

    private fun drawWeatherTile(x: Float, y: Float, w: Float, h: Float) {
        drawGlassBackdrop(x, y, w, h)
        val iconKind = WallGadgetDefaults.weatherIconKind(data.weatherCode)

        // Top-left vivid weather icon (moon at night for clear/partly cloudy)
        drawWeatherIcon(x + 92f, y + 104f, 44f, iconKind, night = !data.isDay)

        // Top-right current temperature & condition
        boldPaint.textAlign = Paint.Align.LEFT
        boldPaint.color = 0xFFFFFFFF.toInt()
        boldPaint.textSize = 68f
        canvas.drawText("${data.tempC}\u00B0C", x + 170f, y + 104f, boldPaint)

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = 0xFFB8C5D2.toInt()
        textPaint.textSize = 23f
        canvas.drawText(WallGadgetDefaults.weatherCondition(data.weatherCode), x + 172f, y + 138f, textPaint)

        // Subtle divider
        paint.color = 0x26FFFFFF
        paint.strokeWidth = 2f
        canvas.drawLine(x + 28f, y + 188f, x + w - 28f, y + 188f, paint)

        // Bottom 3-day forecast columns
        val days = data.forecast.take(3)
        val colW = (w - 36f) / 3f
        days.forEachIndexed { idx, day ->
            val colCx = x + 18f + colW * (idx + .5f)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = 0xFF9EACB9.toInt()
            textPaint.textSize = 23f
            canvas.drawText(day.dayLabel, colCx, y + 228f, textPaint)

            drawWeatherIcon(colCx, y + 274f, 20f, WallGadgetDefaults.weatherIconKind(day.weatherCode), night = false)

            boldPaint.textAlign = Paint.Align.CENTER
            boldPaint.color = 0xFFEDF3F8.toInt()
            boldPaint.textSize = 28f
            canvas.drawText("${day.maxTempC}\u00B0C", colCx, y + 340f, boldPaint)
        }
    }

    private fun drawWeatherIcon(cx: Float, cy: Float, r: Float, kind: WeatherIconKind, night: Boolean = false) {
        fun drawMoon(mx: Float, my: Float, mr: Float) {
            paint.style = Paint.Style.FILL
            paint.color = 0x33A8D5FF
            canvas.drawCircle(mx, my, mr * 1.15f, paint)
            val save = canvas.save()
            val moonPath = Path().apply {
                addCircle(mx, my, mr * .74f, Path.Direction.CW)
                val cut = Path().apply { addCircle(mx + mr * .36f, my - mr * .26f, mr * .64f, Path.Direction.CW) }
                op(cut, Path.Op.DIFFERENCE)
            }
            paint.color = 0xFFFFE58F.toInt()
            canvas.drawPath(moonPath, paint)
            canvas.restoreToCount(save)
            paint.color = 0xFFDCEEFF.toInt()
            canvas.drawCircle(mx + mr * .58f, my - mr * .50f, (mr * .10f).coerceAtLeast(2.2f), paint)
            canvas.drawCircle(mx + mr * .82f, my - mr * .10f, (mr * .08f).coerceAtLeast(1.8f), paint)
        }

        fun drawSun(sx: Float, sy: Float, sr: Float) {
            paint.style = Paint.Style.FILL
            paint.color = 0x44FFC83D
            canvas.drawCircle(sx, sy, sr * 1.32f, paint)
            paint.color = 0xFFFFC933.toInt()
            canvas.drawCircle(sx, sy, sr * .68f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeWidth = (sr * .16f).coerceAtLeast(2.4f)
            paint.color = 0xFFFFD85A.toInt()
            for (i in 0..7) {
                val a = i * PI / 4.0
                val ca = cos(a).toFloat()
                val sa = sin(a).toFloat()
                canvas.drawLine(sx + ca * sr * .92f, sy + sa * sr * .92f, sx + ca * sr * 1.24f, sy + sa * sr * 1.24f, paint)
            }
            paint.style = Paint.Style.FILL
        }

        fun drawCloud(ccx: Float, ccy: Float, cr: Float, tint: Int = 0xFFEAF0F6.toInt()) {
            paint.style = Paint.Style.FILL
            paint.color = tint
            canvas.drawCircle(ccx - cr * .42f, ccy + cr * .14f, cr * .44f, paint)
            canvas.drawCircle(ccx + cr * .02f, ccy - cr * .08f, cr * .54f, paint)
            canvas.drawCircle(ccx + cr * .50f, ccy + cr * .16f, cr * .40f, paint)
            canvas.drawRoundRect(
                RectF(ccx - cr * .82f, ccy + cr * .05f, ccx + cr * .88f, ccy + cr * .56f),
                cr * .28f, cr * .28f, paint
            )
        }

        when (kind) {
            WeatherIconKind.Sun -> if (night) drawMoon(cx, cy, r * .92f) else drawSun(cx, cy, r * .88f)
            WeatherIconKind.PartlyCloudy -> {
                if (night) drawMoon(cx + r * .36f, cy - r * .28f, r * .66f)
                else drawSun(cx + r * .36f, cy - r * .28f, r * .62f)
                drawCloud(cx - r * .10f, cy + r * .12f, r * .76f)
            }
            WeatherIconKind.Cloudy -> {
                drawCloud(cx + r * .18f, cy - r * .14f, r * .64f, 0xFFB8C4D0.toInt())
                drawCloud(cx - r * .10f, cy + r * .12f, r * .78f)
            }
            WeatherIconKind.Rain -> {
                drawCloud(cx, cy - r * .12f, r * .78f, 0xFFD2DDE8.toInt())
                paint.style = Paint.Style.STROKE
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeWidth = (r * .14f).coerceAtLeast(2.5f)
                paint.color = 0xFF56C2FF.toInt()
                for (dx in listOf(-.38f, 0f, .38f)) {
                    canvas.drawLine(
                        cx + dx * r, cy + r * .46f,
                        cx + dx * r - r * .12f, cy + r * .84f, paint
                    )
                }
                paint.style = Paint.Style.FILL
            }
            WeatherIconKind.Storm -> {
                drawCloud(cx, cy - r * .16f, r * .78f, 0xFFAAB8C7.toInt())
                paint.style = Paint.Style.FILL
                paint.color = 0xFFFFD43B.toInt()
                val bolt = Path().apply {
                    moveTo(cx + r * .08f, cy + r * .28f)
                    lineTo(cx - r * .20f, cy + r * .66f)
                    lineTo(cx + r * .02f, cy + r * .66f)
                    lineTo(cx - r * .12f, cy + r * 1.02f)
                    lineTo(cx + r * .26f, cy + r * .54f)
                    lineTo(cx + r * .04f, cy + r * .54f)
                    close()
                }
                canvas.drawPath(bolt, paint)
            }
            WeatherIconKind.Snow -> {
                drawCloud(cx, cy - r * .12f, r * .78f, 0xFFDCE6F0.toInt())
                paint.style = Paint.Style.FILL
                paint.color = 0xFFDDF4FF.toInt()
                for ((dx, dy) in listOf(-.38f to .62f, 0f to .74f, .38f to .60f)) {
                    canvas.drawCircle(cx + dx * r, cy + dy * r, (r * .11f).coerceAtLeast(2.2f), paint)
                }
            }
        }
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        scene.removeEntity(entity)
        engine.destroyEntity(entity)
        engine.destroyVertexBuffer(vertexBuffer)
        engine.destroyIndexBuffer(indexBuffer)
        engine.destroyMaterialInstance(material)
        engine.destroyTexture(texture)
        EntityManager.get().destroy(entity)
        bitmap.recycle()
    }
}
