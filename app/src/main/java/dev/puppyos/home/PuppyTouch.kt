package dev.puppyos.home

import kotlin.math.*

internal enum class Part { Head, Ear, Body, Tail, FrontPaw, RearPaw }
internal data class Contact(val part: Part, val side: Float)

// Rounded patches on the animated skeleton. Offsets are in Blender bone space,
// measured from the pivots in art/build_scene.py, including the outer coat.
internal data class Patch(
    val bone: String, val part: Part, val x: Float, val y: Float, val z: Float, val radius: Float
)

internal val coat = buildList {
    add(Patch("Head", Part.Head, 0f, -.15f, .28f, .46f))
    add(Patch("Head", Part.Head, 0f, -.51f, .14f, .32f))
    add(Patch("Chest", Part.Body, 0f, -.27f, .24f, .49f))
    add(Patch("Chest", Part.Body, 0f, .21f, .18f, .48f))
    add(Patch("Hips", Part.Body, 0f, .04f, .17f, .45f))
    add(Patch("Tail", Part.Tail, -.1f, .02f, .25f, .37f))
    for (suffix in listOf(".L", ".R")) {
        val side = if (suffix == ".L") 1 else -1
        add(Patch("Ear$suffix", Part.Ear, side*.06f, .04f, -.19f, .24f))
        for (leg in listOf("Front", "Rear")) {
            val paw = if (leg == "Front") Part.FrontPaw else Part.RearPaw
            val pawZ = if (leg == "Front") -.18f else .04f
            add(Patch("Paw$leg$suffix", paw, 0f, -.02f, pawZ, .23f))
            add(Patch("Upper$leg$suffix", Part.Body, 0f, 0f, -.27f, .21f))
        }
    }
}

// Compare the front surfaces, so a stroke on the cheek doesn't reach through
// to the far ear. The little bit of padding accommodates a fingertip.
internal class CoatHit(
    private val dx: Float, private val dy: Float, private val focal: Double, private val padding: Float
) {
    private var nearest = Double.POSITIVE_INFINITY
    var contact: Contact? = null
        private set
    var patchIndex: Int = -1
        private set
    var cameraHit: Point? = null
        private set

    fun consider(patch: Patch, p: Point, index: Int = -1) {
        if (p.d <= .08) return
        val scale = focal / p.d
        val x = dx / scale - p.x
        val y = dy / scale + p.h
        val radius = patch.radius * 1.075 + padding / scale
        val inside = radius * radius - x*x - y*y
        if (inside < 0) return
        val depth = p.d - sqrt(inside)
        if (depth >= nearest) return
        nearest = depth
        patchIndex = index
        cameraHit = Point(dx / scale, depth, -dy / scale)
        val side = when {
            patch.bone.endsWith(".L") -> 1f
            patch.bone.endsWith(".R") -> -1f
            else -> (x / radius).coerceIn(-1.0, 1.0).toFloat()
        }
        contact = Contact(patch.part, side)
    }
}

/** Exact 3D coat hit used to conform the sculpted 3D petting hand onto the puppy's body. */
internal data class SurfaceHit(
    val contact: Contact,
    val patchIndex: Int,
    val worldPoint: Point,
    val worldNormal: Point,
    val radius: Double
)

/** A pat dips the nose once. A stroke follows the hand until it lifts. */
internal class PetResponse {
    var touching = false
        private set
    private var contact = Contact(Part.Head, 0f)
    private var stroking = false
    private var linger = 0f
    private var age = 0f
    private var phase = 0f
    private var strength = 0f
    var nod = 0f
        private set
    var lean = 0f
        private set
    var wag = 0f
        private set
    var squint = 0f
        private set
    var pawLift = 0f
        private set
    var ear = 0f
        private set

    fun press(at: Contact) {
        contact = at
        touching = true
        stroking = false
        age = 0f
        linger = 0f
    }

    fun pat() {
        age = 0f
        linger = .85f
    }

    fun stroke(at: Contact?) {
        touching = at != null
        stroking = true
        if (at != null) {
            contact = at
            linger = .55f
        }
    }

    fun release() { touching = false }

    fun step(dt: Float): Boolean {
        if (!touching && linger <= 0f && strength < .002f) return false
        if (!touching) linger = (linger - dt).coerceAtLeast(0f)
        age += dt
        val active = touching || linger > 0f
        val target = if (!active) 0f else if (linger > 0f) 1f else .36f
        val ease = 1f - exp(-dt * if (active) 16f else 6f)
        strength += (target - strength) * ease
        phase = (phase + dt * 17f) % 6.2831855f
        val head = contact.part == Part.Head || contact.part == Part.Ear
        val dip = if (head && !stroking) 17f * exp(-55f * (age-.10f).pow(2)) else 0f
        val lift = when (contact.part) {
            Part.Head, Part.Ear -> 10f
            Part.FrontPaw, Part.RearPaw -> -9f
            else -> 6f
        }
        nod += ((dip - lift + 2f*sin(6f*age)) * strength - nod) * ease
        lean += ((contact.side * 16f - (if (head) 2f else 6f)) * strength - lean) * ease
        val paw = if (contact.part == Part.FrontPaw) contact.side else 0f
        pawLift += (paw * strength - pawLift) * ease
        ear += ((if (contact.part == Part.Ear) contact.side else 0f) * strength - ear) * ease
        squint += ((if (head) .93f else .42f) * strength - squint) * ease
        wag = strength * sin(phase) * if (contact.part == Part.Tail) 38f else 27f
        return true
    }
}
