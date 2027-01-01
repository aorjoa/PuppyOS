package dev.puppyos.home

import android.app.ActivityOptions
import android.app.PendingIntent
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.CompanionDeviceManager
import android.companion.virtual.VirtualDeviceManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.Surface
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import java.lang.reflect.Proxy
import java.util.concurrent.Executor
import java.util.function.IntConsumer

internal object TvLoginDetector {
    private val loginPackages = setOf(
        "com.google.android.gsf.login",
        "com.android.vending",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller"
    )
    private val loginKeywords = listOf(
        "minutemaid",
        "signin",
        "sign_in",
        "login",
        "addaccount",
        "accountintro",
        "accountpicker",
        "accountlinking",
        "auth",
        "oauth",
        "credential",
        "passkey",
        "fido",
        "consent",
        "reauth",
        "upgrade",
        "newversion",
        "appupdate",
        "forceupdate",
        "updateavailable"
    )

    fun isLoginComponent(packageName: String?, className: String?): Boolean {
        val pkg = packageName?.lowercase().orEmpty()
        val cls = className?.lowercase().orEmpty()
        if (pkg.isEmpty() && cls.isEmpty()) return false
        if (pkg in loginPackages) return true
        if (pkg == "com.google.android.gms") {
            return loginKeywords.any { it in cls }
        }
        return loginKeywords.any { it in cls }
    }

    fun isLoginActivity(component: ComponentName?): Boolean =
        component != null && isLoginComponent(component.packageName, component.className)

    fun isLoginUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase()
        return lower.startsWith("https://accounts.google.com/") ||
            lower.startsWith("https://accounts.youtube.com/") ||
            "/servicelogin" in lower ||
            "/signin" in lower
    }
}

internal object TvAppSupport {
    private const val PERM_APP_STREAMING = "android.permission.REQUEST_COMPANION_PROFILE_APP_STREAMING"

