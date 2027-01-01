package dev.puppyos.home

import android.opengl.Matrix
import com.google.android.filament.RenderableManager
import com.google.android.filament.TransformManager
import kotlin.math.*

/**
 * Animates the 3D sculpted bare hand for both petting the puppy (conforming to live coat
 * normals and curvature) and picking up, aiming, and throwing the orange fetch ball.
 */
internal class PetHandRig(
    private val tm: TransformManager,
    private val rm: RenderableManager,
    private val petRig: PetRig,
    joint: (String) -> Int,
    private val meshes: IntArray
) {
    private val root = joint("PetHand")
    private val palm = joint("HandPalm")
    private val wrist = joint("HandWrist")
    private val fingers = listOf("Thumb", "Index", "Middle", "Ring", "Pinky").map { name ->
        FingerJoints(joint("${name}1"), joint("${name}2"), name == "Thumb")
    }

    private data class FingerJoints(val prox: Int, val dist: Int, val thumb: Boolean) {
        val restProx = FloatArray(16)
        val restDist = FloatArray(16)
    }

    private val restPalm = FloatArray(16)
    private val restWrist = FloatArray(16)
    private val boneMat = FloatArray(16)
    private val invBone = FloatArray(16)
    private val work = FloatArray(16)
    private val rootMat = FloatArray(16)

    // Locked bone-local anchor so the hand moves with the puppy's nodding head / wagging tail.
    private var anchorJoint = -1
    private var anchorPart = Part.Head
    private var anchorRadius = .49f
    private val localPos = FloatArray(4)
    private val localNorm = FloatArray(4)
    private val worldPosTmp = FloatArray(4)
    private val worldNormTmp = FloatArray(4)

    private enum class Mode { None, Pet, Ball }

    // Smoothed Filament Y-up world state
    private var mode = Mode.None
    private var active = false
    private var patting = false
    private var patAge = 0f
    private var lifting = false
    private var liftAge = 0f
    private var shown = true
    private var hasPose = false

    // Ball pickup, hold, and throw animation state (Filament Y-up world coordinates)
    private var ballHolding = false
    private var ballLaunching = false
    private var ballThrowing = false
    private var ballReleasing = false
    private var ballGrabAge = 0f
    private var ballThrowAge = 0f
    private var ballReleaseAge = 0f
    private var ballBaseY = 0.20f
    private var ballAnchorX = 0f; private var ballAnchorY = 0f; private var ballAnchorZ = 0f
    private var throwDirX = 0f; private var throwDirY = 0.45f; private var throwDirZ = -0.89f
    private var throwPower = 0.7f
    private var ballVelX = 0f; private var ballVelY = 0f; private var ballVelZ = 0f
    private var lastBallX = 0f; private var lastBallY = 0f; private var lastBallZ = 0f

    private var curPx = 0f; private var curPy = 0f; private var curPz = 0f
    private var curNx = 0f; private var curNy = 1f; private var curNz = 0f
    private var curFx = 0f; private var curFy = 0f; private var curFz = 1f
    private var curCurl = 0f
    private var velRight = 0f
    private var velFwd = 0f
    private var lastPx = 0f; private var lastPy = 0f; private var lastPz = 0f

    init {
        tm.getTransform(palm, restPalm)
        tm.getTransform(wrist, restWrist)
        for (f in fingers) {
            tm.getTransform(f.prox, f.restProx)
            tm.getTransform(f.dist, f.restDist)
        }
        setVisible(false)
    }

    private fun setVisible(visible: Boolean) {
        if (shown == visible) return
        shown = visible
        val mask = if (visible) 1 else 0
        for (handle in meshes) rm.setLayerMask(handle, 0xff, mask)
    }

    fun press(hit: SurfaceHit) {
        clearBallState()
        mode = Mode.Pet
        active = true
        patting = false
        lifting = false
        patAge = 0f
        liftAge = 0f
        hasPose = false
        velRight = 0f
        velFwd = 0f
        anchorTo(hit)
    }

    fun stroke(hit: SurfaceHit?) {
        if (mode == Mode.Ball) return
        if (hit != null) {
            mode = Mode.Pet
            active = true
            patting = false
            lifting = false
            anchorTo(hit)
        } else if (active && !patting) {
            // Finger slid off the coat: lift away smoothly instead of snapping out.
            active = false
            lifting = true
            liftAge = 0f
        }
    }

    fun pat() {
        if (mode != Mode.Pet || anchorJoint < 0) return
        active = false
        patting = true
        lifting = false
        patAge = 0f
    }

    fun release() {
        if (mode != Mode.Pet || patting) return
        if (active) {
            active = false
            lifting = true
            liftAge = 0f
        }
    }

    /** Reach down and grasp the orange ball when the user starts holding/dragging it. */
    fun grabBall(worldPos: Point) {
        clearPetState()
        mode = Mode.Ball
        ballHolding = true
        ballLaunching = false
        ballThrowing = false
        ballReleasing = false
        ballGrabAge = 0f
        ballThrowAge = 0f
        ballReleaseAge = 0f
        val x = worldPos.x.toFloat()
        val y = worldPos.h.toFloat()
        val z = -worldPos.d.toFloat()
        ballBaseY = y
        ballAnchorX = x; ballAnchorY = y; ballAnchorZ = z
        lastBallX = x; lastBallY = y; lastBallZ = z
        ballVelX = 0f; ballVelY = 0f; ballVelZ = 0f
        hasPose = false
    }

    /** Release the ball without throwing (e.g. cancelled drag): open fingers and lift away. */
    fun releaseBall() {
        if (mode != Mode.Ball || ballThrowing || ballLaunching) return
        if (ballHolding) {
            ballHolding = false
            ballReleasing = true
            ballReleaseAge = 0f
        }
    }

    /** Swing the hand through a launch wind-up (if lifting from the floor) and open-finger throw follow-through. */
    fun throwBall(worldPos: Point, worldVelocity: Point, launching: Boolean) {
        val wasHolding = mode == Mode.Ball && ballHolding
        clearPetState()
        mode = Mode.Ball
        val x = worldPos.x.toFloat()
        val y = worldPos.h.toFloat()
        val z = -worldPos.d.toFloat()
        if (!wasHolding) {
            ballBaseY = y
            ballGrabAge = 0.04f
            lastBallX = x; lastBallY = y; lastBallZ = z
            ballVelX = 0f; ballVelY = 0f; ballVelZ = 0f
            hasPose = false
        }
        ballAnchorX = x; ballAnchorY = y; ballAnchorZ = z
        val vx = worldVelocity.x.toFloat()
        val vy = worldVelocity.h.toFloat()
        val vz = -worldVelocity.d.toFloat()
        val speed = sqrt(vx*vx + vy*vy + vz*vz).coerceAtLeast(1e-4f)
        throwDirX = vx / speed
        throwDirY = vy / speed
        throwDirZ = vz / speed
        throwPower = ((speed - 4.2f) / 6.2f).coerceIn(0.25f, 1.0f)
        ballHolding = false
        ballReleasing = false
        ballLaunching = launching
        ballThrowing = !launching
        ballThrowAge = 0f
    }

    private fun clearPetState() {
        active = false
        patting = false
        lifting = false
        anchorJoint = -1
    }

    private fun clearBallState() {
        ballHolding = false
        ballLaunching = false
        ballThrowing = false
        ballReleasing = false
        ballGrabAge = 0f
        ballThrowAge = 0f
        ballReleaseAge = 0f
    }

    fun clear() {
        mode = Mode.None
        clearPetState()
        clearBallState()
        hasPose = false
        setVisible(false)
    }

    private fun anchorTo(hit: SurfaceHit) {
        val j = petRig.jointOf(hit.patchIndex)
        anchorJoint = j
        anchorPart = hit.contact.part
        anchorRadius = hit.radius.toFloat()
        tm.getWorldTransform(j, boneMat)
        if (!Matrix.invertM(invBone, 0, boneMat, 0)) return
        // Convert Blender/Fetch world Point(x, d, h) -> Filament Y-up (x, h, -d)
        worldPosTmp[0] = hit.worldPoint.x.toFloat()
        worldPosTmp[1] = hit.worldPoint.h.toFloat()
        worldPosTmp[2] = -hit.worldPoint.d.toFloat()
        worldPosTmp[3] = 1f
        worldNormTmp[0] = hit.worldNormal.x.toFloat()
        worldNormTmp[1] = hit.worldNormal.h.toFloat()
        worldNormTmp[2] = -hit.worldNormal.d.toFloat()
        worldNormTmp[3] = 0f
        Matrix.multiplyMV(localPos, 0, invBone, 0, worldPosTmp, 0)
        Matrix.multiplyMV(localNorm, 0, invBone, 0, worldNormTmp, 0)
    }

    /** Call after PetRig.animate and before animator.updateBoneMatrices(). */
    fun update(
        dt: Float,
        camera: RoomCamera,
        ballWorldPos: Point,
        ballHeld: Boolean,
        ballLaunchingNow: Boolean
    ) {
        when (mode) {
            Mode.None -> {
                setVisible(false)
                return
            }
            Mode.Ball -> {
                updateBall(dt, camera, ballWorldPos, ballHeld, ballLaunchingNow)
                return
            }
            Mode.Pet -> Unit
        }
        if (!active && !patting && !lifting) {
            mode = Mode.None
            setVisible(false)
            return
        }
        if (anchorJoint < 0) {
            mode = Mode.None
            setVisible(false)
            return
        }

        // Advance pat / lift-off envelope
        var liftHeight = 0.02f
        var scale = 0.83f
        var patDipCurl = 0f
        var wristLift = 10f

        if (patting) {
            patAge += dt
            val total = 0.38f
            if (patAge >= total) {
                patting = false
                mode = Mode.None
                hasPose = false
                setVisible(false)
                return
            }
            // 0..0.11s: gentle cushion press into the fur; 0.11..0.38s: lift softly up & away.
            val press = exp(-((patAge - 0.07f) / 0.055f).pow(2))
            val out = ((patAge - 0.11f) / (total - 0.11f)).coerceIn(0f, 1f)
            val smoothOut = out * out * (3f - 2f * out)
            liftHeight = 0.02f - 0.025f * press + 0.34f * smoothOut
            scale = 0.83f * (1f - 0.24f * smoothOut * smoothOut)
            patDipCurl = 7f * press - 12f * smoothOut
            wristLift = 10f + 14f * smoothOut
        } else if (lifting) {
            liftAge += dt
            val total = 0.22f
            if (liftAge >= total) {
                lifting = false
                mode = Mode.None
                hasPose = false
                setVisible(false)
                return
            }
            val u = (liftAge / total).coerceIn(0f, 1f)
            val smoothOut = u * u * (3f - 2f * u)
            liftHeight = 0.02f + 0.32f * smoothOut
            scale = 0.83f * (1f - 0.24f * smoothOut * smoothOut)
            patDipCurl = -11f * smoothOut
            wristLift = 10f + 14f * smoothOut
        }

        // Transform locked bone-local surface contact back to live Filament world coordinates
        tm.getWorldTransform(anchorJoint, boneMat)
        Matrix.multiplyMV(worldPosTmp, 0, boneMat, 0, localPos, 0)
        Matrix.multiplyMV(worldNormTmp, 0, boneMat, 0, localNorm, 0)

        var tx = worldPosTmp[0]
        var ty = worldPosTmp[1]
        var tz = worldPosTmp[2]
        var nx = worldNormTmp[0]
        var ny = worldNormTmp[1]
        var nz = worldNormTmp[2]
        val nLen0 = sqrt(nx*nx + ny*ny + nz*nz).coerceAtLeast(1e-5f)
        nx /= nLen0; ny /= nLen0; nz /= nLen0

        // When petting low paws, gently bias normal upward so the hand reaches down over the paw
        // rather than diving into the rug.
        if (anchorPart == Part.FrontPaw || anchorPart == Part.RearPaw) {
            ny += 0.55f
        } else if (ny < -0.25f) {
            ny = -0.25f
        }
        val nLen1 = sqrt(nx*nx + ny*ny + nz*nz).coerceAtLeast(1e-5f)
        nx /= nLen1; ny /= nLen1; nz /= nLen1

        // Camera basis in Filament Y-up space (x = p.x, y = p.h, z = -p.d)
        var cfX = (camera.target.x - camera.eye.x).toFloat()
        var cfY = (camera.target.h - camera.eye.h).toFloat()
        var cfZ = -(camera.target.d - camera.eye.d).toFloat()
        val cfLen = sqrt(cfX*cfX + cfY*cfY + cfZ*cfZ).coerceAtLeast(1e-5f)
        cfX /= cfLen; cfY /= cfLen; cfZ /= cfLen

        // camRight = normalize(camForward x (0, 1, 0)) = (-cfZ, 0, cfX)
        var crX = -cfZ; var crY = 0f; var crZ = cfX
        val crLen = sqrt(crX*crX + crZ*crZ).coerceAtLeast(1e-5f)
        crX /= crLen; crZ /= crLen

        // camUp = camRight x camForward
        val cuX = crY*cfZ - crZ*cfY
        val cuY = crZ*cfX - crX*cfZ
        val cuZ = crX*cfY - crY*cfX

        // Natural right-hand reach: wrist rises gracefully from camera upper-right (~45 deg),
        // keeping the puppy's face & ears unobstructed while fingertips conform to the coat.
        val prefX = -crX * 0.66f - cuX * 0.68f + cfX * 0.28f
        val prefY = -crY * 0.66f - cuY * 0.68f + cfY * 0.28f
        val prefZ = -crZ * 0.66f - cuZ * 0.68f + cfZ * 0.28f

        val dotNP = nx*prefX + ny*prefY + nz*prefZ
        var fx = prefX - nx * dotNP
        var fy = prefY - ny * dotNP
        var fz = prefZ - nz * dotNP
        var fLen = sqrt(fx*fx + fy*fy + fz*fz)
        if (fLen < 0.15f) {
            // Fallback when normal nearly aligns with preferred reach: project camera-down onto tangent plane.
            val dotNU = -(nx*cuX + ny*cuY + nz*cuZ)
            fx = -cuX - nx * dotNU
            fy = -cuY - ny * dotNU
            fz = -cuZ - nz * dotNU
            fLen = sqrt(fx*fx + fy*fy + fz*fz).coerceAtLeast(1e-5f)
        }
        fx /= fLen; fy /= fLen; fz /= fLen

        // Target finger curl adapts automatically to the local body curvature (1 / radius):
        // broader back/chest -> relaxed flatter hand; round head -> warm cup; small ear/paw -> deeper curve.
        val curvature = (1f / anchorRadius.coerceIn(0.22f, 0.56f))
        val targetCurl = when (anchorPart) {
            Part.Body -> ((curvature - 1.6f) * 8f).coerceIn(5f, 13f)
            Part.Head -> ((curvature - 1.4f) * 14f).coerceIn(11f, 20f)
            Part.Tail -> 17f
            Part.Ear, Part.FrontPaw, Part.RearPaw -> 23f
        }

        // Smooth position, orientation, and curl across patches for silky transitions
        if (!hasPose) {
            curPx = tx; curPy = ty; curPz = tz
            curNx = nx; curNy = ny; curNz = nz
            curFx = fx; curFy = fy; curFz = fz
            curCurl = targetCurl
            lastPx = tx; lastPy = ty; lastPz = tz
            hasPose = true
        } else {
            val posEase = 1f - exp(-dt * 24f)
            val rotEase = 1f - exp(-dt * 16f)
            curPx += (tx - curPx) * posEase
            curPy += (ty - curPy) * posEase
            curPz += (tz - curPz) * posEase
            curNx += (nx - curNx) * rotEase
            curNy += (ny - curNy) * rotEase
            curNz += (nz - curNz) * rotEase
            val sn = sqrt(curNx*curNx + curNy*curNy + curNz*curNz).coerceAtLeast(1e-5f)
            curNx /= sn; curNy /= sn; curNz /= sn
            curFx += (fx - curFx) * rotEase
            curFy += (fy - curFy) * rotEase
            curFz += (fz - curFz) * rotEase
            val dNF = curNx*curFx + curNy*curFy + curNz*curFz
            curFx -= curNx * dNF
            curFy -= curNy * dNF
            curFz -= curNz * dNF
            val sf = sqrt(curFx*curFx + curFy*curFy + curFz*curFz).coerceAtLeast(1e-5f)
            curFx /= sf; curFy /= sf; curFz /= sf
            curCurl += (targetCurl - curCurl) * rotEase
        }

        // Compute orthonormal right-handed basis (R, N, F) where R = N x F (thumb side = +X)
        var rx = curNy*curFz - curNz*curFy
        var ry = curNz*curFx - curNx*curFz
        var rz = curNx*curFy - curNy*curFx
        val rLen = sqrt(rx*rx + ry*ry + rz*rz).coerceAtLeast(1e-5f)
        rx /= rLen; ry /= rLen; rz /= rLen

        // Measure subtle tangential stroke velocity for organic wrist sway & palm tilt
        if (dt > 1e-4f) {
            val vx = (curPx - lastPx) / dt
            val vy = (curPy - lastPy) / dt
            val vz = (curPz - lastPz) / dt
            val vEase = 1f - exp(-dt * 12f)
            velRight += ((vx*rx + vy*ry + vz*rz).coerceIn(-3f, 3f) - velRight) * vEase
            velFwd += ((vx*curFx + vy*curFy + vz*curFz).coerceIn(-3f, 3f) - velFwd) * vEase
            lastPx = curPx; lastPy = curPy; lastPz = curPz
        }

        // Place finger-pads right on the touched coat point, with wrist rising above the fur.
        val padBack = 0.20f * scale
        val extraUp = (liftHeight - 0.02f).coerceAtLeast(0f) * 0.35f
        val px = curPx + curNx * liftHeight - curFx * padBack
        val py = curPy + curNy * liftHeight - curFy * padBack + extraUp
        val pz = curPz + curNz * liftHeight - curFz * padBack

        tm.openLocalTransformTransaction()
        try {
            // OpenGL column-major 4x4 transform: columns are R*s (+X), N*s (+Y), F*s (+Z), P (translation)
            rootMat[0] = rx * scale;    rootMat[1] = ry * scale;    rootMat[2] = rz * scale;    rootMat[3] = 0f
            rootMat[4] = curNx * scale; rootMat[5] = curNy * scale; rootMat[6] = curNz * scale; rootMat[7] = 0f
            rootMat[8] = curFx * scale; rootMat[9] = curFy * scale; rootMat[10] = curFz * scale; rootMat[11] = 0f
            rootMat[12] = px;           rootMat[13] = py;           rootMat[14] = pz;           rootMat[15] = 1f
            tm.setTransform(root, rootMat)

            // Subtle palm roll & pitch reacting to stroke direction
            restPalm.copyInto(work)
            Matrix.rotateM(work, 0, (-velFwd * 2.8f).coerceIn(-8f, 8f), 1f, 0f, 0f)
            Matrix.rotateM(work, 0, (velRight * 3.5f).coerceIn(-9f, 9f), 0f, 1f, 0f)
            tm.setTransform(palm, work)

            // Organic wrist lift + subtle trailing sway
            restWrist.copyInto(work)
            Matrix.rotateM(work, 0, wristLift, 1f, 0f, 0f)
            Matrix.rotateM(work, 0, (-velRight * 3.2f).coerceIn(-8f, 8f), 0f, 0f, 1f)
            tm.setTransform(wrist, work)

            // Conform all 5 fingers dynamically to the local body curvature + pat/lift curve
            val totalCurl = (curCurl + patDipCurl).coerceIn(-6f, 34f)
            applyFingers(totalCurl, thumbOppose = 0.25f)
        } finally {
            tm.commitLocalTransformTransaction()
        }
        setVisible(true)
    }

    private fun updateBall(
        dt: Float,
        camera: RoomCamera,
        ballWorldPos: Point,
        ballHeld: Boolean,
        ballLaunchingNow: Boolean
    ) {
        val bx = ballWorldPos.x.toFloat()
        val by = ballWorldPos.h.toFloat()
        val bz = -ballWorldPos.d.toFloat()

        // Transition seamlessly from wind-up lift (age < 0) to release & follow-through (age >= 0).
        if (ballLaunching) {
            if (ballLaunchingNow) {
                ballAnchorX = bx; ballAnchorY = by; ballAnchorZ = bz
            } else {
                ballLaunching = false
                ballThrowing = true
                ballThrowAge = 0f
            }
        } else if (ballHolding) {
            if (ballHeld) {
                ballAnchorX = bx; ballAnchorY = by; ballAnchorZ = bz
            } else {
                ballHolding = false
                ballReleasing = true
                ballReleaseAge = 0f
            }
        }

        if (!ballHolding && !ballLaunching && !ballThrowing && !ballReleasing) {
            mode = Mode.None
            setVisible(false)
            return
        }

        // Camera basis in Filament Y-up space
        var cfX = (camera.target.x - camera.eye.x).toFloat()
        var cfY = (camera.target.h - camera.eye.h).toFloat()
        var cfZ = -(camera.target.d - camera.eye.d).toFloat()
        val cfLen = sqrt(cfX*cfX + cfY*cfY + cfZ*cfZ).coerceAtLeast(1e-5f)
        cfX /= cfLen; cfY /= cfLen; cfZ /= cfLen

        var crX = -cfZ; var crZ = cfX
        val crLen = sqrt(crX*crX + crZ*crZ).coerceAtLeast(1e-5f)
        crX /= crLen; crZ /= crLen

        val cuX = -crZ * cfY
        val cuY = crZ * cfX - crX * cfZ
        val cuZ = crX * cfY

        // Measure smooth drag velocity while holding/lifting the ball
        if ((ballHolding || ballLaunching) && dt > 1e-4f) {
            val vEase = 1f - exp(-dt * 14f)
            ballVelX += (((ballAnchorX - lastBallX) / dt).coerceIn(-6f, 6f) - ballVelX) * vEase
            ballVelY += (((ballAnchorY - lastBallY) / dt).coerceIn(-6f, 6f) - ballVelY) * vEase
            ballVelZ += (((ballAnchorZ - lastBallZ) / dt).coerceIn(-6f, 6f) - ballVelZ) * vEase
            lastBallX = ballAnchorX; lastBallY = ballAnchorY; lastBallZ = ballAnchorZ
        }

        var scale = 0.94f
        var fingerCurl = 36f
        var thumbOppose = 1.05f
        var wristPitch = 8f
        var wristYaw = 0f
        var palmPitch = 0f
        var palmRoll = 0f

        var centerX = ballAnchorX
        var centerY = ballAnchorY
        var centerZ = ballAnchorZ

        // Natural right-hand pickup -> overhand throwing transition:
        // At floor pickup (liftRatio = 0): palm cups from above-behind, wrist enters from near-right.
        // As you lift to aim (liftRatio -> 1): hand rotates behind the ball (palm facing into the room,
        // fingers wrapping over top & front, thumb cradling the inner side) ready to throw forward!
        val liftRatio = ((ballAnchorY - ballBaseY) / 1.15f).coerceIn(0f, 1f)
        val liftEase = liftRatio * liftRatio * (3f - 2f * liftRatio)
        val lateralVel = (ballVelX * crX + ballVelZ * crZ).coerceIn(-3.5f, 3.5f)
        val upVel = ballVelY.coerceIn(-3.5f, 4.5f)

        var fx = cfX * (0.74f - 0.14f * liftEase) - crX * (0.52f - 0.26f * liftEase) + cuX * (-0.06f + 0.72f * liftEase)
        var fy = cfY * (0.74f - 0.14f * liftEase) + cuY * (-0.06f + 0.72f * liftEase)
        var fz = cfZ * (0.74f - 0.14f * liftEase) - crZ * (0.52f - 0.26f * liftEase) + cuZ * (-0.06f + 0.72f * liftEase)

        var nx = cuX * (0.86f - 0.48f * liftEase) - cfX * (0.34f + 0.46f * liftEase) + crX * (0.32f + 0.10f * liftEase)
        var ny = cuY * (0.86f - 0.48f * liftEase) - cfY * (0.34f + 0.46f * liftEase)
        var nz = cuZ * (0.86f - 0.48f * liftEase) - cfZ * (0.34f + 0.46f * liftEase) + crZ * (0.32f + 0.10f * liftEase)

        // Local offset from ball center to hand root so palm & wrapped fingers cradle Fetch.R = 0.202 snugly
        var localN = 0.215f
        var localF = -0.105f
        var localR = -0.020f

        if (ballHolding || ballLaunching) {
            ballGrabAge += dt
            val grabT = (ballGrabAge / 0.13f).coerceIn(0f, 1f)
            val grabEase = grabT * grabT * (3f - 2f * grabT)
            // Reach down slightly open, then wrap all 5 fingers snugly around the ball.
            val approach = 1f - grabEase
            localN += 0.14f * approach
            localF -= 0.08f * approach
            fingerCurl = 8f + 30f * grabEase
            thumbOppose = 0.40f + 0.68f * grabEase
            wristPitch = 10f - 20f * liftEase - (upVel * 2.0f).coerceIn(-6f, 8f)
            wristYaw = (-lateralVel * 2.8f).coerceIn(-9f, 9f)
            palmRoll = (lateralVel * 3.8f).coerceIn(-12f, 12f)
            palmPitch = (-upVel * 2.2f).coerceIn(-8f, 8f)

            if (ballLaunching) {
                // During tap/Play preset wind-up lift, pull behind the ball and aim along throwDir.
                val wind = liftEase
                fx = fx * (1f - 0.42f * wind) + (throwDirX * 0.6f + cuX * 0.5f) * (0.42f * wind)
                fy = fy * (1f - 0.42f * wind) + (throwDirY * 0.6f + cuY * 0.5f) * (0.42f * wind)
                fz = fz * (1f - 0.42f * wind) + (throwDirZ * 0.6f + cuZ * 0.5f) * (0.42f * wind)
                wristPitch = -18f * wind
                palmPitch = -10f * wind
            }
        } else if (ballThrowing) {
            ballThrowAge += dt
            val total = 0.46f
            if (ballThrowAge >= total) {
                ballThrowing = false
                mode = Mode.None
                hasPose = false
                setVisible(false)
                return
            }
            val u = (ballThrowAge / total).coerceIn(0f, 1f)
            // Energetic forward follow-through behind the ball's trajectory, then gentle drift & fade.
            val swing = 1f - (1f - (u / 0.55f).coerceIn(0f, 1f)).pow(3)
            val open = (u / 0.28f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
            val exit = ((u - 0.44f) / 0.56f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

            val travel = (0.44f + 0.28f * throwPower) * swing
            centerX = ballAnchorX + throwDirX * travel + crX * (0.14f * exit)
            centerY = ballAnchorY + throwDirY * travel * 0.72f - 0.16f * exit
            centerZ = ballAnchorZ + throwDirZ * travel + crZ * (0.14f * exit)

            // Snap fingertips forward along the throw arc while the back of the hand rotates upward.
            val aim = 0.80f * swing
            fx = fx * (1f - aim) + (throwDirX * 0.92f - cuX * 0.22f * swing) * aim
            fy = fy * (1f - aim) + (throwDirY * 0.92f - cuY * 0.22f * swing) * aim
            fz = fz * (1f - aim) + (throwDirZ * 0.92f - cuZ * 0.22f * swing) * aim
            nx = nx * (1f - 0.55f * swing) + (cuX * 0.82f - cfX * 0.45f) * (0.55f * swing)
            ny = ny * (1f - 0.55f * swing) + (cuY * 0.82f - cfY * 0.45f) * (0.55f * swing)
            nz = nz * (1f - 0.55f * swing) + (cuZ * 0.82f - cfZ * 0.45f) * (0.55f * swing)

            // Fingers uncurl wide as the ball launches out of the palm; wrist snaps down-forward.
            fingerCurl = 38f * (1f - open) - 8f * open + 5f * exit
            thumbOppose = 1.05f * (1f - open) + 0.15f * open
            wristPitch = -16f * (1f - open) - 26f * open + 14f * exit
            palmPitch = -18f * open + 8f * exit
            localN += 0.06f * open + 0.14f * exit
            scale = 0.94f * (1f - 0.28f * exit * exit)
        } else if (ballReleasing) {
            ballReleaseAge += dt
            val total = 0.22f
            if (ballReleaseAge >= total) {
                ballReleasing = false
                mode = Mode.None
                hasPose = false
                setVisible(false)
                return
            }
            val u = (ballReleaseAge / total).coerceIn(0f, 1f)
            val smoothOut = u * u * (3f - 2f * u)
            fingerCurl = 34f * (1f - smoothOut) - 7f * smoothOut
            thumbOppose = 1.00f * (1f - smoothOut) + 0.20f * smoothOut
            wristPitch = 10f + 14f * smoothOut
            localN += 0.32f * smoothOut
            scale = 0.94f * (1f - 0.24f * smoothOut * smoothOut)
        }

        // Normalize target F and orthogonalize N so (R, N, F) is strictly right-handed orthonormal.
        val fLen = sqrt(fx*fx + fy*fy + fz*fz).coerceAtLeast(1e-5f)
        fx /= fLen; fy /= fLen; fz /= fLen
        val dNF0 = nx*fx + ny*fy + nz*fz
        nx -= fx * dNF0; ny -= fy * dNF0; nz -= fz * dNF0
        val nLen = sqrt(nx*nx + ny*ny + nz*nz).coerceAtLeast(1e-5f)
        nx /= nLen; ny /= nLen; nz /= nLen

        if (!hasPose) {
            curNx = nx; curNy = ny; curNz = nz
            curFx = fx; curFy = fy; curFz = fz
            curCurl = fingerCurl
            hasPose = true
        } else {
            val rotEase = 1f - exp(-dt * (if (ballThrowing) 26f else 18f))
            curNx += (nx - curNx) * rotEase
            curNy += (ny - curNy) * rotEase
            curNz += (nz - curNz) * rotEase
            val sn = sqrt(curNx*curNx + curNy*curNy + curNz*curNz).coerceAtLeast(1e-5f)
            curNx /= sn; curNy /= sn; curNz /= sn
            curFx += (fx - curFx) * rotEase
            curFy += (fy - curFy) * rotEase
            curFz += (fz - curFz) * rotEase
            val dNF = curNx*curFx + curNy*curFy + curNz*curFz
            curFx -= curNx * dNF
            curFy -= curNy * dNF
            curFz -= curNz * dNF
            val sf = sqrt(curFx*curFx + curFy*curFy + curFz*curFz).coerceAtLeast(1e-5f)
            curFx /= sf; curFy /= sf; curFz /= sf
            curCurl += (fingerCurl - curCurl) * rotEase
        }

        var rx = curNy*curFz - curNz*curFy
        var ry = curNz*curFx - curNx*curFz
        var rz = curNx*curFy - curNy*curFx
        val rLen = sqrt(rx*rx + ry*ry + rz*rz).coerceAtLeast(1e-5f)
        rx /= rLen; ry /= rLen; rz /= rLen

        val px = centerX + (rx * localR + curNx * localN + curFx * localF) * scale
        val py = centerY + (ry * localR + curNy * localN + curFy * localF) * scale
        val pz = centerZ + (rz * localR + curNz * localN + curFz * localF) * scale

        tm.openLocalTransformTransaction()
        try {
            rootMat[0] = rx * scale;    rootMat[1] = ry * scale;    rootMat[2] = rz * scale;    rootMat[3] = 0f
            rootMat[4] = curNx * scale; rootMat[5] = curNy * scale; rootMat[6] = curNz * scale; rootMat[7] = 0f
            rootMat[8] = curFx * scale; rootMat[9] = curFy * scale; rootMat[10] = curFz * scale; rootMat[11] = 0f
            rootMat[12] = px;           rootMat[13] = py;           rootMat[14] = pz;           rootMat[15] = 1f
            tm.setTransform(root, rootMat)

            restPalm.copyInto(work)
            Matrix.rotateM(work, 0, palmPitch, 1f, 0f, 0f)
            Matrix.rotateM(work, 0, palmRoll, 0f, 1f, 0f)
            tm.setTransform(palm, work)

            restWrist.copyInto(work)
            Matrix.rotateM(work, 0, wristPitch, 1f, 0f, 0f)
            Matrix.rotateM(work, 0, wristYaw, 0f, 0f, 1f)
            tm.setTransform(wrist, work)

            applyFingers(curCurl.coerceIn(-10f, 40f), thumbOppose = thumbOppose)
        } finally {
            tm.commitLocalTransformTransaction()
        }
        setVisible(true)
    }

    private fun applyFingers(totalCurl: Float, thumbOppose: Float) {
        val cascade = floatArrayOf(0.86f, 0.94f, 1.00f, 1.04f, 1.06f)
        for (i in fingers.indices) {
            val f = fingers[i]
            val c = totalCurl * cascade[i]
            f.restProx.copyInto(work)
            // Negative X rotation in glTF bone space curls fingers downward (-Y) around the surface/ball.
            Matrix.rotateM(work, 0, -c * 0.78f, 1f, 0f, 0f)
            if (f.thumb) Matrix.rotateM(work, 0, -c * thumbOppose, 0f, 0f, 1f)
            tm.setTransform(f.prox, work)

            f.restDist.copyInto(work)
            Matrix.rotateM(work, 0, -c * 0.95f, 1f, 0f, 0f)
            tm.setTransform(f.dist, work)
        }
    }
}
