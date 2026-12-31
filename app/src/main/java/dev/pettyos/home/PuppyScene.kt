package dev.pettyos.home

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.graphics.createBitmap
import android.opengl.Matrix
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.app.NotificationManager
import kotlin.random.Random
import android.view.Choreographer
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.IndirectLight
import com.google.android.filament.utils.ModelViewer
import com.google.android.filament.utils.Utils
import java.io.FileInputStream
import java.nio.channels.FileChannel
import kotlin.math.*

/** Owns the native scene for the lifetime of one Android surface view. */
class PuppyScene(context: Context) : SurfaceView(context), Choreographer.FrameCallback {
    private val clock = Choreographer.getInstance()
    private val viewer: ModelViewer
    private val clips: Map<String, Int>
    private val routine = Routine()
    private var animation = "Idle"
    private val sitDuration: Float
    private var lowering = 0f
    private var seatedTime = 0f
    val sitting get() = (pending ?: animation) == "Sit"
    // Seconds into Settle. Reverse the same foot placements when waking.
    private var settling = 0f
    private var restTime = 0f
    private val settleDuration: Float
    private val curlProgress: Float
        get() {
            val t = settling / settleDuration
            return t*t*(3f-2f*t)
        }
    private var pending: String? = null
    private var barkCue = false
    private var pool: SoundPool? = null
    private var clip = 0
    private var stream = 0
    var interactive = false
    var watching = false
        set(value) {
            if (value && !field) {
                pool?.stop(stream)
                barkCue = false
            }
            field = value
        }
    var sound by mutableStateOf(true)
        private set

    fun enableSound(value: Boolean) {
        sound = value
        if (!value) pool?.stop(stream)
        if (value && pool == null) {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            pool = SoundPool.Builder().setMaxStreams(1).setAudioAttributes(attrs).build().also {
                clip = it.load(context, R.raw.woof, 1)
            }
        }
    }

    private fun woof() {
        val audio = context.getSystemService(AudioManager::class.java)
        val alerts = context.getSystemService(NotificationManager::class.java)
        if (interactive && !watching && hasWindowFocus() && sound && !asleep && !audio.isMusicActive &&
            audio.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            alerts.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL) {
            stream = pool?.play(clip,.49f,.49f,1,0,1f) ?: 0
        }
    }
    private var start = 0L
    private var previous: Pair<Int, Float>? = null
    private var previousFrame = 0L
    private var running = false
    private var angle = Fetch.FRONT
    private val furniture = context.assets.open("room.csv").bufferedReader().useLines { lines ->
        lines.map(Bounds::parse).toList()
    }
    private val ball = Fetch(furniture)
    private val phone = furniture.single { it.label == "Phone" }
    private val receiver: Int
    private val receiverPose = FloatArray(16)
    private var ringTime = 0.0
    private var beforeRing: Double? = null
    var ringing = false
        set(value) {
            if (field == value) return
            field = value
            if (value) {
                beforeRing = angle
                ringTime = 0.0
                routine.deferRun()
            } else {
                beforeRing?.let { angle = it; ball.view(angle - Fetch.FRONT) }
                beforeRing = null
                viewer.engine.transformManager.setTransform(receiver, receiverPose)
            }
        }

    fun hitPhone(x: Float, y: Float): Boolean {
        if (!ready || height == 0) return false
        return ball.camera(width.toDouble()/height, curlProgress.toDouble())
            .hitsPhone(phone, x, y, width, height, 28f * resources.displayMetrics.density)
    }