    val youtubePackages = listOf(
        "com.google.android.youtube",
        "org.schabi.newpipe",
        "com.github.libretube",
        "app.revanced.android.youtube",
        "com.vanced.android.youtube",
        "com.google.android.apps.youtube.kids"
    )

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun isAvailable(context: Context): Boolean {
        if (!systemEdition || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        return context.checkSelfPermission(PERM_APP_STREAMING) == PackageManager.PERMISSION_GRANTED
    }

    fun installedYouTubeApp(pm: PackageManager): ComponentName? {
        for (pkg in youtubePackages) {
            val launch = pm.getLaunchIntentForPackage(pkg) ?: continue
            launch.component?.let { return it }
        }
        return null
    }
}

/**
 * Hosts a real Android application inside the living room TV glass using Android 16's
 * privileged VirtualDeviceManager app-streaming stack (VirtualDisplay + VirtualTouchscreen + VirtualDpad).
 */
internal class TvVirtualDisplayHost(
    private val context: Context,
    private val onDisplayEmpty: () -> Unit,
    private val onError: (String) -> Unit,
    private val onLoginScreenChanged: (Boolean) -> Unit = {}
) {
    private val tag = "PuppyTvDisplay"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val mainExecutor: Executor = context.mainExecutor
    private var virtualDevice: Any? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var virtualTouchscreen: Any? = null
    private var virtualDpad: Any? = null
    private var surface: Surface? = null
    private var ownsSurface = false
    private var imageReader: ImageReader? = null
    private var frameThread: HandlerThread? = null
    private var displayWidth = TvScreenMesh.WIDTH
    private var displayHeight = TvScreenMesh.HEIGHT
    private var displayDpi = TvScreenMesh.DPI
    private var pendingIntent: Intent? = null
    private var requestCode = 100
    private var starting = false
    private var released = false
    private var hasLaunched = false
    private var topActivityCount = 0
    private val emptyRunnable = Runnable {
        if (!released && hasLaunched) onDisplayEmpty()
    }
    private val activePointers = mutableMapOf<Int, Pair<Float, Float>>()

    val isReady: Boolean get() = virtualDisplay != null && virtualDevice != null

    fun attachSurface(newSurface: Surface, width: Int, height: Int, dpi: Int) {
        if (released) {
            newSurface.release()
            return
        }
        val w = width.coerceAtLeast(320)
        val h = height.coerceAtLeast(240)
        val d = dpi.coerceIn(100, 480)
        val oldSurface = surface
        val oldOwned = ownsSurface
        val oldReader = imageReader
        imageReader = null
        surface = newSurface
        ownsSurface = true
        if (virtualDisplay != null) {
            if (w != displayWidth || h != displayHeight || d != displayDpi) {
                resize(w, h, d, force = true)
            }
            virtualDisplay?.surface = newSurface
        } else {
            displayWidth = w
            displayHeight = h
            displayDpi = d
            ensureStarted()
        }
        oldReader?.setOnImageAvailableListener(null, null)
        oldReader?.close()
        if (oldOwned && oldSurface != null && oldSurface !== newSurface) oldSurface.release()
    }

    /** Routes VirtualDisplay output into a background ImageReader for live 3D TV rendering in the room. */
    fun attachImageReader(width: Int, height: Int, dpi: Int, onFrame: (Image) -> Unit) {
        if (released) return
        val w = width.coerceAtLeast(320)
        val h = height.coerceAtLeast(240)
        val d = dpi.coerceIn(100, 480)
        if (imageReader != null && displayWidth == w && displayHeight == h && displayDpi == d) return
        val thread = frameThread ?: HandlerThread("PuppyTvFrames").also { it.start(); frameThread = it }
        val handler = Handler(thread.looper)
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        reader.setOnImageAvailableListener({ r ->
            if (released) return@setOnImageAvailableListener
            val img = try { r.acquireLatestImage() } catch (_: Throwable) { null } ?: return@setOnImageAvailableListener
            try {
                onFrame(img)
            } finally {
                img.close()
            }
        }, handler)
        val oldSurface = surface
        val oldOwned = ownsSurface
        val oldReader = imageReader
        imageReader = reader
        surface = reader.surface
        ownsSurface = false
        if (virtualDisplay != null) {
            if (w != displayWidth || h != displayHeight || d != displayDpi) {
                resize(w, h, d, force = true)
            }
            virtualDisplay?.surface = reader.surface
        } else {
            displayWidth = w
            displayHeight = h
            displayDpi = d
            ensureStarted()
        }
        oldReader?.setOnImageAvailableListener(null, null)
        oldReader?.close()
        if (oldOwned && oldSurface != null) oldSurface.release()
    }

    fun detachSurface(target: Surface? = null) {
        if (target != null && surface !== target) return
        virtualDisplay?.surface = null
        if (ownsSurface) surface?.release()
        surface = null
        ownsSurface = false
    }

    fun resize(width: Int, height: Int, dpi: Int, force: Boolean = false) {
        val w = width.coerceAtLeast(320)
        val h = height.coerceAtLeast(240)
        val d = dpi.coerceIn(100, 480)
        if (!force && w == displayWidth && h == displayHeight && d == displayDpi && virtualTouchscreen != null) return
        displayWidth = w
        displayHeight = h
        displayDpi = d
        val vd = virtualDevice ?: return
        val display = virtualDisplay ?: return
        try {
            cancelTouch()
            display.resize(w, h, d)
            recreateTouchscreen(vd, display.display.displayId, w, h)
        } catch (t: Throwable) {
            Log.w(tag, "Failed to resize virtual display", t)
        }
    }

    fun launch(intent: Intent) {
        if (released) return
        val launchIntent = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        pendingIntent = launchIntent
        val vd = virtualDevice
        val display = virtualDisplay
        if (vd != null && display != null) {
            launchNow(vd, display.display.displayId, launchIntent)
        } else {
            ensureStarted()
        }
    }

    fun forwardTouch(event: MotionEvent, viewWidth: Int, viewHeight: Int): Boolean {
        val ts = virtualTouchscreen ?: return false
        if (viewWidth <= 0 || viewHeight <= 0) return false
        val sx = displayWidth.toFloat() / viewWidth
        val sy = displayHeight.toFloat() / viewHeight
        val nowNanos = SystemClock.uptimeMillis() * 1_000_000L
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val id = event.getPointerId(idx)
                val x = (event.getX(idx) * sx).coerceIn(0f, (displayWidth - 1).toFloat())
                val y = (event.getY(idx) * sy).coerceIn(0f, (displayHeight - 1).toFloat())
                activePointers[id] = x to y
                sendTouch(ts, id, ACTION_DOWN, TOOL_TYPE_FINGER, x, y, 1f, nowNanos)
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val id = event.getPointerId(i)
                    val x = (event.getX(i) * sx).coerceIn(0f, (displayWidth - 1).toFloat())
                    val y = (event.getY(i) * sy).coerceIn(0f, (displayHeight - 1).toFloat())
                    activePointers[id] = x to y
                    sendTouch(ts, id, ACTION_MOVE, TOOL_TYPE_FINGER, x, y, 1f, nowNanos)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val id = event.getPointerId(idx)
                val x = (event.getX(idx) * sx).coerceIn(0f, (displayWidth - 1).toFloat())
                val y = (event.getY(idx) * sy).coerceIn(0f, (displayHeight - 1).toFloat())
                activePointers.remove(id)
                sendTouch(ts, id, ACTION_UP, TOOL_TYPE_FINGER, x, y, 0f, nowNanos)
            }
            MotionEvent.ACTION_CANCEL -> cancelTouch()
        }
        return true
    }

    fun cancelTouch() {
        val ts = virtualTouchscreen ?: return
        if (activePointers.isEmpty()) return
        val nowNanos = SystemClock.uptimeMillis() * 1_000_000L
        for ((id, pos) in activePointers.toMap()) {
            sendTouch(ts, id, ACTION_CANCEL, TOOL_TYPE_PALM, pos.first, pos.second, 0f, nowNanos)
        }
        activePointers.clear()
    }

    fun sendBack(): Boolean {
        val dpad = virtualDpad ?: return false
        return try {
            val now = SystemClock.uptimeMillis() * 1_000_000L
            sendKey(dpad, KeyEvent.KEYCODE_BACK, KEY_ACTION_DOWN, now)
            sendKey(dpad, KeyEvent.KEYCODE_BACK, KEY_ACTION_UP, now + 10_000_000L)
            true
        } catch (t: Throwable) {
            Log.w(tag, "Failed to send Back to virtual display", t)
            false
        }
    }

    fun release() {
        if (released) return
        released = true
        mainHandler.removeCallbacks(emptyRunnable)
        pendingIntent = null
        activePointers.clear()
        runCatching { closeQuietly(virtualTouchscreen) }
        runCatching { closeQuietly(virtualDpad) }
        runCatching { virtualDisplay?.release() }
        runCatching { closeQuietly(virtualDevice) }
        runCatching {
            imageReader?.setOnImageAvailableListener(null, null)
            imageReader?.close()
        }
        runCatching { frameThread?.quitSafely() }
        if (ownsSurface) runCatching { surface?.release() }
        virtualTouchscreen = null
        virtualDpad = null
        virtualDisplay = null
        virtualDevice = null
        imageReader = null
        frameThread = null
        surface = null
        ownsSurface = false
    }

    private fun ensureStarted() {
        if (released || starting || virtualDevice != null) return
        if (surface == null) return
        if (!TvAppSupport.isAvailable(context)) {
            fail("TV app streaming requires PuppyOS System.")
            return
        }
        starting = true
        try {
            val cdm = context.getSystemService(CompanionDeviceManager::class.java)
            if (cdm == null) {
                fail("CompanionDeviceManager is unavailable on this build.")
                return
            }
            val existing = cdm.myAssociations.firstOrNull {
                it.deviceProfile == AssociationRequest.DEVICE_PROFILE_APP_STREAMING
            }
            if (existing != null) {
                createDeviceAndDisplay(existing.id)
                return
            }
            if (context.checkSelfPermission(android.Manifest.permission.REQUEST_COMPANION_SELF_MANAGED)
                != PackageManager.PERMISSION_GRANTED) {
                fail("PuppyOS TV needs the system image's companion device permission.")
                return
            }
            // Only the system variant declares this permission. The standalone
            // variant uses WebView and cannot pass either guard above.
            @android.annotation.SuppressLint("MissingPermission")
            val request = AssociationRequest.Builder()
                .setSelfManaged(true)
                .setDeviceProfile(AssociationRequest.DEVICE_PROFILE_APP_STREAMING)
                .setDisplayName("PuppyOS TV")
                .build()
            cdm.associate(request, mainExecutor, object : CompanionDeviceManager.Callback() {
                override fun onAssociationPending(intentSender: android.content.IntentSender) {
                    if (released) return
                    try {
                        context.startIntentSender(intentSender, null, 0, 0, 0)
                    } catch (t: Throwable) {
                        fail("Couldn't confirm PuppyOS TV streaming: ${rootCause(t)}")
                    }
                }

                override fun onAssociationCreated(associationInfo: AssociationInfo) {
                    if (released) return
                    createDeviceAndDisplay(associationInfo.id)
                }

                override fun onFailure(error: CharSequence?) {
                    fail("Couldn't initialize PuppyOS TV display (${error ?: "association failed"}). Please rebuild with ./os/build.sh.")
                }
            })
        } catch (t: Throwable) {
            fail("TV app streaming requires PuppyOS System privileges: ${rootCause(t)}")
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun createDeviceAndDisplay(associationId: Int) {
        if (released) return
        val currentSurface = surface ?: run {
            starting = false
            return
        }
        try {
            val vdm = context.getSystemService(VirtualDeviceManager::class.java)
                ?: throw IllegalStateException("VirtualDeviceManager unavailable")
            val paramsBuilderClass = Class.forName("android.companion.virtual.VirtualDeviceParams\$Builder")
            val paramsBuilder = paramsBuilderClass.getConstructor().newInstance()
            paramsBuilderClass.getMethod("setName", String::class.java).invoke(paramsBuilder, "PuppyOS TV")
            paramsBuilderClass.getMethod("setLockState", Int::class.javaPrimitiveType)
                .invoke(paramsBuilder, LOCK_STATE_ALWAYS_UNLOCKED)
            val setPolicy = paramsBuilderClass.getMethod(
                "setDevicePolicy", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
            )
            setPolicy.invoke(paramsBuilder, POLICY_TYPE_AUDIO, DEVICE_POLICY_DEFAULT)
            setPolicy.invoke(paramsBuilder, POLICY_TYPE_ACTIVITY, DEVICE_POLICY_DEFAULT)
            val params = paramsBuilderClass.getMethod("build").invoke(paramsBuilder)

            val vd = vdm.javaClass.getMethod(
                "createVirtualDevice", Int::class.javaPrimitiveType, params.javaClass
            ).invoke(vdm, associationId, params)!!
            virtualDevice = vd

            val listenerClass = Class.forName("android.companion.virtual.VirtualDeviceManager\$ActivityListener")
            val listener = Proxy.newProxyInstance(listenerClass.classLoader, arrayOf(listenerClass)) { proxy, method, args ->
                when (method.name) {
                    "onTopActivityChanged" -> {
                        mainHandler.removeCallbacks(emptyRunnable)
                        topActivityCount++
                        val top = args?.getOrNull(1) as? ComponentName
                        val isLogin = TvLoginDetector.isLoginActivity(top)
                        mainHandler.post { if (!released) onLoginScreenChanged(isLogin) }
                        null
                    }
                    "onSecureWindowShown" -> {
                        val comp = args?.getOrNull(1) as? ComponentName
                        if (TvLoginDetector.isLoginActivity(comp)) {
                            mainHandler.post { if (!released) onLoginScreenChanged(true) }
                        }
                        null
                    }
                    "onDisplayEmpty" -> {
                        // Trampoline activities (like YouTube's Shell$HomeActivity -> MainActivity)
                        // briefly empty the display before the target activity appears. Wait before dismissing.
                        mainHandler.removeCallbacks(emptyRunnable)
                        if (!released && hasLaunched) mainHandler.postDelayed(emptyRunnable, 1_500L)
                        null
                    }
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.firstOrNull()
                    "toString" -> "PuppyTvActivityListener"
                    else -> null
                }
            }
            vd.javaClass.getMethod("addActivityListener", Executor::class.java, listenerClass)
                .invoke(vd, mainExecutor, listener)

            val cfgBuilderClass = Class.forName("android.hardware.display.VirtualDisplayConfig\$Builder")
            val cfgBuilder = cfgBuilderClass.getConstructor(
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            ).newInstance("PuppyOS-TV", displayWidth, displayHeight, displayDpi)
            cfgBuilderClass.getMethod("setSurface", Surface::class.java).invoke(cfgBuilder, currentSurface)
            val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
                VIRTUAL_DISPLAY_FLAG_TRUSTED
            cfgBuilderClass.getMethod("setFlags", Int::class.javaPrimitiveType).invoke(cfgBuilder, flags)
            runCatching {
                cfgBuilderClass.getMethod("setIgnoreActivitySizeRestrictions", Boolean::class.javaPrimitiveType)
                    .invoke(cfgBuilder, true)
            }
            val displayConfig = cfgBuilderClass.getMethod("build").invoke(cfgBuilder)
            val display = vd.javaClass.getMethod(
                "createVirtualDisplay",
                displayConfig.javaClass,
                Executor::class.java,
                VirtualDisplay.Callback::class.java
            ).invoke(vd, displayConfig, mainExecutor, null) as VirtualDisplay
            virtualDisplay = display

            val displayId = display.display.displayId
            recreateTouchscreen(vd, displayId, displayWidth, displayHeight)
            createDpad(vd, displayId)
            starting = false

            pendingIntent?.let { launchNow(vd, displayId, it) }
        } catch (t: Throwable) {
            fail("Couldn't start virtual TV display: ${rootCause(t)}")
        }
    }

    private fun recreateTouchscreen(vd: Any, displayId: Int, width: Int, height: Int) {
        closeQuietly(virtualTouchscreen)
        virtualTouchscreen = null
        val builderClass = Class.forName("android.hardware.input.VirtualTouchscreenConfig\$Builder")
        val builder = builderClass.getConstructor(
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
        ).newInstance(width, height)
        builderClass.getMethod("setInputDeviceName", String::class.java).invoke(builder, "puppyos-tv-touch")
        builderClass.getMethod("setAssociatedDisplayId", Int::class.javaPrimitiveType).invoke(builder, displayId)
        builderClass.getMethod("setVendorId", Int::class.javaPrimitiveType).invoke(builder, 0x18D1)
        builderClass.getMethod("setProductId", Int::class.javaPrimitiveType).invoke(builder, 0x5055)
        val config = builderClass.getMethod("build").invoke(builder)
        virtualTouchscreen = vd.javaClass.getMethod("createVirtualTouchscreen", config.javaClass).invoke(vd, config)
    }

    private fun createDpad(vd: Any, displayId: Int) {
        closeQuietly(virtualDpad)
        virtualDpad = null
        val builderClass = Class.forName("android.hardware.input.VirtualDpadConfig\$Builder")
        val builder = builderClass.getConstructor().newInstance()
        builderClass.getMethod("setInputDeviceName", String::class.java).invoke(builder, "puppyos-tv-dpad")
        builderClass.getMethod("setAssociatedDisplayId", Int::class.javaPrimitiveType).invoke(builder, displayId)
        builderClass.getMethod("setVendorId", Int::class.javaPrimitiveType).invoke(builder, 0x18D1)
        builderClass.getMethod("setProductId", Int::class.javaPrimitiveType).invoke(builder, 0x5056)
        val config = builderClass.getMethod("build").invoke(builder)
        virtualDpad = vd.javaClass.getMethod("createVirtualDpad", config.javaClass).invoke(vd, config)
    }

    private fun launchNow(vd: Any, displayId: Int, intent: Intent) {
        pendingIntent = null
        mainHandler.removeCallbacks(emptyRunnable)
        hasLaunched = false
        try {
            val pi = PendingIntent.getActivity(
                context,
                requestCode++,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val callback = IntConsumer { status ->
                if (released) return@IntConsumer
                if (status == LAUNCH_SUCCESS) {
                    hasLaunched = true
                } else {
                    Log.w(tag, "launchPendingIntent returned $status, trying ActivityOptions fallback")
                    launchWithActivityOptions(displayId, intent)
                }
            }
            vd.javaClass.getMethod(
                "launchPendingIntent",
                Int::class.javaPrimitiveType,
                PendingIntent::class.java,
                Executor::class.java,
                IntConsumer::class.java
            ).invoke(vd, displayId, pi, mainExecutor, callback)
        } catch (t: Throwable) {
            Log.w(tag, "launchPendingIntent threw, trying ActivityOptions fallback", t)
            launchWithActivityOptions(displayId, intent)
        }
    }

    private fun launchWithActivityOptions(displayId: Int, intent: Intent) {
        try {
            val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle()
            context.startActivity(intent, options)
            hasLaunched = true
        } catch (t: Throwable) {
            fail("Couldn't open this app on the TV: ${rootCause(t)}")
        }
    }

    private fun sendTouch(
        ts: Any,
        pointerId: Int,
        action: Int,
        toolType: Int,
        x: Float,
        y: Float,
        pressure: Float,
        eventTimeNanos: Long
    ) {
        try {
            val b = touchBuilderClass.getConstructor().newInstance()
            touchSetPointerId.invoke(b, pointerId)
            touchSetToolType.invoke(b, toolType)
            touchSetAction.invoke(b, action)
            touchSetX.invoke(b, x)
            touchSetY.invoke(b, y)
            if (action != ACTION_CANCEL) {
                touchSetPressure.invoke(b, pressure)
                touchSetMajorAxis.invoke(b, 1f)
            }
            touchSetEventTime.invoke(b, eventTimeNanos)
            val event = touchBuild.invoke(b)
            touchSend.invoke(ts, event)
        } catch (t: Throwable) {
            Log.w(tag, "Failed to dispatch touch event", t)
        }
    }

    private fun sendKey(dpad: Any, keyCode: Int, action: Int, eventTimeNanos: Long) {
        val b = keyBuilderClass.getConstructor().newInstance()
        keySetKeyCode.invoke(b, keyCode)
        keySetAction.invoke(b, action)
        keySetEventTime.invoke(b, eventTimeNanos)
        val event = keyBuild.invoke(b)
        dpadSendKey.invoke(dpad, event)
    }

    private fun closeQuietly(target: Any?) {
        if (target == null) return
        runCatching { target.javaClass.getMethod("close").invoke(target) }
    }

    private fun fail(message: String) {
        starting = false
        Log.e(tag, message)
        mainHandler.post { if (!released) onError(message) }
    }

    private fun rootCause(t: Throwable): String {
        var cur: Throwable = t
        while (cur.cause != null && cur.cause !== cur) cur = cur.cause!!
        return cur.message ?: cur.javaClass.simpleName
    }

    companion object {
        private const val LOCK_STATE_ALWAYS_UNLOCKED = 1
        private const val POLICY_TYPE_AUDIO = 1
        private const val POLICY_TYPE_ACTIVITY = 3
        private const val DEVICE_POLICY_DEFAULT = 0
        private const val VIRTUAL_DISPLAY_FLAG_TRUSTED = 1 shl 10
        private const val LAUNCH_SUCCESS = 0
        private const val ACTION_DOWN = 0
        private const val ACTION_UP = 1
        private const val ACTION_MOVE = 2
        private const val ACTION_CANCEL = 3
        private const val TOOL_TYPE_FINGER = 1
        private const val TOOL_TYPE_PALM = 5
        private const val KEY_ACTION_DOWN = 0
        private const val KEY_ACTION_UP = 1

        private val touchBuilderClass by lazy { Class.forName("android.hardware.input.VirtualTouchEvent\$Builder") }
        private val touchEventClass by lazy { Class.forName("android.hardware.input.VirtualTouchEvent") }
        private val touchScreenClass by lazy { Class.forName("android.hardware.input.VirtualTouchscreen") }
        private val touchSetPointerId by lazy { touchBuilderClass.getMethod("setPointerId", Int::class.javaPrimitiveType) }
        private val touchSetToolType by lazy { touchBuilderClass.getMethod("setToolType", Int::class.javaPrimitiveType) }
        private val touchSetAction by lazy { touchBuilderClass.getMethod("setAction", Int::class.javaPrimitiveType) }
        private val touchSetX by lazy { touchBuilderClass.getMethod("setX", Float::class.javaPrimitiveType) }
        private val touchSetY by lazy { touchBuilderClass.getMethod("setY", Float::class.javaPrimitiveType) }
        private val touchSetPressure by lazy { touchBuilderClass.getMethod("setPressure", Float::class.javaPrimitiveType) }
        private val touchSetMajorAxis by lazy { touchBuilderClass.getMethod("setMajorAxisSize", Float::class.javaPrimitiveType) }
        private val touchSetEventTime by lazy { touchBuilderClass.getMethod("setEventTimeNanos", Long::class.javaPrimitiveType) }
        private val touchBuild by lazy { touchBuilderClass.getMethod("build") }
        private val touchSend by lazy { touchScreenClass.getMethod("sendTouchEvent", touchEventClass) }

        private val keyBuilderClass by lazy { Class.forName("android.hardware.input.VirtualKeyEvent\$Builder") }
        private val keyEventClass by lazy { Class.forName("android.hardware.input.VirtualKeyEvent") }
        private val dpadClass by lazy { Class.forName("android.hardware.input.VirtualDpad") }
        private val keySetKeyCode by lazy { keyBuilderClass.getMethod("setKeyCode", Int::class.javaPrimitiveType) }
        private val keySetAction by lazy { keyBuilderClass.getMethod("setAction", Int::class.javaPrimitiveType) }
        private val keySetEventTime by lazy { keyBuilderClass.getMethod("setEventTimeNanos", Long::class.javaPrimitiveType) }
        private val keyBuild by lazy { keyBuilderClass.getMethod("build") }
        private val dpadSendKey by lazy { dpadClass.getMethod("sendKeyEvent", keyEventClass) }
    }
}
