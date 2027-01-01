package dev.puppyos.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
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
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

internal const val WALK_RIPPLE_DURATION = .95f

// The toes point along local -Z (+d). Undo the floor's depth stretch before
// rotating the print, so even diagonal steps aim along the world-space route.
internal fun pawTurnDegrees(direction: Point, cameraYaw: Double, stretch: Double): Float {
    val local = direction.rotated(-cameraYaw)
    return Math.toDegrees(atan2(-local.x, local.d / stretch)).toFloat()
}

/**
 * Renders a paw stamp and its expanding echo on a true 3D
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
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }

    // Center both paths on the tap, in a 200 x 200 box.
    private val paw = Path().apply {
        moveTo(0f, -12f)
        cubicTo(24f, -12f, 33f, 9f, 52f, 29f)
        cubicTo(85f, 63f, 62f, 107f, 21f, 92f)
        cubicTo(4f, 86f, -4f, 86f, -21f, 92f)
        cubicTo(-62f, 107f, -85f, 63f, -52f, 29f)
        cubicTo(-33f, 9f, -24f, -12f, 0f, -12f)
        close()
        for (side in floatArrayOf(-1f, 1f)) {
            fun toe(x: Float, y: Float, rx: Float, ry: Float, angle: Float) {
                val oval = Path().apply { addOval(-rx, -ry, rx, ry, Path.Direction.CW) }
                val pose = android.graphics.Matrix().apply {
                    setRotate(side * angle)
                    postTranslate(side * x, y)
                }
                addPath(oval, pose)
            }
            toe(29f, -64f, 23f, 32f, 12f)
            toe(77f, -18f, 20f, 28f, 27f)
        }
    }

    // A single contour lets the wave grow around the stamp without drawing
    // the enlarged pad across the four toes of the smaller print.
    private val echo = Path().apply {
        moveTo(0f, -79f)
        cubicTo(18f, -111f, 53f, -96f, 56f, -54f)
        cubicTo(85f, -75f, 119f, -18f, 86f, 10f)
        cubicTo(65f, 27f, 83f, 32f, 80f, 59f)
        cubicTo(76f, 97f, 44f, 102f, 17f, 94f)
        cubicTo(6f, 91f, -6f, 91f, -17f, 94f)
        cubicTo(-44f, 102f, -76f, 97f, -80f, 59f)
        cubicTo(-83f, 32f, -65f, 27f, -86f, 10f)
        cubicTo(-119f, -18f, -85f, -75f, -56f, -54f)
        cubicTo(-53f, -96f, -18f, -111f, 0f, -79f)
        close()
    }

    private var rippleWorld: Point? = null
    private var rippleAge = WALK_RIPPLE_DURATION
    private var beaconWorld: Point? = null
    private var walkDirection = Point(0.0, 1.0, 0.0)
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

    fun stepAndUpload(dt: Float, liveTarget: Point?, dog: Point, camera: RoomCamera, suppress: Boolean) {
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
        // Follow the approach, then hold the last direction through the fade.
        if (center == liveTarget) {
            walkDirection = center - dog.rotated(Fetch.FRONT)
        }
        Matrix.setIdentityM(transform, 0)
        Matrix.translateM(transform, 0, center.x.toFloat(), center.h.toFloat(), (-center.d).toFloat())
        // Keep the paw legible at shallow camera angles without lifting it off the floor.
        val sight = camera.target - camera.eye
        val yaw = atan2(-sight.x, sight.d)
        Matrix.rotateM(transform, 0, Math.toDegrees(yaw).toFloat(), 0f, 1f, 0f)
        val range = hypot(center.x - camera.eye.x, center.d - camera.eye.d)
        val stretch = (.72 * range / (camera.eye.h - center.h)).coerceIn(1.0, 1.85)
        Matrix.scaleM(transform, 0, 1f, 1f, stretch.toFloat())
        Matrix.rotateM(transform, 0, pawTurnDegrees(walkDirection, yaw, stretch), 0f, 1f, 0f)
        val tm = engine.transformManager
        tm.setTransform(tm.getInstance(entity), transform)

        drawTexture()
        uploadTexture()
    }

    private fun setVisible(show: Boolean) {
        if (visible == show || destroyed) return
        visible = show
        val rm = engine.renderableManager
        val inst = rm.getInstance(entity)
        if (inst != 0) rm.setLayerMask(inst, 0xff, if (show) 1 else 0)
    }

    private fun drawTexture() {
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
        val t = (rippleAge / WALK_RIPPLE_DURATION).coerceIn(0f, 1f)
        val fade = (1f - t).pow(1.6f)
        if (rippleWorld != null) {
            val radius = .32f + .40f * (1f - (1f - t).pow(3))
            val opacity = fade * (t / .12f).coerceAtMost(1f)
            drawPaw(echo, radius, 0xFFFFA335.toInt(), .55f * opacity, stroke = 7f)
            drawPaw(echo, radius, 0xFFFFF8E6.toInt(), .97f * opacity, stroke = 3f)
        }

        // Stamp immediately, then keep a single breathing print until arrival.
        val pulse = .5f + .5f * sin(beaconPhase * 4.2f)
        val radius = .235f + .035f * pulse + .05f * fade
        val alpha = maxOf(beaconAlpha, fade)
        drawPaw(paw, radius, 0xFFFF9B28.toInt(), .86f * alpha, stroke = 4f)
        drawPaw(paw, radius, 0xFFFFF4D7.toInt(), .96f * alpha)
    }

    private fun drawPaw(path: Path, radius: Float, color: Int, opacity: Float, stroke: Float = 0f) {
        if (opacity < .005f) return
        val scale = radius * TEX_SIZE / (200f * HALF_SIZE)
        paint.style = if (stroke > 0f) Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth = stroke / scale
        paint.color = color
        paint.alpha = (255f * opacity).toInt()
        canvas.save()
        canvas.translate(TEX_SIZE * .5f, TEX_SIZE * .5f)
        canvas.scale(scale, scale)
        canvas.drawPath(path, paint)
        canvas.restore()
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
