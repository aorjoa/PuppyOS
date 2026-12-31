package dev.pettyos.home

import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.UserManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

internal val systemEdition = BuildConfig.BUILD_TYPE == "petty"
internal const val CONTROLS = "dev.pettyos.home.CONTROLS"
internal const val PETTY_SETTINGS = "dev.pettyos.home.SETTINGS"

private enum class Panel { None, Care, Apps, Watch }

class HomeActivity : ComponentActivity() {
    private var panel by mutableStateOf(Panel.None)
    private var watchSession by mutableIntStateOf(0)
    private var sharedVideo: VideoLink? = null
    private var invalidShare = false
    private var home by mutableStateOf(false)
    private val unlocked = CompletableDeferred<Unit>()
    private var canInteract by mutableStateOf(false)
    private var greetOnResume = false
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (getSystemService(UserManager::class.java).isUserUnlocked) unlocked.complete(Unit)
            if (intent.action == Intent.ACTION_USER_PRESENT) {
                greetOnResume = true
                greet()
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enablePettyNavigation(overRoom = true)
        // The renderer only reads bundled assets. Never open private care data
        // or offer the app drawer before Android unlocks credential storage.
        ContextCompat.registerReceiver(this, unlockReceiver, IntentFilter(Intent.ACTION_USER_UNLOCKED).apply {
            if (systemEdition) addAction(Intent.ACTION_USER_PRESENT)
        },
            ContextCompat.RECEIVER_NOT_EXPORTED)
        if (getSystemService(UserManager::class.java).isUserUnlocked) unlocked.complete(Unit)
        scene = PuppyScene(this)
        if (savedInstanceState == null) receiveShare(intent)
        lifecycleScope.launch {
            unlocked.await()
            scene.enableSound(getSharedPreferences("sounds", MODE_PRIVATE).getBoolean("woof",true))
            canInteract = true
            greet()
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
                    if (line != null) panel = Panel.None
                }
                BackHandler(enabled = home || panel != Panel.None) {
                    panel = Panel.None
                    scene.front()
                }
                var videoFullScreen by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxSize()) {
                    AndroidView(factory = { scene }, modifier = Modifier.fillMaxSize())
                    if (!scene.ready) {
                        Image(painterResource(R.drawable.puppy_start), null,
                            Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    val watching = canInteract && panel == Panel.Watch
                    SideEffect {
                        scene.interactive = canInteract && line == null && (panel == Panel.None || watching)
                        scene.ringing = line?.ringing == true
                        scene.watching = watching
                    }
                    val visible = panel != Panel.Apps && !videoFullScreen
                    LifecycleResumeEffect(visible) {
                        scene.show(visible)
                        onPauseOrDispose { scene.show(false) }
                    }
                    if (canInteract && line == null && (panel == Panel.None || watching)) {
                        Gestures()
                        if (!home && !watching) {
                            Button(
                                onClick = ::chooseHome,
                                modifier = Modifier.align(Alignment.BottomCenter)
                                    .navigationBarsPadding().padding(bottom = 26.dp)
                            ) { Text("Set PettyOS as Home") }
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
                    if (panel == Panel.Apps) {
                        DisposableEffect(window) {
                            val bars = WindowCompat.getInsetsController(window, window.decorView)
                            bars.isAppearanceLightNavigationBars = true
                            onDispose { bars.isAppearanceLightNavigationBars = false }
                        }
                        AppDrawer(::open, { watch(null) }) { panel = Panel.None }
                    }
                    if (watching) key(watchSession) {
                        WatchPanel(
                            sharedVideo, invalidShare,
                            openExternal = ::openExternal,
                            onFullScreenChange = { videoFullScreen = it },
                            dismiss = { panel = Panel.None }
                        )
                    }
                    if (line != null && canInteract) CallPanel(line, inRoom = true)
                }
            }
        }
    }

    override fun onDestroy() {
        unregisterReceiver(unlockReceiver)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        Calls.homeVisible = true
        if (systemEdition && canInteract) {
            scene.enableSound(getSharedPreferences("sounds", MODE_PRIVATE).getBoolean("woof", true))
        }
        greet()
        home = getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    }

    override fun onPause() {
        Calls.homeVisible = false
        super.onPause()
    }

    private fun greet() {
        if (!greetOnResume || !canInteract || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        greetOnResume = false
        if (panel == Panel.None && getSharedPreferences("sounds", MODE_PRIVATE).getBoolean("greet", true)) {
            lifecycleScope.launch {
                update()
                if (!puppy.asleep && !scene.resting && !scene.sitting && panel == Panel.None) scene.play("Stretch")
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_SEND) {
            receiveShare(intent)
        } else {
            panel = Panel.None
            scene.front()
        }
    }

    private fun receiveShare(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
        val video = text?.takeIf { it.length <= MAX_SHARE_LENGTH }?.let { YouTube.parse(it.toString()) }
        watch(video, invalid = video == null)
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

    private suspend fun update(action: Care? = null) = mutex.withLock {
        try {
            puppy = store.refresh(action)
            scene.care(puppy.asleep,action)
        } catch (_: java.io.IOException) {
            Toast.makeText(this, "Couldn't save puppy care", Toast.LENGTH_SHORT).show()
        }
    }

    private fun care(action: Care) {
        if (panel != Panel.Watch) panel = Panel.None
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
            .pointerInput(Unit) {
                fun hit(pos: Offset): Boolean {
                    val span = minOf(size.width * .37f, size.height * .25f)
                    return abs(pos.x - size.width / 2) < span &&
                        pos.y in size.height * .39f..size.height * .83f
                }
                detectTapGestures(
                    onTap = {
                        if (scene.hitPhone(it.x,it.y)) dial()
                        else if (hit(it)) care(Care.Pet)
                    },
                    onLongPress = { if (hit(it)) menu() }
                )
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