    private fun ring(dt: Double) {
        ringTime += dt
        val delta = PI/2 - (angle - Fetch.FRONT)
        angle += atan2(sin(delta), cos(delta)) * (1 - exp(-dt*7))
        ball.view(angle - Fetch.FRONT)
        receiverPose.copyInto(matrix)
        val shake = if (ringTime % 2.2 < 1.36) sin(44*ringTime) else .0
        matrix[13] += (.088*abs(shake)).toFloat()
        matrix[12] += (.041*shake).toFloat()
        viewer.engine.transformManager.setTransform(receiver, matrix)
    }
    private val ballTransform: Int
    private val shadowTransform: Int
    private val headTransform: Int
    private val dogTransform: Int
    private val dogShadow: Int
    private val tongueMesh: Int
    private var tongueHidden = false
    private var yaw = -.754
    private var pitch = .082
    private val matrix = FloatArray(16)
    private val shade = FloatArray(16)
    private var checking = false
    private var nextCheck = 0L
    private val sample = createBitmap(1, 1)
    var ready by mutableStateOf(false)
        private set
    private var asleep = false
    val resting get() = asleep || routine.resting

    fun care(sleep: Boolean, action: Care?) {
        val waking = resting && !sleep
        val changed = sleep != asleep
        asleep = sleep
        when {
            changed && sleep -> play("Sleep")
            action == Care.Wake || (waking && action == Care.Pet) -> play("Stretch")
            action != null && action != Care.Sleep -> play(action.name)
            changed -> play("Stretch")
        }
    }

