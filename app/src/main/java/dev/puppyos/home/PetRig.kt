package dev.puppyos.home

import android.opengl.Matrix
import com.google.android.filament.TransformManager
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** Apply small local offsets after the base clip and before skinning. */
internal class PetRig(private val tm: TransformManager, joint: (String) -> Int) {
    val response = PetResponse()
    private val parts = coat.map { it to joint(it.bone) }
    private val centers = Array(parts.size) { Point(.0, .0, .0) }
    private val head = joint("Head")
    private val tail = joint("Tail")
    private val ears = intArrayOf(joint("Ear.L"), joint("Ear.R"))
    private val forelegs = intArrayOf(joint("UpperFront.L"), joint("UpperFront.R"))
    private val lids = intArrayOf(joint("Lid.L"), joint("Lid.R"))
    private val m = FloatArray(16)

    fun jointOf(patchIndex: Int): Int = parts[patchIndex].second

    fun hitSurface(camera: RoomCamera, width: Int, height: Int, x: Float, y: Float, pad: Float): SurfaceHit? {
        val hit = CoatHit(x - width*.5f, y - height*.5f, height / (2*camera.tanHalfFov), pad)
        for (i in parts.indices) {
            val (patch, joint) = parts[i]
            tm.getWorldTransform(joint, m)
            fun axis(k: Int) = (m[k] * patch.x + m[k+4] * patch.y + m[k+8] * patch.z + m[k+12]).toDouble()
            val world = Point(axis(0), -axis(2), axis(1))
            centers[i] = world
            hit.consider(patch, camera.relativeWorld(world), i)
        }
        val contact = hit.contact ?: return null
        val camHit = hit.cameraHit ?: return null
        val idx = hit.patchIndex
        val patch = parts[idx].first
        val center = centers[idx]
        val radius = patch.radius * 1.075
        val raw = camera.toWorld(camHit) - center
        val rawLen = sqrt(raw.dot(raw))
        val radial = if (rawLen > 1e-6) raw * (1.0 / rawLen) else Point(.0, .0, 1.0)
        // Snap onto the physical coat sphere even when touched via the 7dp padding halo.
        val surface = center + radial * radius
        // Smooth metaball-like normal across overlapping patches so gliding from head to
        // ear, neck or back rotates the 3D hand smoothly across curved contours.
        var nx = radial.x * .35
        var nd = radial.d * .35
        var nh = radial.h * .35
        for (i in parts.indices) {
            val r = parts[i].first.radius * 1.075
            val delta = surface - centers[i]
            val dist = sqrt(delta.dot(delta))
            if (dist < 1e-5) continue
            val gap = (dist - r) / (r * .42)
            val w = exp(-gap * gap)
            if (w > .02) {
                nx += (delta.x / dist) * w
                nd += (delta.d / dist) * w
                nh += (delta.h / dist) * w
            }
        }
        val nLen = sqrt(nx*nx + nd*nd + nh*nh).coerceAtLeast(1e-6)
        return SurfaceHit(contact, idx, surface, Point(nx / nLen, nd / nLen, nh / nLen), radius)
    }

    fun hit(camera: RoomCamera, width: Int, height: Int, x: Float, y: Float, pad: Float): Contact? =
        hitSurface(camera, width, height, x, y, pad)?.contact

    fun animate(dt: Float, awake: Boolean) {
        if (!response.step(dt) || !awake) return
        with(response) {
            tm.getTransform(head, m)
            Matrix.rotateM(m, 0, nod, 1f, 0f, 0f)
            Matrix.rotateM(m, 0, lean, 0f, 1f, 0f)
            Matrix.rotateM(m, 0, lean * .65f, 0f, 0f, 1f)
            tm.setTransform(head, m)
            tm.getTransform(tail, m)
            Matrix.rotateM(m, 0, wag, .16f, -.86f, .47f)
            tm.setTransform(tail, m)
            // Lift the touched foreleg from the shoulder, leaving the
            // supporting paws planted in the original standing or seated pose.
            if (abs(pawLift) > .001f) {
                val leg = forelegs[if (pawLift > 0f) 0 else 1]
                val amount = abs(pawLift)
                tm.getTransform(leg, m)
                m[14] += .085f * amount
                Matrix.rotateM(m, 0, -12f * amount, 1f, 0f, 0f)
                tm.setTransform(leg, m)
            }
            for (i in ears.indices) {
                tm.getTransform(ears[i], m)
                val flick = if ((ear > 0f) == (i == 0)) -ear * 24f else 0f
                Matrix.rotateM(m, 0, flick + wag*.18f, 0f, 1f, 0f)
                tm.setTransform(ears[i], m)
                tm.getTransform(lids[i], m)
                Matrix.scaleM(m, 0, 1f, 1f, 1f - squint)
                tm.setTransform(lids[i], m)
            }
        }
    }
}
