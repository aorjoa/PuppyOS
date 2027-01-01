package dev.puppyos.home

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import androidx.core.graphics.createBitmap
import android.opengl.Matrix
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.app.NotificationManager
import kotlin.random.Random
import android.os.Build
import android.view.Choreographer
import android.view.Display
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.filament.Camera
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.View
import com.google.android.filament.utils.ModelViewer
import com.google.android.filament.utils.Utils
import java.io.FileInputStream
import java.nio.channels.FileChannel
import kotlin.math.*

internal const val ROOM_REVEAL_MS = 420

/** Owns the native scene for the lifetime of one Android surface view. */
class PuppyScene(context: Context) : SurfaceView(context), Choreographer.FrameCallback {
    private val clock = Choreographer.getInstance()
    private val viewer: ModelViewer
    private val clips: Map<String, Int>
    private val idleClip: Int
    private val sitClip: Int
    private val sitDownClip: Int
    private val settleClip: Int
    private val sleepClip: Int
    private val runClip: Int
    private val audio = context.getSystemService(AudioManager::class.java)
    private val alerts = context.getSystemService(NotificationManager::class.java)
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
    private var lockedSleep = false
    private var wakingFromLock = false
    private var wakeDelay = 0f
    private var wakeStretch = false
    val awaitingUnlock get() = lockedSleep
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
    private var happyClips = IntArray(0)
    private var happyStream = 0
    private var lastHappyNanos = 0L
    private var lastHappyClip = -1
    private var strokeSoundIn = 0f
    var interactive = false
    var watching = false
        set(value) {
            if (value && !field) {
                pool?.stop(stream)
                pool?.stop(happyStream)
                barkCue = false
            }
            field = value
        }
    var sound by mutableStateOf(true)
        private set

