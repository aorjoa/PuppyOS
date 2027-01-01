package dev.puppyos.home

import android.graphics.Bitmap
import android.media.Image
import android.util.Log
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

/**
 * Renders live VirtualDisplay RGBA frames directly onto a 3D quad aligned with the living room
 * TV glass inside Filament, so YouTube plays in true 3D perspective (and behind the puppy) while
 * orbiting the room and playing with the puppy.
 */
internal class TvScreenMesh(
    private val engine: Engine,
    private val scene: Scene,
    tvGlassMaterial: MaterialInstance
) {
    companion object {
        const val WIDTH = 960
        const val HEIGHT = 540
        const val DPI = 180
        private const val TAG = "PuppyTvMesh"
    }

    private val entity: Int = EntityManager.get().create()
    private val vertexBuffer: VertexBuffer
    private val indexBuffer: IndexBuffer
    private val material: MaterialInstance
    private val texture: Texture
    private val lock = Any()
    private val staging: ByteBuffer = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4).order(ByteOrder.nativeOrder())
    private val upload: ByteBuffer = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4).order(ByteOrder.nativeOrder())
    private var dirty = false
    private var visible = false
    private var destroyed = false

    init {
        // Match the TV glass bounds from art/room.py (cx = 3.91, width = 5.44, height = 3.06)
        // offset 0.016 toward +d so it sits cleanly in front of the dark reflective TV glass.
        val cx = 3.91
        val d = -7.244
        val corners = listOf(
            Point(cx + 2.72, d, 4.71) to (0f to 0f), // Top-Left (viewer's left is +x)
            Point(cx - 2.72, d, 4.71) to (1f to 0f), // Top-Right
            Point(cx - 2.72, d, 1.65) to (1f to 1f), // Bottom-Right
            Point(cx + 2.72, d, 1.65) to (0f to 1f)  // Bottom-Left
        )
        // Interleaved: POSITION (3f), UV0 (2f), COLOR (4f), TANGENTS (4f) -> 13 floats = 52 bytes/vertex.
        val stride = 13 * 4
        val vbuf = ByteBuffer.allocateDirect(4 * stride).order(ByteOrder.nativeOrder())
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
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
        // CCW front-facing triangles toward viewer (+d): TL-BL-BR and TL-BR-TR.
        for (idx in shortArrayOf(0, 3, 2, 0, 2, 1)) ibuf.putShort(idx)
        ibuf.flip()
        indexBuffer = IndexBuffer.Builder()
            .indexCount(6)
            .bufferType(IndexBuffer.Builder.IndexType.USHORT)
            .build(engine)
        indexBuffer.setBuffer(engine, ibuf)

        texture = Texture.Builder()
            .width(WIDTH)
            .height(HEIGHT)
            .levels(1)
            .sampler(Texture.Sampler.SAMPLER_2D)
            .format(Texture.InternalFormat.SRGB8_A8)
            .build(engine)

        // Initialize with dark charcoal screen before first video frame arrives.
        upload.clear()
        for (i in 0 until WIDTH * HEIGHT) {
            upload.put(16).put(18).put(22).put(255.toByte())
        }
        upload.flip()
        texture.setImage(
            engine,
            0,
            Texture.PixelBufferDescriptor(upload, Texture.Format.RGBA, Texture.Type.UBYTE)
        )

        material = MaterialInstance.duplicate(tvGlassMaterial, "TvLiveScreen")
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
        } else {
            Log.w(TAG, "TV glass material lacks baseColorMap parameter")
        }

        val box = Box(
            (minX + maxX) * .5f, (minY + maxY) * .5f, (minZ + maxZ) * .5f,
            (maxX - minX) * .5f + .05f, (maxY - minY) * .5f + .05f, (maxZ - minZ) * .5f + .05f
        )
        RenderableManager.Builder(1)
            .boundingBox(box)
            .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vertexBuffer, indexBuffer, 0, 6)
            .material(0, material)
            .culling(true)
            .castShadows(false)
            .receiveShadows(false)
            .layerMask(0xff, 0)
            .build(engine, entity)
        scene.addEntity(entity)
    }

    fun setVisible(show: Boolean) {
        if (destroyed || visible == show) return
        visible = show
        val rm = engine.renderableManager
        val handle = rm.getInstance(entity)
        if (handle != 0) rm.setLayerMask(handle, 0xff, if (show) 1 else 0)
    }

    /** Called from ImageReader's background thread whenever VirtualDisplay produces a new frame. */
    fun submitFrame(image: Image) {
        if (destroyed) return
        val plane = image.planes.firstOrNull() ?: return
        val src = plane.buffer
        val w = image.width.coerceAtMost(WIDTH)
        val h = image.height.coerceAtMost(HEIGHT)
        val rowStride = plane.rowStride
        val rowBytes = w * 4
        synchronized(lock) {
            if (destroyed) return
            staging.clear()
            if (rowStride == rowBytes && w == WIDTH && h == HEIGHT) {
                src.position(0)
                src.limit(WIDTH * HEIGHT * 4)
                staging.put(src)
            } else {
                val row = ByteArray(rowBytes)
                for (y in 0 until h) {
                    src.position(y * rowStride)
                    src.get(row, 0, rowBytes)
                    staging.position(y * WIDTH * 4)
                    staging.put(row, 0, rowBytes)
                }
            }
            dirty = true
        }
    }

    /** Captures a TextureView frame synchronously for zero-flash handoff back to 3D room view. */
    fun submitBitmap(bitmap: Bitmap) {
        if (destroyed) return
        if (bitmap.width != WIDTH || bitmap.height != HEIGHT || bitmap.config != Bitmap.Config.ARGB_8888) return
        synchronized(lock) {
            if (destroyed) return
            staging.clear()
            bitmap.copyPixelsToBuffer(staging)
            dirty = true
        }
    }

    /** Called on the Choreographer/Filament thread right before rendering each frame. */
    fun uploadIfDirty() {
        if (destroyed || !visible) return
        synchronized(lock) {
            if (!dirty) return
            dirty = false
            staging.position(0)
            staging.limit(WIDTH * HEIGHT * 4)
            upload.clear()
            upload.put(staging)
            upload.flip()
        }
        texture.setImage(
            engine,
            0,
            Texture.PixelBufferDescriptor(upload, Texture.Format.RGBA, Texture.Type.UBYTE)
        )
    }

    fun destroy() {
        synchronized(lock) {
            if (destroyed) return
            destroyed = true
            dirty = false
        }
        scene.removeEntity(entity)
        engine.destroyEntity(entity)
        EntityManager.get().destroy(entity)
        engine.destroyMaterialInstance(material)
        engine.destroyTexture(texture)
        engine.destroyVertexBuffer(vertexBuffer)
        engine.destroyIndexBuffer(indexBuffer)
    }
}
