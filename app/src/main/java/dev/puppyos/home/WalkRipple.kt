package dev.puppyos.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.opengl.Matrix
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
import kotlin.math.pow
import kotlin.math.sin

internal const val WALK_RIPPLE_DURATION = .95f

/**
 * Renders an expanding concentric floor-plane ripple and soft target beacon as a true 3D
 * depth-tested Filament quad on the floor/rug, so the puppy, ball, and furniture naturally
 * stand in front of and occlude the effect.
 */
internal class WalkRippleMesh(
    private val engine: Engine,
    private val scene: Scene,
    rippleBaseMaterial: MaterialInstance
) {
    companion object {
        private const val TEX_SIZE = 256
        private const val HALF_SIZE = .92f
    }

    private val entity: Int = EntityManager.get().create()
    private val vertexBuffer: VertexBuffer
    private val indexBuffer: IndexBuffer
    private val material: MaterialInstance
    private val texture: Texture
    private val bitmap: Bitmap = Bitmap.createBitmap(TEX_SIZE, TEX_SIZE, Bitmap.Config.ARGB_8888)
    private val canvas: Canvas = Canvas(bitmap)
    private val pixels = IntArray(TEX_SIZE * TEX_SIZE)
    private val upload: ByteBuffer = ByteBuffer.allocateDirect(TEX_SIZE * TEX_SIZE * 4).order(ByteOrder.nativeOrder())
    private val transform = FloatArray(16)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var rippleWorld: Point? = null
    private var rippleAge = WALK_RIPPLE_DURATION
    private var beaconWorld: Point? = null
    private var beaconAlpha = 0f
    private var beaconPhase = 0f
    private var visible = false
    private var destroyed = false

    init {
        val s = HALF_SIZE
        // Horizontal quad on Y=0 facing UP (+Y) with CCW triangles.
        val corners = listOf(
            Triple(-s, 0f, -s) to (0f to 0f),
            Triple(s, 0f, -s) to (1f to 0f),
            Triple(s, 0f, s) to (1f to 1f),
            Triple(-s, 0f, s) to (0f to 1f)
        )
        // Interleaved: POSITION (3f), UV0 (2f), COLOR (4f), TANGENTS (4f) -> 13 floats = 52 bytes/vertex.
        val stride = 13 * 4
        val vbuf = ByteBuffer.allocateDirect(4 * stride).order(ByteOrder.nativeOrder())
        for ((pos, uv) in corners) {
            vbuf.putFloat(pos.first).putFloat(pos.second).putFloat(pos.third)
            vbuf.putFloat(uv.first).putFloat(uv.second)
            vbuf.putFloat(1f).putFloat(1f).putFloat(1f).putFloat(1f)
            vbuf.putFloat(0f).putFloat(0f).putFloat(0f).putFloat(1f)
        }
        vbuf.flip()

        vertexBuffer = VertexBuffer.Builder()
            .vertexCount(4)
            .bufferCount(1)
            .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3, 0, stride)
            .attribute(VertexBuffer.VertexAttribute.UV0, 0, VertexBuffer.AttributeType.FLOAT2, 12, stride)
            .attribute(VertexBuffer.VertexAttribute.COLOR, 0, VertexBuffer.AttributeType.FLOAT4, 20, stride)
            .attribute(VertexBuffer.VertexAttribute.TANGENTS, 0, VertexBuffer.AttributeType.FLOAT4, 36, stride)
            .build(engine)
        vertexBuffer.setBufferAt(engine, 0, vbuf)

        val ibuf = ByteBuffer.allocateDirect(6 * 2).order(ByteOrder.nativeOrder())
        for (idx in shortArrayOf(0, 3, 2, 0, 2, 1)) ibuf.putShort(idx)
        ibuf.flip()
        indexBuffer = IndexBuffer.Builder()
            .indexCount(6)
            .bufferType(IndexBuffer.Builder.IndexType.USHORT)
            .build(engine)
        indexBuffer.setBuffer(engine, ibuf)

        texture = Texture.Builder()
            .width(TEX_SIZE)
            .height(TEX_SIZE)
            .levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.SRGB8_A8)
            .build(engine)

        material = MaterialInstance.duplicate(rippleBaseMaterial, "WalkRipple")
        val mat = material.material
        val sampler = TextureSampler(
            TextureSampler.MinFilter.LINEAR,
            TextureSampler.MagFilter.LINEAR,
            TextureSampler.WrapMode.CLAMP_TO_EDGE
        )
        if (mat.hasParameter("baseColorFactor")) {
            material.setParameter("baseColorFactor", 0f, 0f, 0f, 1f)
        }
        if (mat.hasParameter("baseColorIndex")) {
            material.setParameter("baseColorIndex", 0)
        }
        if (mat.hasParameter("baseColorMap")) {
            material.setParameter("baseColorMap", texture, sampler)
        }
        if (mat.hasParameter("emissiveFactor")) {
            material.setParameter("emissiveFactor", 1f, 1f, 1f)
        }
        if (mat.hasParameter("emissiveIndex")) {
            material.setParameter("emissiveIndex", 0)
        }
        if (mat.hasParameter("emissiveMap")) {
            material.setParameter("emissiveMap", texture, sampler)
        }

        RenderableManager.Builder(1)
            .boundingBox(Box(0f, 0f, 0f, HALF_SIZE, .05f, HALF_SIZE))
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vertexBuffer, indexBuffer, 0, 6)
            .material(0, material)
            .priority(5)
            .culling(false)
            .castShadows(false)
            .receiveShadows(false)
            .layerMask(0xff, 0)
            .build(engine, entity)
        engine.transformManager.create(entity)
        scene.addEntity(entity)
    }

    fun trigger(world: Point) {
        rippleWorld = world
        rippleAge = 0f
        beaconWorld = world
    }

    fun clear() {
        rippleWorld = null
        rippleAge = WALK_RIPPLE_DURATION
        beaconWorld = null
        beaconAlpha = 0f
        setVisible(false)
    }

    fun stepAndUpload(dt: Float, liveTarget: Point?, suppress: Boolean) {
        if (destroyed) return
        if (suppress) {
            setVisible(false)
            return
        }
        if (rippleWorld != null) {
            rippleAge += dt
            if (rippleAge >= WALK_RIPPLE_DURATION) rippleWorld = null
        }
        if (liveTarget != null) {
            beaconWorld = liveTarget
            beaconAlpha = (beaconAlpha + dt * 5f).coerceAtMost(1f)
            beaconPhase += dt
        } else {
            beaconAlpha = (beaconAlpha - dt * 4f).coerceAtLeast(0f)
            if (beaconAlpha <= .005f) beaconWorld = null
        }
        val activeWorld = rippleWorld ?: beaconWorld
        val shouldShow = activeWorld != null && (rippleWorld != null || beaconAlpha > .005f)
        if (!shouldShow) {
            setVisible(false)
            return
        }
        setVisible(true)
        val center = requireNotNull(activeWorld)
        Matrix.setIdentityM(transform, 0)
        Matrix.translateM(transform, 0, center.x.toFloat(), center.h.toFloat(), (-center.d).toFloat())
        val tm = engine.transformManager
        tm.setTransform(tm.getInstance(entity), transform)

        drawTexture(
            showRipple = rippleWorld != null,
            age = rippleAge,
            showBeacon = beaconWorld != null && beaconAlpha > .005f,
            bAlpha = beaconAlpha,
            bPhase = beaconPhase
        )
        uploadTexture()
    }

    private fun setVisible(show: Boolean) {
        if (visible == show || destroyed) return
        visible = show
        val rm = engine.renderableManager
        val inst = rm.getInstance(entity)
        if (inst != 0) rm.setLayerMask(inst, 0xff, if (show) 1 else 0)
    }

    private fun drawTexture(
        showRipple: Boolean,
        age: Float,
        showBeacon: Boolean,
        bAlpha: Float,
        bPhase: Float
    ) {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val cx = TEX_SIZE * .5f
        val cy = TEX_SIZE * .5f
        val pxPerUnit = (TEX_SIZE * .5f) / HALF_SIZE

        fun drawRing(radiusUnits: Float, strokePx: Float, argb: Int, alpha: Float) {
            val a = (alpha.coerceIn(0f, 1f) * 255f).toInt()
            if (a <= 1 || radiusUnits <= .005f) return
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = strokePx
            paint.color = (argb and 0x00FFFFFF) or (a shl 24)
            canvas.drawCircle(cx, cy, radiusUnits * pxPerUnit, paint)
        }

        if (showBeacon) {
            val pulse = .5f + .5f * sin(bPhase * 4.2f)
            val r = .17f + .045f * pulse
            paint.style = Paint.Style.FILL
            val fillA = (.24f * bAlpha * 255f).toInt().coerceIn(0, 255)
            paint.color = (0x00FFF8E6) or (fillA shl 24)
            canvas.drawCircle(cx, cy, r * .62f * pxPerUnit, paint)
            drawRing(r, 8f, 0xFFFFC866.toInt(), .42f * bAlpha)
            drawRing(r, 3.6f, 0xFFFFF8E6.toInt(), .82f * bAlpha)
        }

        if (showRipple) {
            val delays = floatArrayOf(0f, .13f, .27f)
            val waveLen = .68f
            for (i in delays.indices) {
                val local = (age - delays[i]) / waveLen
                if (local !in 0f..1f) continue
                val ease = 1f - (1f - local).pow(3)
                val radius = .07f + (.74f - .08f * i) * ease
                val fadeIn = (local / .12f).coerceIn(0f, 1f)
                val fadeOut = (1f - local).pow(1.45f)
                val alpha = fadeIn * fadeOut * (1f - .15f * i)

                drawRing(radius, (14f - 6f * local), 0xFFE8913A.toInt(), alpha * .38f)
                drawRing(radius, (8f - 3f * local), 0xFFFFC866.toInt(), alpha * .72f)
                drawRing(radius, (3.8f - 1.2f * local), 0xFFFFF8E6.toInt(), alpha * .96f)
            }

            val flashT = (age / .28f).coerceIn(0f, 1f)
            if (flashT < 1f) {
                val flashA = ((1f - flashT).pow(2) * .50f * 255f).toInt().coerceIn(0, 255)
                val flashR = (.08f + .20f * flashT) * pxPerUnit
                paint.style = Paint.Style.FILL
                paint.color = (0x00FFF8E6) or (flashA shl 24)
                canvas.drawCircle(cx, cy, flashR, paint)
            }
        }
    }

    private fun uploadTexture() {
        bitmap.getPixels(pixels, 0, TEX_SIZE, 0, 0, TEX_SIZE, TEX_SIZE)
        upload.clear()
        // Convert ARGB ints to straight RGBA bytes cleanly (no dark premultiplied fringe).
        for (px in pixels) {
            val a = (px ushr 24) and 0xFF
            if (a == 0) {
                upload.put(0).put(0).put(0).put(0)
            } else {
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                upload.put(r.toByte()).put(g.toByte()).put(b.toByte()).put(a.toByte())
            }
        }
        upload.flip()
        texture.setImage(
            engine,
            0,
            Texture.PixelBufferDescriptor(upload, Texture.Format.RGBA, Texture.Type.UBYTE)
        )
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