    fun enableSound(value: Boolean) {
        sound = value
        if (!value) {
            pool?.stop(stream)
            pool?.stop(happyStream)
        }
        if (value && pool == null) {
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attrs).build().also {
                clip = it.load(context, R.raw.woof, 1)
                happyClips = intArrayOf(
                    it.load(context, R.raw.happy_pant, 1),
                    it.load(context, R.raw.happy_yip, 1),
                    it.load(context, R.raw.happy_chuff, 1)
                )
            }
        }
    }

    private fun canPlaySound(): Boolean {
        return interactive && !watching && hasWindowFocus() && sound && !asleep &&
            !audio.isMusicActive &&
            audio.ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            alerts.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
    }

    private fun woof() {
        if (canPlaySound()) {
            stream = pool?.play(clip, .49f, .49f, 1, 0, 1f) ?: 0
        }
    }

    private fun playHappy(preferVoice: Boolean) {
        if (happyClips.isEmpty() || !canPlaySound()) return
        val now = System.nanoTime()
        if (now - lastHappyNanos < 1_350_000_000L) return
        lastHappyNanos = now
        val candidates = if (preferVoice) intArrayOf(1, 2) else intArrayOf(0, 1, 2)
        val choice = candidates.filter { it != lastHappyClip }.random()
        lastHappyClip = choice
        val rate = Random.nextDouble(.96, 1.05).toFloat()
        happyStream = pool?.play(happyClips[choice], .46f, .46f, 1, 0, rate) ?: 0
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
    private val television = Television(furniture.single { it.label == "TV" })
    private val wallSwitch = WallSwitch(furniture.single { it.label == "Switch" })
    private val wallDisplayHit = WallDisplayHit(furniture.single { it.label == "WallDisplay" })
    private val tvScreenMesh: TvScreenMesh
    private val wallDisplaysMesh: WallDisplaysMesh
    private val walkRippleMesh: WalkRippleMesh
    private val curtainLeft: Int
    private val curtainRight: Int
    private val curtainLeftBase = FloatArray(16)
    private val curtainRightBase = FloatArray(16)
    private val paddleCeiling: Int
    private val paddlePendant: Int
    private val paddleCurtain: Int
    private val ledCeiling: Int
    private val ledPendant: Int
    private val ledCurtain: Int
    private val paddleCeilingBase = FloatArray(16)
    private val paddlePendantBase = FloatArray(16)
    private val paddleCurtainBase = FloatArray(16)
    private val ledCeilingBase = FloatArray(16)
    private val ledPendantBase = FloatArray(16)
    private val ledCurtainBase = FloatArray(16)
    private val roomBounceMat: MaterialInstance
    private val curtainMat: MaterialInstance
    private val pendantBulbMat: MaterialInstance
    private val ceilingBulbMat: MaterialInstance
    private val ledCeilingMat: MaterialInstance
    private val ledPendantMat: MaterialInstance
    private val ledCurtainMat: MaterialInstance
    private val ceilingPointEntity: Int
    private val pendantPointEntity: Int
    private var targetCeilingLight = 1f
    private var targetPendantLight = 1f
    private var targetCurtainOpen = 1f
    private var targetTvGlow = 0f
    private var curCeilingLight = 1f
    private var curPendantLight = 1f
    private var curCurtainOpen = 1f
    private var curTvGlow = 0f
    private var atmosphereDirty = true
    internal var viewingTv = false
    internal var snapTv = false
    private var tvZoom = 0.0
    internal var tvAligned by mutableStateOf(false)
        private set

    internal fun setTvLiveVisible(visible: Boolean) = tvScreenMesh.setVisible(visible)
    internal fun submitTvFrame(image: android.media.Image) = tvScreenMesh.submitFrame(image)
    internal fun submitTvBitmap(bitmap: android.graphics.Bitmap) = tvScreenMesh.submitBitmap(bitmap)
    internal fun setWallGadgets(data: WallGadgetData) = wallDisplaysMesh.updateData(data)

    internal fun setAtmosphere(state: RoomAtmosphere, tvOn: Boolean) {
        val c = if (state.ceilingLight) 1f else 0f
        val p = if (state.pendantLight) 1f else 0f
        val o = state.curtainOpen.coerceIn(0f, 1f)
        val t = if (tvOn) 1f else 0f
        if (targetCeilingLight != c || targetPendantLight != p || targetCurtainOpen != o || targetTvGlow != t) {
            targetCeilingLight = c
            targetPendantLight = p
            targetCurtainOpen = o
            targetTvGlow = t
            atmosphereDirty = true
        }
    }

    internal fun hitTv(x: Float, y: Float): Boolean {
        if (!ready || height == 0 || tvZoom > 0.0) return false
        return television.hit(ball.camera(width.toDouble()/height, curlProgress.toDouble()), x, y, width, height)
    }

    internal fun hitSwitch(x: Float, y: Float): Boolean {
        if (!ready || height == 0 || tvZoom > 0.0) return false
        return wallSwitch.hit(ball.camera(width.toDouble()/height, curlProgress.toDouble()), x, y, width, height)
    }

    internal fun hitWallDisplays(x: Float, y: Float): Boolean {
        if (!ready || height == 0 || tvZoom > 0.0) return false
        return wallDisplayHit.hit(ball.camera(width.toDouble()/height, curlProgress.toDouble()), x, y, width, height)
    }

    private val phone = furniture.single { it.label == "Phone" }
    private val kibble: Int
    private val kibbleMesh: Int
    private val kibblePose = FloatArray(16)
    private var foodLevel = 0f
    private var frameMeal = false
    private val receiver: Int
    private val receiverPose = FloatArray(16)
    internal var ringFrame by mutableStateOf<RingFrame?>(null)
        private set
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
                petHand.clear()
            } else {
                ringFrame = null
                beforeRing?.let { angle = it; ball.view(angle - Fetch.FRONT) }
                beforeRing = null
                viewer.engine.transformManager.setTransform(receiver, receiverPose)
            }
        }

    val feeding get() = pending == "Feed" || animation == "Feed"

    fun hitBowl(x: Float, y: Float) = ready && !ringing && !viewingTv &&
        ball.hitBowl(x, y, width, height, curlProgress.toDouble())

    private fun stepMeal(dt: Double, elapsed: Double) {
        if (!feeding) frameMeal = false
        val follow = frameMeal && !ringing && !ball.flying && !lockedSleep
        if (follow) {
            val viewAngle = .53 + .38*(1-hypot(ball.dog.x, ball.dog.d)/6).coerceIn(.0, 1.0)
            val delta = viewAngle - (angle - Fetch.FRONT)
            angle += atan2(sin(delta), cos(delta)) * (1 - exp(-dt*4))
            ball.view(angle - Fetch.FRONT)
        }
        ball.frameBowl(follow, dt)
        // An interrupted clip or a skipped final frame must also leave the bowl empty.
        val level = when {
            animation == "Feed" -> kibbleRemaining(elapsed)
            pending == "Feed" -> 1f
            else -> 0f
        }
        val next = min(level, foodLevel + dt.toFloat()*3f)
        if (next == foodLevel) return
        if (next == 0f || foodLevel == 0f) {
            viewer.engine.renderableManager.setLayerMask(kibbleMesh, 0xff, if (next == 0f) 0 else 1)
        }
        foodLevel = next
        if (foodLevel == 0f) return
        kibblePose.copyInto(matrix)
        Matrix.scaleM(matrix, 0, 1f, foodLevel, 1f)
        viewer.engine.transformManager.setTransform(kibble, matrix)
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
        val shake = if (ringTime % RING_CYCLE < RING_BURST) sin(44*ringTime) else .0
        matrix[13] += (.088*abs(shake)).toFloat()
        matrix[12] += (.041*shake).toFloat()
        viewer.engine.transformManager.setTransform(receiver, matrix)
    }
    private var lastBallPos: Point? = null
    private var lastBallSpin = Double.NaN
    private var lastDogPos: Point? = null
    private var lastDogHeading = Double.NaN
    private var lastDogFloor = Double.NaN
    private var lastDogSettling = Float.NaN
    private val ballTransform: Int
    private val shadowTransform: Int
    private val petRig: PetRig
    private val petHand: PetHandRig
    internal val touch get() = petRig.response

    internal fun hitPuppySurface(x: Float, y: Float): SurfaceHit? {
        if (!ready || width <= 0 || height <= 0) return null
        val camera = ball.camera(width.toDouble()/height, curlProgress.toDouble())
        return petRig.hitSurface(camera, width, height, x, y, 7f * resources.displayMetrics.density)
    }

    internal fun pressHand(hit: SurfaceHit) {
        petHand.press(hit)
        strokeSoundIn = .22f
    }
    internal fun strokeHand(hit: SurfaceHit?) { petHand.stroke(hit) }
    internal fun patHand() {
        petHand.pat()
        playHappy(preferVoice = true)
    }
    internal fun releaseHand() { petHand.release() }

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
    private var framesOnSurface = 0
    private var surfaceGeneration = 0
    var ready by mutableStateOf(false)
        private set
    /** True only after Filament has rendered live frames onto the current valid Surface. */
    var surfaceReady by mutableStateOf(false)
        private set
    private var asleep = false
    val resting get() = asleep || routine.resting

    fun care(sleep: Boolean, action: Care?, fromTouch: Boolean = false) {
        if (action != null || sleep != asleep) cancelLockSleep()
        val waking = resting && !sleep
        val changed = sleep != asleep
        asleep = sleep
        when {
            changed && sleep -> play("Sleep")
            action == Care.Wake || (waking && action == Care.Pet) -> play("Stretch")
            action == Care.Pet && fromTouch && !ball.flying -> {
                cancelMeal()
                routine.interrupt()
                if (ball.roaming) ball.stopRoaming()
                if (animation != "Idle" && animation != "Sit") perform("Idle")
            }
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
        val view = viewer.view
        // FXAA + packed 32-bit HDR color buffer keeps steady 60+ FPS with zero dynamic
        // render-target reallocations (avoids gfxstream ColorBuffer invalidation on emulators).
        view.antiAliasing = View.AntiAliasing.FXAA
        view.multiSampleAntiAliasingOptions = View.MultiSampleAntiAliasingOptions().apply {
            enabled = false
        }
        view.renderQuality = View.RenderQuality().apply {
            hdrColorBuffer = View.QualityLevel.MEDIUM
        }
        // Disable unused full-screen passes; the room uses pre-baked indirect lighting.
        view.ambientOcclusionOptions = View.AmbientOcclusionOptions().apply { enabled = false }
        view.bloomOptions = View.BloomOptions().apply { enabled = false }
        view.fogOptions = View.FogOptions().apply { enabled = false }
        view.screenSpaceReflectionsOptions = View.ScreenSpaceReflectionsOptions().apply { enabled = false }
        view.dithering = View.Dithering.NONE
        view.setShadowType(View.ShadowType.PCF)
        val display = context.getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)
        val peakHz = display?.supportedModes?.maxOfOrNull { it.refreshRate } ?: display?.refreshRate ?: 60f
        holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) {
                invalidateFrame()
                if (peakHz > 61f) requestHighRefreshRate(h.surface, peakHz)
            }
            override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (peakHz > 61f) requestHighRefreshRate(h.surface, peakHz)
            }
            override fun surfaceDestroyed(h: SurfaceHolder) {
                invalidateFrame()
            }
        })
        val light = engine.lightManager
        val sun = light.getInstance(viewer.light)
        light.setDirection(sun, .72f, -.90f, -.32f)
        light.setColor(sun, 1f, .937f, .837f)
        light.setIntensity(sun, 73_000f)
        viewer.scene.indirectLight = IndirectLight.Builder()
            .irradiance(1, floatArrayOf(1f, .982f, .981f))
            .intensity(20_500f).build(engine)
        ceilingPointEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.POINT)
            .color(1f, .95f, .86f)
            .intensity(0f)
            .position(0f, 8.2f, 0f)
            .falloff(26f)
            .build(engine, ceilingPointEntity)
        viewer.scene.addEntity(ceilingPointEntity)
        val pendantPos = Fetch.pendant
        pendantPointEntity = EntityManager.get().create()
        LightManager.Builder(LightManager.Type.POINT)
            .color(1f, .83f, .56f)
            .intensity(0f)
            .position(pendantPos.x.toFloat(), (pendantPos.h - .09).toFloat(), (-pendantPos.d).toFloat())
            .falloff(18f)
            .build(engine, pendantPointEntity)
        viewer.scene.addEntity(pendantPointEntity)
        context.assets.openFd("puppy.glb").use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use { channel ->
                viewer.loadModelGlb(channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length))
            }
        }
        val asset = requireNotNull(viewer.asset)
        val tm = engine.transformManager
        petRig = PetRig(tm) { tm.getInstance(asset.getFirstEntityByName(it)) }
        dogTransform = tm.getInstance(asset.getFirstEntityByName("Puppy"))
        val kibbleEntity = asset.getFirstEntityByName("Kibble")
        kibble = tm.getInstance(kibbleEntity)
        tm.getTransform(kibble, kibblePose)
        receiver = tm.getInstance(asset.getFirstEntityByName("Receiver"))
        tm.getTransform(receiver, receiverPose)
        curtainLeft = tm.getInstance(asset.getFirstEntityByName("Curtain left"))
        curtainRight = tm.getInstance(asset.getFirstEntityByName("Curtain right"))
        tm.getTransform(curtainLeft, curtainLeftBase)
        tm.getTransform(curtainRight, curtainRightBase)
        paddleCeiling = tm.getInstance(asset.getFirstEntityByName("Switch paddle ceiling"))
        paddlePendant = tm.getInstance(asset.getFirstEntityByName("Switch paddle pendant"))
        paddleCurtain = tm.getInstance(asset.getFirstEntityByName("Switch paddle curtain"))
        ledCeiling = tm.getInstance(asset.getFirstEntityByName("Switch led ceiling"))
        ledPendant = tm.getInstance(asset.getFirstEntityByName("Switch led pendant"))
        ledCurtain = tm.getInstance(asset.getFirstEntityByName("Switch led curtain"))
        tm.getTransform(paddleCeiling, paddleCeilingBase)
        tm.getTransform(paddlePendant, paddlePendantBase)
        tm.getTransform(paddleCurtain, paddleCurtainBase)
        tm.getTransform(ledCeiling, ledCeilingBase)
        tm.getTransform(ledPendant, ledPendantBase)
        tm.getTransform(ledCurtain, ledCurtainBase)
        dogShadow = tm.getInstance(asset.getFirstEntityByName("DogShadow"))
        headTransform = tm.getInstance(asset.getFirstEntityByName("Head"))
        ballTransform = tm.getInstance(asset.getFirstEntityByName("FetchBall"))
        shadowTransform = tm.getInstance(asset.getFirstEntityByName("BallShadow"))
        val rm = engine.renderableManager
        kibbleMesh = rm.getInstance(kibbleEntity)
        rm.setLayerMask(kibbleMesh, 0xff, 0)
        // The skinned mesh and its animated joint are both named "Tongue".
        tongueMesh = rm.getInstance(asset.renderableEntities.single { asset.getName(it) == "Tongue" })
        val handMeshes = asset.renderableEntities
            .filter { asset.getName(it) in setOf("PetHandMesh", "PetHandFade", "PetHandNails") }
            .map { rm.getInstance(it) }
            .toIntArray()
        petHand = PetHandRig(tm, rm, petRig, { tm.getInstance(asset.getFirstEntityByName(it)) }, handMeshes)
        val staticRoom = setOf(
            "Plaster and ceiling", "Oak floor", "Oval rug", "Rug shadow",
            "Window frame", "Garden window", "Library", "Media console", "Television", "TV glass",
            "Reading corner", "Pendant bulb", "Ceiling light", "Ceiling bulb",
            "Wall switch", "Switch paddle ceiling", "Switch paddle pendant", "Switch paddle curtain",
            "Switch led ceiling", "Switch led pendant", "Switch led curtain", "Wall displays",
            "Honey oak sofa", "Sideboard 1", "Sideboard -1",
            "Rubber trees", "Curtain rod", "Inlaid sunset", "Desk phone", "Receiver", "Food bowl", "Kibble"
        )
        val shadowCasters = setOf(
            "Standing dog", "Round head", "Drop ear", "Plumed curl", "FetchBall",
            "PetHandMesh", "PetHandNails"
        )
        val unlitNoShadow = setOf(
            "BallShadow", "Rug shadow", "DogShadow",
            "Plaster and ceiling", "Window frame", "Garden window", "Library", "Media console",
            "Television", "TV glass", "Reading corner", "Pendant bulb", "Ceiling light", "Ceiling bulb",
            "Wall switch", "Switch paddle ceiling", "Switch paddle pendant", "Switch paddle curtain",
            "Switch led ceiling", "Switch led pendant", "Switch led curtain", "Wall displays",
            "Honey oak sofa", "Sideboard 1", "Sideboard -1", "Rubber trees",
            "Curtain rod", "Curtain left", "Curtain right",
            "Inlaid sunset", "Desk phone", "Receiver", "Food bowl", "Kibble"
        )
        for (entity in asset.renderableEntities) {
            val handle = rm.getInstance(entity)
            val name = asset.getName(entity)
            rm.setCastShadows(handle, name in shadowCasters)
            rm.setReceiveShadows(handle, name !in unlitNoShadow)
            // Keep frustum culling enabled on static room geometry (culls ~100k offscreen tris),
            // and only disable culling for skinned/moving parts that leave bind-pose bounds.
            rm.setCulling(handle, name in staticRoom && name != "Receiver")
        }
        fun materialOf(entityName: String): MaterialInstance {
            val e = asset.renderableEntities.single { asset.getName(it) == entityName }
            return rm.getMaterialInstanceAt(rm.getInstance(e), 0)
        }
        roomBounceMat = materialOf("Plaster and ceiling")
        curtainMat = materialOf("Curtain left")
        pendantBulbMat = materialOf("Pendant bulb")
        ceilingBulbMat = materialOf("Ceiling bulb")
        ledCeilingMat = materialOf("Switch led ceiling")
        ledPendantMat = materialOf("Switch led pendant")
        ledCurtainMat = materialOf("Switch led curtain")
        val tvGlassMat = materialOf("TV glass")
        tvScreenMesh = TvScreenMesh(engine, viewer.scene, tvGlassMat)
        wallDisplaysMesh = WallDisplaysMesh(engine, viewer.scene, tvGlassMat)
        val rippleProtoEntity = asset.renderableEntities.single { asset.getName(it) == "WalkRippleProto" }
        val rippleProtoInst = rm.getInstance(rippleProtoEntity)
        val rippleProtoMat = rm.getMaterialInstanceAt(rippleProtoInst, 0)
        rm.setLayerMask(rippleProtoInst, 0xff, 0)
        walkRippleMesh = WalkRippleMesh(engine, viewer.scene, rippleProtoMat)
        applyAtmosphere()
        val animator = requireNotNull(viewer.animator)
        clips = (0 until animator.animationCount).associateBy(animator::getAnimationName)
        idleClip = clips.getValue("Idle")
        sitClip = clips.getValue("Sit")
        sitDownClip = clips.getValue("SitDown")
        settleClip = clips.getValue("Settle")
        sleepClip = clips.getValue("Sleep")
        runClip = clips.getValue("Run")
        sitDuration = animator.getAnimationDuration(sitDownClip)
        settleDuration = animator.getAnimationDuration(settleClip)
    }

    private fun invalidateFrame() {
        surfaceGeneration++
        surfaceReady = false
        framesOnSurface = 0
        checking = false
        nextCheck = 0L
    }

    private fun requestHighRefreshRate(surface: Surface, hz: Float) {
        if (!surface.isValid) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            surface.setFrameRate(
                hz,
                Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                Surface.CHANGE_FRAME_RATE_ALWAYS
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            surface.setFrameRate(hz, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        }
    }

    fun show(visible: Boolean) {
        if (running == visible) return
        running = visible
        previousFrame = 0L
        if (!visible) {
            pool?.stop(stream)
            pool?.stop(happyStream)
            barkCue = false
            petHand.clear()
        }
        if (visible) clock.postFrameCallback(this) else clock.removeFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        show(false)
        tvScreenMesh.destroy()
        wallDisplaysMesh.destroy()
        walkRippleMesh.destroy()
        viewer.scene.removeEntity(ceilingPointEntity)
        viewer.scene.removeEntity(pendantPointEntity)
        EntityManager.get().destroy(ceilingPointEntity)
        EntityManager.get().destroy(pendantPointEntity)
        pool?.release()
        pool = null
        super.onDetachedFromWindow() // ModelViewer's detach listener releases its engine.
    }

    private fun stepAtmosphere(dt: Double) {
        val lightEase = (1.0 - exp(-dt * 8.5)).toFloat()
        val curtainEase = (1.0 - exp(-dt * 4.5)).toFloat()
        fun approach(cur: Float, target: Float, ease: Float): Float =
            if (abs(target - cur) < .0015f) target else cur + (target - cur) * ease
        val nc = approach(curCeilingLight, targetCeilingLight, lightEase)
        val np = approach(curPendantLight, targetPendantLight, lightEase)
        val no = approach(curCurtainOpen, targetCurtainOpen, curtainEase)
        val nt = approach(curTvGlow, targetTvGlow, lightEase)
        if (atmosphereDirty || nc != curCeilingLight || np != curPendantLight ||
            no != curCurtainOpen || nt != curTvGlow) {
            curCeilingLight = nc
            curPendantLight = np
            curCurtainOpen = no
            curTvGlow = nt
            atmosphereDirty = false
            applyAtmosphere()
        }
    }

    private fun setColorFactor(mat: MaterialInstance, r: Float, g: Float, b: Float) {
        if (mat.material.hasParameter("baseColorFactor")) {
            mat.setParameter("baseColorFactor", r, g, b, 1f)
        }
    }

    private fun applyAtmosphere() {
        val day = curCurtainOpen
        val ceil = curCeilingLight
        val lamp = curPendantLight
        val tv = curTvGlow
        val tm = viewer.engine.transformManager

        // 1. Glide both linen curtains smoothly across the garden window while relaxing pleat depth.
        val closed = 1f - day
        val scaleX = 1f + 1.04f * closed
        val scaleDepth = 1f - .36f * closed
        curtainLeftBase.copyInto(matrix)
        Matrix.scaleM(matrix, 0, scaleX, 1f, scaleDepth)
        tm.setTransform(curtainLeft, matrix)
        curtainRightBase.copyInto(matrix)
        Matrix.scaleM(matrix, 0, scaleX, 1f, scaleDepth)
        tm.setTransform(curtainRight, matrix)

        // 2. Rock the 3 tactile wall switch paddles & tint their status indicator LEDs.
        fun tiltSwitch(paddle: Int, paddleBase: FloatArray, led: Int, ledBase: FloatArray, on: Float) {
            val deg = -5.5f + 11f * on
            paddleBase.copyInto(matrix)
            Matrix.rotateM(matrix, 0, deg, 0f, 0f, 1f)
            tm.setTransform(paddle, matrix)
            ledBase.copyInto(matrix)
            Matrix.rotateM(matrix, 0, deg, 0f, 0f, 1f)
            tm.setTransform(led, matrix)
        }
        tiltSwitch(paddleCeiling, paddleCeilingBase, ledCeiling, ledCeilingBase, ceil)
        tiltSwitch(paddlePendant, paddlePendantBase, ledPendant, ledPendantBase, lamp)
        tiltSwitch(paddleCurtain, paddleCurtainBase, ledCurtain, ledCurtainBase, day)

        fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
        setColorFactor(ledCeilingMat, lerp(.12f, 1f, ceil), lerp(.13f, .64f, ceil), lerp(.16f, .08f, ceil))
        setColorFactor(ledPendantMat, lerp(.12f, 1f, lamp), lerp(.13f, .44f, lamp), lerp(.16f, .08f, lamp))
        setColorFactor(ledCurtainMat, lerp(.12f, .06f, day), lerp(.13f, .86f, day), lerp(.16f, .72f, day))

        // 3. Ceiling fixture and reading pendant bulb glow.
        setColorFactor(ceilingBulbMat, lerp(.16f, 1f, ceil), lerp(.16f, 1f, ceil), lerp(.17f, 1f, ceil))
        setColorFactor(pendantBulbMat, lerp(.14f, 1f, lamp), lerp(.13f, 1f, lamp), lerp(.14f, 1f, lamp))

        // 4. Baked room walls & furnishings tint + backlit linen curtains.
        val dimFactor = 1f - .70f * max(day, ceil)
        val roomR = (.18f + .46f * day + .48f * ceil + .26f * lamp + .04f * tv * dimFactor).coerceIn(.16f, 1f)
        val roomG = (.20f + .47f * day + .44f * ceil + .20f * lamp + .05f * tv * dimFactor).coerceIn(.18f, 1f)
        val roomB = (.26f + .49f * day + .36f * ceil + .12f * lamp + .08f * tv * dimFactor).coerceIn(.22f, 1f)
        setColorFactor(roomBounceMat, roomR, roomG, roomB)

        val backlight = .16f * (1f - .45f * day)
        setColorFactor(
            curtainMat,
            (roomR + backlight).coerceAtMost(1f),
            (roomG + backlight * .92f).coerceAtMost(1f),
            (roomB + backlight * .76f).coerceAtMost(1f)
        )

        // 5. Dynamic Filament lights (puppy, oak floor, rug, fetch ball, petting hand).
        val lm = viewer.engine.lightManager
        val sun = lm.getInstance(viewer.light)
        val warmth = max(day, max(ceil, lamp))
        lm.setColor(sun, lerp(.76f, 1f, warmth), lerp(.82f, .937f, warmth), lerp(1f, .837f, warmth))
        lm.setIntensity(sun, 2_500f + 56_000f * day + 14_500f * ceil)
        viewer.scene.indirectLight?.setIntensity(
            3_800f + 9_500f * day + 5_200f * ceil + 2_000f * lamp + 1_100f * tv * dimFactor
        )
        lm.setIntensity(lm.getInstance(ceilingPointEntity), 52_000f * ceil * (1f - .55f * day))
        lm.setIntensity(lm.getInstance(pendantPointEntity), 42_000f * lamp * (1f - .45f * day))
        wallDisplaysMesh.setAmbientBrightness(max(day, max(ceil, lamp * .6f)))
    }

    fun orbit(fraction: Float) {
        frameMeal = false
        routine.deferRun()
        angle = (angle - fraction * PI) % (2 * PI)
        ball.view(angle - Fetch.FRONT)
    }

    /** Hold the puppy curled up asleep on the rug behind the lock screen, ready to rise on unlock. */
    fun prepareWakeFromLock() {
        // A short screen-off cycle can retain the old standing frame.
        invalidateFrame()
        if (ball.flying || ringing) return
        ball.cancel()
        ball.resetToRug()
        angle = Fetch.FRONT
        ball.view(.0)
        petHand.clear()
        routine.interrupt()
        lockedSleep = !asleep
        wakingFromLock = false
        wakeDelay = 0f
        wakeStretch = false
        lowering = 0f
        seatedTime = 0f
        settling = settleDuration
        restTime = 0f
        pending = null
        previous = null
        animation = if (asleep) "Sleep" else "Idle"
    }

    /** Gently wake the puppy from her lock-screen nap, uncurling onto her paws and optionally stretching. */
    fun wakeFromLock(stretch: Boolean) {
        if (!lockedSleep && !wakingFromLock) {
            if (stretch && !asleep && !resting && !sitting && !ball.flying && !ball.roaming) play("Stretch")
            return
        }
        lockedSleep = false
        wakingFromLock = true
        wakeDelay = ROOM_REVEAL_MS / 1000f
        wakeStretch = stretch
        animation = "Idle"
        previous = null
        routine.interrupt()
    }

    /** Clear lock-screen sleep state without waking (e.g. if the puppy is in a real scheduled nap). */
    fun cancelLockSleep() {
        lockedSleep = false
        wakingFromLock = false
        wakeDelay = 0f
        wakeStretch = false
    }

    private fun cancelMeal() {
        if (pending == "Feed") pending = null
        if (animation == "Feed") perform("Idle")
    }

    fun front() {
        cancelMeal()
        angle = Fetch.FRONT
        ball.view(.0)
        if (ball.held) petHand.releaseBall()
        ball.cancel()
        if (ball.dog != Point(.0, .0, .0)) ball.recall()
    }

    fun walkTo(x: Float, y: Float): Boolean {
        if (!ready || width <= 0 || height <= 0 || asleep || resting || ringing) return false
        cancelLockSleep()
        if (!ball.walkToScreen(x, y, width, height, curlProgress.toDouble())) return false
        cancelMeal()
        ball.currentTargetWorld?.let { walkRippleMesh.trigger(it) }
        routine.interrupt()
        if (animation != "Idle") perform("Idle")
        return true
    }

    fun pickBall(x: Float, y: Float): Boolean {
        if (!ready || !ball.hit(x, y, width, height, 32f * resources.displayMetrics.density, curlProgress.toDouble())) return false
        cancelLockSleep()
        cancelMeal()
        ball.recall()
        ball.hold(.0, .0)
        petHand.grabBall(ball.position.rotated(Fetch.FRONT))
        return true
    }

    fun dragBall(dx: Double, lift: Double) {
        if (ball.held) ball.hold(dx, lift)
    }

    fun cancelDrag() {
        if (ball.held) {
            ball.cancel()
            petHand.releaseBall()
        }
    }

    fun throwBall(dx: Double, lift: Double, seconds: Double): Boolean {
        if (!ball.held) return false
        ball.toss(dx, lift, seconds)
        petHand.throwBall(
            ball.position.rotated(Fetch.FRONT),
            ball.throwVelocity.rotated(Fetch.FRONT),
            ball.launching
        )
        return true
    }

    private fun moveBall() {
        val raw = ball.position
        val spin = ball.spin
        if (raw == lastBallPos && spin == lastBallSpin) return
        lastBallPos = raw
        lastBallSpin = spin
        val p = raw.rotated(Fetch.FRONT)
        val tm = viewer.engine.transformManager
        Matrix.setIdentityM(matrix, 0)
        Matrix.translateM(matrix, 0, p.x.toFloat(), p.h.toFloat(), -p.d.toFloat())
        Matrix.rotateM(matrix, 0, -22f, 0f, 0f, 1f)
        Matrix.rotateM(matrix, 0, -28f, 1f, 0f, 0f)
        Matrix.rotateM(matrix, 0, Math.toDegrees(spin).toFloat(), 1f, 0f, 0f)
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
        val rawDog = ball.dog
        val rawHeading = ball.heading
        val rawFloor = ball.dogFloor
        if (rawDog != lastDogPos || rawHeading != lastDogHeading ||
            rawFloor != lastDogFloor || settling != lastDogSettling) {
            lastDogPos = rawDog
            lastDogHeading = rawHeading
            lastDogFloor = rawFloor
            lastDogSettling = settling
            val dog = rawDog.rotated(Fetch.FRONT)
            val bearing = Math.toDegrees(rawHeading + Fetch.FRONT).toFloat()
            val h = rawFloor.toFloat()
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
        }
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
        cancelLockSleep()
        routine.interrupt()
        val name = if (request == "Stand") "Idle" else request
        if (name != "Feed") cancelMeal()
        if (name == "Feed") {
            frameMeal = true
            cancelDrag()
        }
        val needsRug = name == "Sleep"
        if (name != "Play" && (ball.flying || (ball.roaming && name != "Run") || (needsRug && ball.dog != Point(.0, .0, .0)))) {
            if (needsRug || ball.flying) ball.recall() else ball.stopRoaming()
            if (ball.roaming || ball.flying) {
                pending = name
                return
            }
        }
        pending = null
        perform(name)
    }

    private fun perform(name: String) {
        if (name == "Feed" && !ball.atBowl) {
            if (animation != "Idle") perform("Idle")
            pending = name
            if (settling == 0f) ball.approachBowl()
            return
        }
        if (name == "Run") {
            if (animation == "Sleep" || animation == "Sit") perform("Idle")
            ball.roam()
            ball.currentTargetWorld?.let { walkRippleMesh.trigger(it) }
            return
        }
        barkCue = name == "Bark"
        if (!barkCue && stream != 0) {
            pool?.stop(stream)
            stream = 0
        }
        val now = System.nanoTime()
        if (name == "Play") {
            if (!ball.flying && !ball.held) {
                ball.toss()
                petHand.throwBall(
                    ball.position.rotated(Fetch.FRONT),
                    ball.throwVelocity.rotated(Fetch.FRONT),
                    ball.launching
                )
            }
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
        val dt = if (previousFrame == 0L) .0 else (frameTimeNanos - previousFrame) / 1e9
        previousFrame = frameTimeNanos
        if (start == 0L || !ready) start = frameTimeNanos
        val animator = viewer.animator!!
        val tick = dt.coerceIn(.0,.12)
        if (ringing) ring(tick)
        ball.step(tick)
        val still = !ball.flying && !ball.roaming && !ball.held
        val elapsed = (frameTimeNanos-start)/1e9
        if (still && pending != null && (pending != "Feed" || settling == 0f)) {
            val request = requireNotNull(pending)
            pending = null
            perform(request)
        } else if (still && animation=="Play") {
            perform(if (asleep) "Sleep" else "Idle")
        } else if (still && animation!="Sleep" && animation!="Idle" && animation!="Sit" &&
            elapsed >= animator.getAnimationDuration(clips.getValue(animation))) {
            if (animation == "Feed") ball.finishMeal()
            perform(if (asleep) "Sleep" else "Idle")
        } else if (ready && interactive && still && !touch.touching && !asleep && !lockedSleep && !wakingFromLock && animation!="Sit" && hasWindowFocus()) {
            routine.next(tick, animation=="Idle")?.let { perform(it) }
        }
        if (barkCue && frameTimeNanos-start >= 300_000_000L) {
            barkCue = false
            if (frameTimeNanos-start < 500_000_000L) woof()
        }
        if (touch.touching && !asleep && !ringing) {
            strokeSoundIn -= tick.toFloat()
            if (strokeSoundIn <= 0f) {
                playHappy(preferVoice = false)
                strokeSoundIn = Random.nextDouble(2.1, 3.0).toFloat()
            }
        }
        val lyingDown = animation == "Sleep" || lockedSleep || wakeDelay > 0f
        if (wakeDelay > 0f && surfaceReady) wakeDelay = (wakeDelay - tick.toFloat()).coerceAtLeast(0f)
        val wakeProgress = (settling / settleDuration).coerceIn(0f, 1f)
        val riseSpeed = when {
            animation == "Play" -> 4.9f
            // Ease organically out of sleep: stir slowly while lifting head/opening eyes,
            // rise steadily onto paws, then finish turning smoothly into a stretch.
            wakingFromLock -> .65f + .75f * (1f - wakeProgress) * (1f - wakeProgress)
            else -> 1.85f
        }
        val amount = tick.toFloat() * (if (lyingDown) 1f else -riseSpeed)
        val wasDown = settling == settleDuration
        settling = (settling + amount).coerceIn(0f, settleDuration)
        if (wakingFromLock && wakeStretch && settling < .30f && !lyingDown) {
            wakeStretch = false
            start = frameTimeNanos
            previous = null
            animation = "Stretch"
        }
        if (settling == 0f) wakingFromLock = false
        // Start at the exhale shared by the last Settle and first Sleep frames.
        // Preserve the current chest expansion as the head starts to lift.
        if (settling == settleDuration) {
            // The wallpaper is the exhale at t=0. Breathe from that same
            // pose once the new surface is visible, regardless of load time.
            restTime = if (wasDown && !lockedSleep && surfaceReady) {
                (restTime + tick.toFloat()) % animator.getAnimationDuration(sleepClip)
            } else 0f
            animator.applyAnimation(sleepClip, restTime)
        } else if (settling > 0f) {
            animator.applyAnimation(settleClip, settling)
            val lift = (settleDuration - settling) / .42f
            if (restTime > 0f && lift < 1f) {
                animator.applyCrossFade(sleepClip, restTime, lift*lift*(3f-2f*lift))
            } else if (!lyingDown && animation != "Sit" && settling < .30f) {
                animator.applyCrossFade(clips.getValue(animation), time(frameTimeNanos), settling/.30f)
            }
        } else if (animation == "Sit" || lowering > 0f) {
            val seated = lowering == sitDuration
            val speed = if (animation == "Sit") 1f else if (ball.roaming) -3f else -1.25f
            lowering = (lowering + tick.toFloat()*speed).coerceIn(0f, sitDuration)
            if (lowering < sitDuration) {
                animator.applyAnimation(sitDownClip, lowering)
                if (lowering == 0f) {
                    start = frameTimeNanos
                    previous = null
                }
            } else {
                if (seated) seatedTime = (seatedTime + tick.toFloat()) % animator.getAnimationDuration(sitClip)
                animator.applyAnimation(sitClip, seatedTime)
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
            animator.applyCrossFade(runClip, (ball.stride*.5).toFloat(), (1-ball.running).toFloat())
        }
        stepMeal(tick, (frameTimeNanos-start)/1e9)
        moveBall()
        moveDog(dt)
        stepAtmosphere(tick)
        petRig.animate(tick.toFloat(), still && settling == 0f && !asleep && !ringing)
        val viewport = viewer.view.viewport
        val hasViewport = viewport.width > 0 && viewport.height > 0
        val ratio = if (hasViewport) viewport.width.toDouble() / viewport.height else 1.0
        tvZoom = when {
            ringing || lockedSleep -> 0.0
            viewingTv && snapTv -> 1.0
            viewingTv -> (tvZoom + tick / .42).coerceAtMost(1.0)
            else -> (tvZoom - tick / .36).coerceAtLeast(0.0)
        }
        val aligned = viewingTv && tvZoom >= .999
        if (tvAligned != aligned) tvAligned = aligned
        val camera = television.camera(ball.camera(ratio, curlProgress.toDouble()), ratio, tvZoom)
        if (hasViewport) {
            petHand.update(
                tick.toFloat(),
                camera,
                ball.position.rotated(Fetch.FRONT),
                ball.held,
                ball.launching
            )
        }
        animator.updateBoneMatrices()
        if (!hasViewport) return
        val (eye, target, tanHalfFov) = camera
        if (ringing && ready) {
            ringFrame = camera.projectPhone(phone, viewport.width, viewport.height)?.let {
                RingFrame(it, (ringTime % RING_CYCLE).toFloat())
            }
        }
        walkRippleMesh.stepAndUpload(
            dt = tick.toFloat(),
            liveTarget = ball.currentTargetWorld,
            dog = ball.dog,
            camera = camera,
            suppress = viewingTv || ringing || lockedSleep
        )
        val fov = 2 * Math.toDegrees(atan(tanHalfFov))
        viewer.camera.setProjection(fov, ratio, .08, 56.0, Camera.Fov.VERTICAL)
        viewer.camera.lookAt(eye.x, eye.h, -eye.d, target.x, target.h, -target.d, 0.0, 1.0, 0.0)
        tvScreenMesh.uploadIfDirty()
        wallDisplaysMesh.updateIfNeeded()
        viewer.render(frameTimeNanos)
        framesOnSurface++
        // PixelCopy can succeed for an empty black swapchain buffer. Sample
        // several points and ignore copies from a previous Surface or lock cycle.
        if (!surfaceReady && !checking && framesOnSurface >= 2 && frameTimeNanos > nextCheck &&
            viewer.progress >= 1f && holder.surface.isValid) {
            checking = true
            nextCheck = frameTimeNanos + 40_000_000L
            val generation = surfaceGeneration
            val sample = createBitmap(4, 4)
            PixelCopy.request(this, sample, { result ->
                if (generation != surfaceGeneration) return@request
                checking = false
                if (result != PixelCopy.SUCCESS || !holder.surface.isValid) return@request
                val hasLight = (0 until sample.height).any { y ->
                    (0 until sample.width).any { x -> sample.getColor(x, y).luminance() > .01f }
                }
                if (!hasLight) return@request
                ready = true
                surfaceReady = true
            }, handler)
        }
    }
}