    init {
        Utils.init()
        val supportsVulkan = context.packageManager.hasSystemFeature(
            PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x00403000 // Vulkan 1.3
        )
        val backend = if (supportsVulkan) Engine.Backend.VULKAN else Engine.Backend.OPENGL
        viewer = ModelViewer(this, engine = Engine.create(backend), manipulator = null)
        val engine = viewer.engine
        // Multisample the thin tapered tips of the coat, especially in motion.
        viewer.view.multiSampleAntiAliasingOptions =
            com.google.android.filament.View.MultiSampleAntiAliasingOptions().apply {
                enabled = true
                sampleCount = 4
            }
        val light = engine.lightManager
        val sun = light.getInstance(viewer.light)
        light.setDirection(sun, .72f, -.90f, -.32f)
        light.setColor(sun, 1f, .937f, .837f)
        light.setIntensity(sun, 73_000f)
        viewer.scene.indirectLight = IndirectLight.Builder()
            .irradiance(1, floatArrayOf(1f, .982f, .981f))
            .intensity(20_500f).build(engine)
        context.assets.openFd("puppy.glb").use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use { channel ->
                viewer.loadModelGlb(channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length))
            }
        }
        val asset = requireNotNull(viewer.asset)
        val tm = engine.transformManager
        dogTransform = tm.getInstance(asset.getFirstEntityByName("Puppy"))
        receiver = tm.getInstance(asset.getFirstEntityByName("Receiver"))
        tm.getTransform(receiver, receiverPose)
        dogShadow = tm.getInstance(asset.getFirstEntityByName("DogShadow"))
        headTransform = tm.getInstance(asset.getFirstEntityByName("Head"))
        ballTransform = tm.getInstance(asset.getFirstEntityByName("FetchBall"))
        shadowTransform = tm.getInstance(asset.getFirstEntityByName("BallShadow"))
        val rm = engine.renderableManager
        // The skinned mesh and its animated joint are both named "Tongue".
        tongueMesh = rm.getInstance(asset.renderableEntities.single { asset.getName(it) == "Tongue" })
        for (entity in asset.renderableEntities) {
            val handle = rm.getInstance(entity)
            val name = asset.getName(entity)
            rm.setCastShadows(handle, name in setOf("Standing dog", "Round head", "Drop ear", "Plumed curl", "FetchBall", "Treat toy"))
            rm.setReceiveShadows(handle, name != "BallShadow")
            // Skinned parts can move beyond their original bind-pose bounds.
            rm.setCulling(handle, false)
        }
        val animator = requireNotNull(viewer.animator)
        clips = (0 until animator.animationCount).associateBy(animator::getAnimationName)
        sitDuration = animator.getAnimationDuration(clips.getValue("SitDown"))
        settleDuration = animator.getAnimationDuration(clips.getValue("Settle"))
    }

    fun show(visible: Boolean) {
        if (running == visible) return
        running = visible
        previousFrame = 0L
        if (!visible) {
            pool?.stop(stream)
            barkCue = false
        }
        if (visible) clock.postFrameCallback(this) else clock.removeFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        show(false)
        pool?.release()
        pool = null
        super.onDetachedFromWindow() // ModelViewer's detach listener releases its engine.
    }

    fun orbit(fraction: Float) {
        routine.deferRun()
        angle = (angle - fraction * PI) % (2 * PI)
        ball.view(angle - Fetch.FRONT)
    }

    fun front() {
        angle = Fetch.FRONT
        ball.view(.0)
        ball.cancel()
    }

    fun pickBall(x: Float, y: Float): Boolean {
        if (!ready || !ball.hit(x, y, width, height, 32f * resources.displayMetrics.density, curlProgress.toDouble())) return false
        ball.recall()
        ball.hold(.0, .0)
        return true
    }

    fun dragBall(dx: Double, lift: Double) {
        if (ball.held) ball.hold(dx, lift)
    }

    fun cancelDrag() {
        if (ball.held) ball.cancel()
    }

    fun throwBall(dx: Double, lift: Double, seconds: Double): Boolean {
        if (!ball.held) return false
        ball.toss(dx, lift, seconds)
        return true
    }

    private fun moveBall() {
        val p = ball.position.rotated(Fetch.FRONT)
        val tm = viewer.engine.transformManager
        Matrix.setIdentityM(matrix, 0)
        Matrix.translateM(matrix, 0, p.x.toFloat(), p.h.toFloat(), -p.d.toFloat())
        Matrix.rotateM(matrix, 0, -22f, 0f, 0f, 1f)
        Matrix.rotateM(matrix, 0, -28f, 1f, 0f, 0f)
        Matrix.rotateM(matrix, 0, Math.toDegrees(ball.spin).toFloat(), 1f, 0f, 0f)
        tm.setTransform(ballTransform, matrix)
        val ground = ball.ground()
        val fade = (1 - (p.h - Fetch.R - ground)*1.6).coerceIn(.001, 1.0).toFloat()
        Matrix.setIdentityM(matrix, 0)
        Matrix.translateM(matrix, 0, p.x.toFloat(), ground.toFloat()+.005f, -p.d.toFloat())
        Matrix.scaleM(matrix, 0, fade, 1f, fade)
        tm.setTransform(shadowTransform, matrix)
    }

    private fun moveDog(dt: Double) {
        val tm = viewer.engine.transformManager
        val dog = ball.dog.rotated(Fetch.FRONT)
        val bearing = Math.toDegrees(ball.heading + Fetch.FRONT).toFloat()
        val h = ball.dogFloor.toFloat()
        Matrix.setIdentityM(matrix, 0)
        Matrix.translateM(matrix, 0, dog.x.toFloat(), h+.006f, -dog.d.toFloat())
        Matrix.rotateM(matrix, 0, bearing, 0f, 1f, 0f)
        // The hips rotate inside the rig as the puppy turns and curls up.
        val rest = (settling / (settleDuration*.61f)).coerceIn(0f,1f)
        val turn = -123.19f*rest*rest*(3-2*rest)
        val curl = curlProgress
        matrix.copyInto(shade)
        Matrix.rotateM(shade, 0, turn, 0f, 1f, 0f)
        Matrix.scaleM(shade, 0, 1f+.32f*curl, 1f, 1f-.18f*curl)
        tm.setTransform(dogShadow, shade)
        Matrix.translateM(matrix, 0, 0f, -.006f, 0f)
        Matrix.scaleM(matrix, 0, 1.075f, 1.075f, 1.075f)
        tm.setTransform(dogTransform, matrix)
        // Keep the rig untouched. Restore visibility even if the chase ended between frames.
        val gripping = ball.gripping
        if (gripping != tongueHidden) {
            viewer.engine.renderableManager.setLayerMask(tongueMesh, 0xff, if (gripping) 0 else 1)
            tongueHidden = gripping
        }
        if (!ball.flying) return

        // Place the jaw socket (.695 forward, .064 up from the head pivot)
        // on the same path as the physical grip. Bone axes here are Blender-local.
        val target = (ball.position-ball.dog).rotated(-ball.heading)
        val look = if (ball.stage == Stage.Drop) -.754 else atan2(target.x,-target.d).coerceIn(-.94,.94)
        val nod = atan2(target.h-1.5, hypot(target.x,target.d)).coerceIn(-.31,.43)
        val ease = 1-exp(-dt*11)
        yaw = if (gripping) .0 else yaw+(look-yaw)*ease
        pitch = if (gripping) ball.mouthPitch else pitch+(nod-pitch)*ease
        tm.getTransform(headTransform, matrix)
        val reach = ball.mouthReach/1.075 - .695*cos(pitch) + .064*sin(pitch)
        val height = ball.mouthHeight/1.075 - .695*sin(pitch) - .064*cos(pitch)
        val y = if (gripping) (.1-reach).toFloat() else matrix[13]
        val z = if (gripping) (height-.62).toFloat() else matrix[14]
        Matrix.setIdentityM(matrix, 0)
        Matrix.translateM(matrix, 0, 0f, y, z)
        Matrix.rotateM(matrix, 0, Math.toDegrees(yaw).toFloat(), 0f, 0f, 1f)
        Matrix.rotateM(matrix, 0, -Math.toDegrees(pitch).toFloat(), 1f, 0f, 0f)
        tm.setTransform(headTransform, matrix)
    }

    fun play(request: String) {
        routine.interrupt()
        val name = if (request == "Stand") "Idle" else request
        if (name != "Play" && (ball.roaming || ball.flying)) {
            ball.recall()
            pending = name
            return
        }
        pending = null
        perform(name)
    }

    private fun perform(name: String) {
        if (name == "Run") {
            if (animation == "Sleep" || animation == "Sit") perform("Idle")
            ball.roam(if (Random.nextBoolean()) 1.0 else -1.0,Random.nextDouble(.89,1.01))
            return
        }
        barkCue = name == "Bark"
        if (!barkCue && stream != 0) {
            pool?.stop(stream)
            stream = 0
        }
        val now = System.nanoTime()
        if (name == "Play") {
            if (!ball.flying && !ball.held) ball.toss()
            yaw = -.754
            pitch = .082
        }
        previous = when {
            animation == "Sleep" -> null
            lowering == sitDuration -> clips.getValue("Sit") to seatedTime
            lowering > 0f -> clips.getValue("SitDown") to lowering
            else -> clips.getValue(animation) to time(now)
        }
        // Stand retraces the fold. Other tricks blend directly from the current pose.
        if (name != "Sit" && name != "Idle") lowering = 0f
        seatedTime = 0f
        start = now
        animation = name
    }

    private fun time(now: Long): Float {
        val duration = viewer.animator!!.getAnimationDuration(clips.getValue(animation))
        return ((now - start).coerceAtLeast(0L) / 1e9 % duration).toFloat()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        clock.postFrameCallback(this)
        if (frameTimeNanos - previousFrame < 32_000_000L) return
        val dt = if (previousFrame == 0L) .0 else (frameTimeNanos - previousFrame) / 1e9
        previousFrame = frameTimeNanos
        if (start == 0L || !ready) start = frameTimeNanos
        val animator = viewer.animator!!
        val tick = dt.coerceIn(.0,.12)
        if (ringing) ring(tick)
        ball.step(tick)
        val still = !ball.flying && !ball.roaming && !ball.held
        val elapsed = (frameTimeNanos-start)/1e9
        if (still && pending != null) {
            val request = requireNotNull(pending)
            pending = null
            perform(request)
        } else if (still && animation=="Play") {
            perform(if (asleep) "Sleep" else "Idle")
        } else if (still && animation!="Sleep" && animation!="Idle" && animation!="Sit" &&
            elapsed >= animator.getAnimationDuration(clips.getValue(animation))) {
            perform(if (asleep) "Sleep" else "Idle")
        } else if (ready && interactive && still && !asleep && animation!="Sit" && hasWindowFocus()) {
            routine.next(tick, animation=="Idle")?.let { perform(it) }
        }
        if (barkCue && frameTimeNanos-start >= 300_000_000L) {
            barkCue = false
            if (frameTimeNanos-start < 500_000_000L) woof()
        }
        val lyingDown = animation == "Sleep"
        val riseSpeed = if (animation=="Play") 4.9f else 1.85f
        val amount = tick.toFloat() * (if (lyingDown) 1f else -riseSpeed)
        val wasDown = settling == settleDuration
        settling = (settling + amount).coerceIn(0f, settleDuration)
        // Start at the exhale shared by the last Settle and first Sleep frames.
        // Preserve the current chest expansion as the head starts to lift.
        if (settling == settleDuration) {
            val clip = clips.getValue("Sleep")
            restTime = if (wasDown) (restTime + tick.toFloat()) % animator.getAnimationDuration(clip) else 0f
            animator.applyAnimation(clip, restTime)
        } else if (settling > 0f) {
            animator.applyAnimation(clips.getValue("Settle"), settling)
            val lift = (settleDuration - settling) / .42f
            if (restTime > 0f && lift < 1f) {
                animator.applyCrossFade(clips.getValue("Sleep"), restTime, lift*lift*(3f-2f*lift))
            } else if (!lyingDown && animation != "Sit" && settling < .30f) {
                animator.applyCrossFade(clips.getValue(animation), time(frameTimeNanos), settling/.30f)
            }
        } else if (animation == "Sit" || lowering > 0f) {
            val seated = lowering == sitDuration
            val speed = if (animation == "Sit") 1f else if (ball.roaming) -3f else -1.25f
            lowering = (lowering + tick.toFloat()*speed).coerceIn(0f, sitDuration)
            if (lowering < sitDuration) {
                animator.applyAnimation(clips.getValue("SitDown"), lowering)
                if (lowering == 0f) {
                    start = frameTimeNanos
                    previous = null
                }
            } else {
                val clip = clips.getValue("Sit")
                if (seated) seatedTime = (seatedTime + tick.toFloat()) % animator.getAnimationDuration(clip)
                animator.applyAnimation(clip, seatedTime)
            }
        } else {
            restTime = 0f
            animator.applyAnimation(clips.getValue(animation), time(frameTimeNanos))
        }
        previous?.let { (clip, t) ->
            val u = ((frameTimeNanos-start)/300_000_000f).coerceIn(0f,1f)
            val blend = u*u*(3-2*u)
            if (blend >= 1f) previous = null else animator.applyCrossFade(clip, t, blend)
        }
        if ((ball.flying || ball.roaming) && ball.running > .001) {
            animator.applyCrossFade(clips.getValue("Run"), (ball.stride*.5).toFloat(), (1-ball.running).toFloat())
        }
        moveBall()
        moveDog(dt)
        animator.updateBoneMatrices()
        val viewport = viewer.view.viewport
        if (viewport.width <= 0 || viewport.height <= 0) return
        val ratio = viewport.width.toDouble() / viewport.height
        val (eye, target, tanHalfFov) = ball.camera(ratio, curlProgress.toDouble())
        val fov = 2 * Math.toDegrees(atan(tanHalfFov))
        viewer.camera.setProjection(fov, ratio, .08, 56.0, Camera.Fov.VERTICAL)
        viewer.camera.lookAt(eye.x, eye.h, -eye.d, target.x, target.h, -target.d, 0.0, 1.0, 0.0)
        viewer.render(frameTimeNanos)
        // Async GL resource loading can finish long before the driver presents a
        // buffer. Probe only this app's surface until a frame actually exists.
        if (!ready && !checking && frameTimeNanos > nextCheck && viewer.progress >= 1f &&
            holder.surface.isValid) {
            checking = true
            nextCheck = frameTimeNanos + 250_000_000
            PixelCopy.request(this, sample, { result ->
                checking = false
                if (result == PixelCopy.SUCCESS) ready = true
            }, handler)
        }
    }
}
