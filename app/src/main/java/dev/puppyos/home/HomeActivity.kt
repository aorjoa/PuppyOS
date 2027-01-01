package dev.puppyos.home

import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.UserManager
import android.provider.Settings
import android.view.Display
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

internal val systemEdition = BuildConfig.BUILD_TYPE == "puppy"
internal const val CONTROLS = "dev.puppyos.home.CONTROLS"
internal const val PUPPY_SETTINGS = "dev.puppyos.home.SETTINGS"
internal const val SETTINGS_SECTION = "section"
internal const val SECTION_WALL_DISPLAYS = "wall_displays"

private enum class Panel { None, Care, Apps, Watch, TvMenu, Switches, Gadgets, Television }
private enum class LiveTv { Off, Room, Focused, FullScreen }

class HomeActivity : ComponentActivity() {
    private var panel by mutableStateOf(Panel.None)
    private var atmosphere by mutableStateOf(RoomAtmosphere())
    private var wallGadgets by mutableStateOf(WallGadgetData())
    private var watchSession by mutableIntStateOf(0)
    private var sharedVideo: VideoLink? = null
    private var invalidShare = false
    private var pendingTvVideo by mutableStateOf<VideoLink?>(null)
    private var liveTv by mutableStateOf(LiveTv.Off)
    private var liveTvHost by mutableStateOf<TvVirtualDisplayHost?>(null)
    private var liveTvError by mutableStateOf<String?>(null)
    private var liveTvLogin by mutableStateOf(false)
    private var liveTvDismissedLogin by mutableStateOf(false)
    private var home by mutableStateOf(false)
    private val unlocked = CompletableDeferred<Unit>()
    private var canInteract by mutableStateOf(false)
    private var wakeOnUnlock = false
    private var lockCover by mutableStateOf(false)
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (getSystemService(UserManager::class.java).isUserUnlocked) unlocked.complete(Unit)
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> prepareLock()
                Intent.ACTION_USER_PRESENT -> {
                    if (!scene.surfaceReady) lockCover = true
                    wakeOnUnlock = true
                    greet()
                }
            }
        }
    }
    private var puppy by mutableStateOf(Puppy(0))
    private lateinit var scene: PuppyScene
    private val store by lazy { PuppyStore(applicationContext) }
    private val mutex = Mutex()
    private val requestHome = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        home = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    }

    private fun canEmbedLiveTv(): Boolean =
        TvAppSupport.isAvailable(this) && TvAppSupport.installedYouTubeApp(packageManager) != null

    private fun openLiveTv(video: VideoLink? = null, target: LiveTv = LiveTv.Focused) {
        val yt = TvAppSupport.installedYouTubeApp(packageManager)
        if (!TvAppSupport.isAvailable(this) || yt == null) {
            panel = Panel.Television
            startActivity(TvActivity.intent(this, video))
            return
        }
        panel = Panel.None
        liveTvError = null
        liveTvDismissedLogin = false
        val host = liveTvHost ?: TvVirtualDisplayHost(
            context = this,
            onDisplayEmpty = { turnOffLiveTv() },
            onError = { liveTvError = it },
            onLoginScreenChanged = { requiresLogin ->
                if (!requiresLogin) liveTvDismissedLogin = false
                liveTvLogin = requiresLogin
            }
        ).also { liveTvHost = it }
        liveTv = target
        host.launch(youtubeLaunchIntent(yt, video))
    }

    private fun turnOffLiveTv() {
        liveTvHost?.release()
        liveTvHost = null
        liveTv = LiveTv.Off
        liveTvError = null
        liveTvLogin = false
        liveTvDismissedLogin = false
        if (::scene.isInitialized) scene.setTvLiveVisible(false)
    }

    private fun prepareLock() {
        pendingTvVideo = null
        turnOffLiveTv()
        if (panel == Panel.Television || panel == Panel.TvMenu ||
            panel == Panel.Switches || panel == Panel.Gadgets) panel = Panel.None
        lockCover = true
        scene.prepareWakeFromLock()
    }

    private fun refreshWallGadgets(base: WallGadgetData = wallGadgets) {
        wallGadgets = base.copy(loading = true, error = null)
        lifecycleScope.launch {
            val updated = WallGadgetService.refresh(base)
            wallGadgets = updated
            WallGadgetStore.save(applicationContext, updated)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enablePuppyNavigation(overRoom = true)
        // Prefer the highest available refresh rate mode (90/120+ Hz on high-refresh displays).
        val bestMode = getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)?.supportedModes?.maxByOrNull { it.refreshRate }
        if (bestMode != null && bestMode.refreshRate > 61f) {
            window.attributes = window.attributes.apply { preferredDisplayModeId = bestMode.modeId }
        }
        // The renderer only reads bundled assets. Never open private care data
        // or offer the app drawer before Android unlocks credential storage.
        ContextCompat.registerReceiver(this, unlockReceiver, IntentFilter(Intent.ACTION_USER_UNLOCKED).apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        if (getSystemService(UserManager::class.java).isUserUnlocked) unlocked.complete(Unit)
        scene = PuppyScene(this)
        if (!unlocked.isCompleted || getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            prepareLock()
        }
        if (savedInstanceState == null) receiveShare(intent)
        lifecycleScope.launch {
            unlocked.await()
            scene.enableSound(getSharedPreferences("sounds", MODE_PRIVATE).getBoolean("woof",true))
            val roomPrefs = getSharedPreferences("room_controls", MODE_PRIVATE)
            atmosphere = RoomAtmosphere(
                ceilingLight = roomPrefs.getBoolean("ceiling_light", true),
                pendantLight = roomPrefs.getBoolean("pendant_light", true),
                curtainOpen = roomPrefs.getFloat("curtain_open", 1f).coerceIn(0f, 1f)
            )
            wallGadgets = WallGadgetStore.load(applicationContext)
            canInteract = true
            greet()
            launch {
                repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    while (true) {
                        val stale = System.currentTimeMillis() - wallGadgets.updatedAtMs > 15 * 60_000L
                        if (stale || wallGadgets.updatedAtMs == 0L) {
                            val updated = WallGadgetService.refresh(wallGadgets)
                            wallGadgets = updated
                            WallGadgetStore.save(applicationContext, updated)
                        }
                        delay(15 * 60_000L)
                    }
                }
            }
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    update()
                    delay(if (puppy.asleep) (puppy.sleepUntil - puppy.at).coerceIn(1L, 30_000L) else 30_000L)
                }
            }
        }
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xff205868))) {
                val line = Calls.line
                LaunchedEffect(line?.call) {
                    if (line != null) {
                        pendingTvVideo = null
                        turnOffLiveTv()
                        panel = Panel.None
                    }
                }
                LaunchedEffect(canInteract, pendingTvVideo, line?.call) {
                    val video = pendingTvVideo
                    if (canInteract && line == null && video != null) {
                        pendingTvVideo = null
                        openLiveTv(video, LiveTv.Focused)
                    }
                }
                val liveEffectiveFull = liveTv != LiveTv.Off &&
                    (liveTv == LiveTv.FullScreen || (liveTvLogin && !liveTvDismissedLogin))
                val liveFocused = liveTv == LiveTv.Focused || liveEffectiveFull
                val showLiveOverlay = canInteract && line == null && liveTvHost != null &&
                    (liveEffectiveFull || (liveTv == LiveTv.Focused && scene.tvAligned))
                var liveOverlayReady by remember { mutableStateOf(false) }
                if (!showLiveOverlay && liveOverlayReady) liveOverlayReady = false
                val use3dTvMesh = liveTv != LiveTv.Off && !liveEffectiveFull && !(showLiveOverlay && liveOverlayReady)
                val use3dReader = liveTv != LiveTv.Off && !showLiveOverlay
                SideEffect {
                    scene.setTvLiveVisible(use3dTvMesh)
                }
                LaunchedEffect(use3dReader, liveTvHost) {
                    val host = liveTvHost
                    if (use3dReader && host != null) {
                        host.attachImageReader(TvScreenMesh.WIDTH, TvScreenMesh.HEIGHT, TvScreenMesh.DPI) { img ->
                            scene.submitTvFrame(img)
                        }
                    }
                }
                BackHandler(enabled = home || panel != Panel.None || liveFocused) {
                    when {
                        liveFocused -> {
                            val host = liveTvHost
                            when {
                                liveTv == LiveTv.FullScreen && !liveTvLogin -> liveTv = LiveTv.Focused
                                liveTvError != null -> turnOffLiveTv()
                                host == null || !host.sendBack() -> liveTv = LiveTv.Room
                            }
                        }
                        panel != Panel.None -> {
                            panel = Panel.None
                            scene.front()
                        }
                        else -> scene.front()
                    }
                }
                var videoFullScreen by remember { mutableStateOf(false) }
                // Only unlock uses the keyguard artwork. Keep it opaque while
                // the surface is invalid, even before the snap animation runs.
                val ready = scene.surfaceReady
                val reveal by animateFloatAsState(
                    targetValue = if (ready) 0f else 1f,
                    animationSpec = if (ready) tween(ROOM_REVEAL_MS, easing = FastOutSlowInEasing) else snap(),
                    finishedListener = { if (it == 0f && scene.surfaceReady) lockCover = false },
                    label = "roomReveal"
                )
                val veilAlpha = if (ready) reveal else 1f
                val lightNav = panel == Panel.Apps || (!lockCover && veilAlpha > .35f)
                SideEffect {
                    val bars = WindowCompat.getInsetsController(window, window.decorView)
                    bars.isAppearanceLightNavigationBars = lightNav
                    bars.isAppearanceLightStatusBars = !lockCover || veilAlpha < .5f
                }
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    AndroidView(factory = { scene }, modifier = Modifier.fillMaxSize())
                    if (veilAlpha > .001f) {
                        if (lockCover) {
                            // The render includes 5% overscan on each edge for
                            // Android's wallpaper crop. Only the 3D camera moves.
                            Image(
                                painterResource(R.drawable.puppy_lock), null,
                                Modifier.fillMaxSize().graphicsLayer {
                                    scaleX = 1.10f
                                    scaleY = 1.10f
                                    alpha = veilAlpha
                                },
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = veilAlpha)))
                        }
                    }
                    val television = canInteract && line == null && panel == Panel.Television
                    val watching = canInteract && line == null && panel == Panel.Watch
                    val tvZoomed = television || (canInteract && line == null && liveFocused)
                    SideEffect {
                        scene.interactive = canInteract && line == null && !liveFocused &&
                            (panel == Panel.None || panel == Panel.Watch)
                        scene.ringing = line?.ringing == true
                        scene.watching = watching || tvZoomed
                        scene.viewingTv = tvZoomed
                        scene.snapTv = liveEffectiveFull
                        scene.setAtmosphere(atmosphere, liveTv != LiveTv.Off)
                        scene.setWallGadgets(wallGadgets)
                    }
                    // Keep the 3D scene warm behind fullscreen TV so exiting Fullscreen -> Room View
                    // reveals the aligned living room on the very first frame without tearing down Filament.
                    val visible = panel != Panel.Apps && !videoFullScreen
                    // The TV is a translucent activity. Keep the room behind its glass
                    // visible while the launcher is paused, until both go offscreen.
                    if (television) LifecycleStartEffect(Unit) {
                        scene.show(true)
                        onStopOrDispose { scene.show(false) }
                    } else LifecycleResumeEffect(visible) {
                        scene.show(visible)
                        onPauseOrDispose { scene.show(false) }
                    }
                    if (canInteract && line == null && !liveFocused && (panel == Panel.None || panel == Panel.Watch)) {
                        Gestures()
                        if (!home && !watching) {
                            Button(
                                onClick = ::chooseHome,
                                modifier = Modifier.align(Alignment.BottomCenter)
                                    .navigationBarsPadding().padding(bottom = 26.dp)
                            ) { Text("Set PuppyOS as Home") }
                        }
                    }
                    if (panel == Panel.Care) CarePanel(puppy, scene.resting, scene.sitting, ::care, scene.sound,
                        onSound = { enabled ->
                            scene.enableSound(enabled)
                            getSharedPreferences("sounds", MODE_PRIVATE).edit().putBoolean("woof",enabled).apply()
                        },
                        onTrick = { name ->
                            panel = Panel.None
                            scene.play(name)
                        }) { panel = Panel.None }
                    AnimatedVisibility(
                        visible = panel == Panel.Apps,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(280, easing = FastOutSlowInEasing))
                    ) {
                        AppDrawer(::open, { watch(null) }) { panel = Panel.None }
                    }
                    if (canInteract && line == null && panel == Panel.TvMenu) {
                        TvMenu(
                            browse = { openLiveTv(null, LiveTv.Focused) },
                            fullscreen = {
                                panel = Panel.None
                                if (liveTv != LiveTv.Off) {
                                    liveTvDismissedLogin = false
                                    liveTv = LiveTv.FullScreen
                                }
                            },
                            powerOff = {
                                panel = Panel.None
                                turnOffLiveTv()
                            },
                            dismiss = { panel = Panel.None },
                            canFullscreen = liveTv != LiveTv.Off,
                            isFullScreen = false
                        )
                    }
                    if (canInteract && line == null && panel == Panel.Switches) {
                        RoomSwitchPanel(
                            state = atmosphere,
                            onChange = { next ->
                                atmosphere = next
                                getSharedPreferences("room_controls", MODE_PRIVATE).edit()
                                    .putBoolean("ceiling_light", next.ceilingLight)
                                    .putBoolean("pendant_light", next.pendantLight)
                                    .putFloat("curtain_open", next.curtainOpen)
                                    .apply()
                            },
                            dismiss = { panel = Panel.None }
                        )
                    }
                    if (canInteract && line == null && panel == Panel.Gadgets) {
                        WallGadgetPanel(
                            data = wallGadgets,
                            onRefresh = { refreshWallGadgets() },
                            onOpenSettings = if (systemEdition) ({
                                panel = Panel.None
                                open(
                                    Intent(PUPPY_SETTINGS)
                                        .setPackage(packageName)
                                        .putExtra(SETTINGS_SECTION, SECTION_WALL_DISPLAYS)
                                )
                            }) else null,
                            dismiss = { panel = Panel.None }
                        )
                    }
                    if (showLiveOverlay) {
                        liveTvHost?.let { host ->
                            TvVirtualOverlay(
                                host = host,
                                isFullScreen = liveEffectiveFull,
                                error = liveTvError,
                                toggleFullScreen = {
                                    if (liveEffectiveFull) {
                                        liveTv = LiveTv.Room
                                        if (liveTvLogin) liveTvDismissedLogin = true
                                    } else {
                                        liveTv = LiveTv.FullScreen
                                    }
                                },
                                browse = { openLiveTv(null, LiveTv.Focused) },
                                powerOff = ::turnOffLiveTv,
                                onOutsideTap = { snapshot ->
                                    if (snapshot != null) {
                                        scene.submitTvBitmap(snapshot)
                                        snapshot.recycle()
                                    }
                                    scene.setTvLiveVisible(true)
                                    liveOverlayReady = false
                                    liveTv = LiveTv.Room
                                },
                                onSurfaceReady = { liveOverlayReady = it },
                                onFallbackWeb = {
                                    turnOffLiveTv()
                                    panel = Panel.Television
                                    startActivity(TvActivity.intent(this@HomeActivity))
                                }
                            )
                        }
                    }
                    if (watching) key(watchSession) {
                        WatchPanel(
                            sharedVideo, invalidShare,
                            openExternal = ::openExternal,
                            onFullScreenChange = { videoFullScreen = it },
                            dismiss = { panel = Panel.None }
                        )
                    }
                    if (line != null && canInteract) CallPanel(line, scene = scene)
                }
            }
        }
    }

    override fun onDestroy() {
        turnOffLiveTv()
        unregisterReceiver(unlockReceiver)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (panel == Panel.Television) panel = Panel.None
        Calls.homeVisible = true
        if (canInteract) {
            if (systemEdition) {
                scene.enableSound(getSharedPreferences("sounds", MODE_PRIVATE).getBoolean("woof", true))
            }
            wallGadgets = WallGadgetStore.load(applicationContext)
        }
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            prepareLock()
        } else {
            greet()
        }
        home = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    }

    override fun onPause() {
        Calls.homeVisible = false
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !getSystemService(KeyguardManager::class.java).isKeyguardLocked) greet()
    }

    private fun greet() {
        if ((!wakeOnUnlock && !scene.awaitingUnlock) || !canInteract ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) return
        wakeOnUnlock = false
        val wantsStretch = panel == Panel.None &&
            getSharedPreferences("sounds", MODE_PRIVATE).getBoolean("greet", true)
        lifecycleScope.launch {
            update()
            if (!puppy.asleep && !scene.resting && panel == Panel.None) {
                scene.wakeFromLock(stretch = wantsStretch)
            } else {
                scene.cancelLockSleep()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_SEND) {
            receiveShare(intent)
        } else {
            panel = Panel.None
            if (liveTv == LiveTv.Focused || liveTv == LiveTv.FullScreen) {
                liveTv = LiveTv.Room
                if (liveTvLogin) liveTvDismissedLogin = true
            }
            scene.front()
        }
    }

    private fun receiveShare(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
        val video = text?.takeIf { it.length <= MAX_SHARE_LENGTH }?.let { YouTube.parse(it.toString()) }
        if (video == null) {
            Toast.makeText(this, "Share a YouTube video or Shorts link.", Toast.LENGTH_SHORT).show()
            return
        }
        pendingTvVideo = video
    }

    private fun watch(video: VideoLink?, invalid: Boolean = false) {
        sharedVideo = video
        invalidShare = invalid
        watchSession++
        panel = Panel.Watch
    }

    private fun chooseHome() {
        val roles = getSystemService(RoleManager::class.java)
        if (roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
            requestHome.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
        } else {
            open(Intent(Settings.ACTION_HOME_SETTINGS))
        }
    }

    private fun openExternal(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri())
        if (YouTubeSite.accepts(url)) {
            intent.setPackage(YouTubeSite.appPackage)
            if (intent.resolveActivity(packageManager) == null) intent.setPackage(null)
        }
        open(intent)
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
            panel = Panel.None
        } catch (e: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "App is unavailable", Toast.LENGTH_SHORT).show()
        } catch (e: SecurityException) {
            Toast.makeText(this, "Android blocked this app", Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun update(action: Care? = null, fromTouch: Boolean = false) = mutex.withLock {
        try {
            puppy = store.refresh(action)
            scene.care(puppy.asleep, action, fromTouch)
        } catch (_: java.io.IOException) {
            Toast.makeText(this, "Couldn't save puppy care", Toast.LENGTH_SHORT).show()
        }
    }

    private fun care(action: Care) {
        if (panel != Panel.Watch) panel = Panel.None
        if (action == Care.Feed && scene.feeding) return
        lifecycleScope.launch { update(action) }
    }

    @Composable
    private fun Gestures() {
        val haptic = LocalHapticFeedback.current
        fun dial() = open(Intent(this@HomeActivity, PhoneActivity::class.java))
        fun menu() {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            panel = Panel.Care
        }
        fun tvMenu() {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            panel = Panel.TvMenu
        }
        Box(Modifier.fillMaxSize()
            .semantics {
                contentDescription = "Cream and tan dog with a curled tail"
                onClick("Pet puppy") { care(Care.Pet); true }
                onLongClick("Puppy care") { menu(); true }
                customActions = listOf(CustomAccessibilityAction("Throw ball") {
                    care(Care.Play)
                    true
                }, CustomAccessibilityAction("Open puppy phone") {
                    dial()
                    true
                }, CustomAccessibilityAction("TV menu") {
                    tvMenu()
                    true
                }, CustomAccessibilityAction("Room switches") {
                    panel = Panel.Switches
                    true
                }, CustomAccessibilityAction("Air quality, clock and weather") {
                    panel = Panel.Gadgets
                    true
                }, CustomAccessibilityAction("All apps") {
                    panel = Panel.Apps
                    true
                }) + if (systemEdition) listOf(CustomAccessibilityAction("Control center") {
                    open(Intent(CONTROLS).setPackage(packageName))
                    true
                }) else emptyList()
            }
            .pointerInput(Unit) {
                // Claim only touches that start on the ball, before tap and launcher gestures.
                awaitEachGesture {
                    val down = awaitFirstDown(pass = PointerEventPass.Initial)
                    if (!scene.pickBall(down.position.x, down.position.y)) return@awaitEachGesture
                    down.consume()
                    try {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            change.consume()
                            val offset = change.position - down.position
                            val dx = offset.x.toDouble() / size.width
                            val lift = -offset.y.toDouble() / size.width
                            scene.dragBall(dx, lift)
                            if (!change.pressed) {
                                val seconds = (change.uptimeMillis - down.uptimeMillis) / 1000.0
                                if (scene.throwBall(dx, lift, seconds)) care(Care.Play)
                                break
                            }
                        }
                    } finally {
                        scene.cancelDrag()
                    }
                }
            }
            .petGestures(scene, onPet = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                lifecycleScope.launch { update(Care.Pet, fromTouch = true) }
            }, onHold = ::menu)
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = {
                    if (scene.hitTv(it.x, it.y)) tvMenu()
                }, onTap = {
                    if (scene.hitPhone(it.x, it.y)) dial()
                    else if (scene.hitSwitch(it.x, it.y)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        panel = Panel.Switches
                    }
                    else if (scene.hitWallDisplays(it.x, it.y)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        panel = Panel.Gadgets
                    }
                    else if (liveTv == LiveTv.Room && scene.hitTv(it.x, it.y)) liveTv = LiveTv.Focused
                    else if (scene.hitBowl(it.x, it.y)) care(Care.Feed)
                    else scene.walkTo(it.x, it.y)
                })
            }
            .pointerInput(Unit) {
                var total = Offset.Zero
                var horizontal: Boolean? = null
                detectDragGestures(
                    onDragStart = { total = Offset.Zero; horizontal = null },
                    onDragEnd = {
                        if (horizontal == false && total.y < -48.dp.toPx()) panel = Panel.Apps
                        if (systemEdition && horizontal == false && total.y > 48.dp.toPx()) {
                            open(Intent(CONTROLS).setPackage(packageName))
                        }
                    }
                ) { change, delta ->
                    total += delta
                    if (horizontal == null && total.getDistance() > 6.dp.toPx()) {
                        horizontal = abs(total.x) > abs(total.y)
                    }
                    if (horizontal == true) scene.orbit(delta.x / size.width)
                    change.consume()
                }
            })
    }
}
