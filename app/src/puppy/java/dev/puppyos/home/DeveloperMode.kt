package dev.puppyos.home

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import java.util.Locale

private const val ENABLED = "enabled"
private const val RING = "ring"
private const val ROOM = "room"
private const val RESULT = "result"
private const val TEST_NUMBER = "6505550123"
private fun Context.developerPrefs() = getSharedPreferences("puppy_developer", Context.MODE_PRIVATE)

@Composable
internal fun DeveloperPreferences() {
    val context = LocalContext.current
    val prefs = remember { context.developerPrefs() }
    var enabled by remember { mutableStateOf(prefs.getBoolean(ENABLED, false)) }
    var ring by remember { mutableStateOf(prefs.getBoolean(RING, true)) }
    var result by rememberSaveable { mutableStateOf<String?>(null) }
    LifecycleResumeEffect(Unit) {
        enabled = prefs.getBoolean(ENABLED, false)
        ring = prefs.getBoolean(RING, true)
        onPauseOrDispose {}
    }
    val test = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        result = it.data?.getStringExtra(RESULT) ?: "Canceled"
    }
    fun launch(room: Boolean) {
        if (enabled && Calls.line == null) {
            test.launch(Intent(context, CallTestActivity::class.java).putExtra(ROOM, room))
        }
    }
    Group {
        Toggle("Developer Mode", enabled, "Enable local tests in PuppyOS") {
            prefs.edit { putBoolean(ENABLED, it) }
            enabled = it
            result = null
        }
    }
    Text("Incoming call", Modifier.padding(start = 15.dp, top = 8.dp),
        fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Coal)
    if (!enabled || Calls.line != null) {
        Text(if (!enabled) "Turn on Developer Mode to test ringing and the paw slider."
            else "Finish your current call before testing.", Modifier.padding(horizontal = 15.dp),
            style = MaterialTheme.typography.bodyMedium, color = Graphite)
        return
    }
    Group {
        Link(Symbol.Phone, "Test incoming call", Color(0xffd3f4e3), "Ring the desk phone on Home") { launch(true) }
        DividerLine()
        Link(Symbol.Lock, "Lock screen preview", Lavender, "Try the slider without locking the device") { launch(false) }
    }
    Group {
        Toggle("Play ringtone", ring, "Respects silent mode and Do Not Disturb") {
            prefs.edit { putBoolean(RING, it) }
            ring = it
        }
    }
    result?.let {
        Row(Modifier.fillMaxWidth().background(Periwinkle, RoundedCornerShape(20.dp)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconLine(Symbol.Paw, Blue)
            Description("Last test", it)
        }
    }
    Text("Tests use a sample number. No call is placed, and the microphone stays off.",
        Modifier.padding(horizontal = 15.dp), style = MaterialTheme.typography.bodyMedium, color = Graphite)
}

// Private, foreground-only preview. Only the presentation and gesture handling
// are shared with Telecom. Test responses never receive a live Call object.
class CallTestActivity : ComponentActivity() {
    private var tone: Ringtone? = null
    private var answered by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!developerPrefs().getBoolean(ENABLED, false) || Calls.line != null) {
            finish()
            return
        }
        enablePuppyNavigation(overRoom = true)
        val room = intent.getBooleanExtra(ROOM, false)
        setContent {
            val busy = Calls.line != null
            LaunchedEffect(busy, answered) {
                if (busy) complete("Interrupted by a call")
                else {
                    delay(if (answered) 60_000L else 30_000L)
                    complete(if (answered) "Answered" else "Timed out")
                }
            }
            BackHandler { complete(if (answered) "Answered" else "Canceled") }
            Box(Modifier.fillMaxSize().background(Coal)) {
                val scene = remember { if (room) PuppyScene(this@CallTestActivity) else null }
                if (scene != null) {
                    AndroidView(factory = { scene }, modifier = Modifier.fillMaxSize(),
                        update = { it.ringing = !answered })
                    LifecycleResumeEffect(scene) {
                        scene.show(true)
                        onPauseOrDispose { scene.show(false) }
                    }
                    if (!scene.ready) PuppyStill()
                } else if (answered) PuppyStill()
                if (answered) ConnectedTest { complete("Answered and ended") }
                else IncomingScreen(TEST_NUMBER, "Incoming call · Test", scene) { accept ->
                    stopTone()
                    if (accept) answered = true else complete("Declined")
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (!developerPrefs().getBoolean(ENABLED, false) || Calls.line != null) {
            finish()
            return
        }
        if (!answered && developerPrefs().getBoolean(RING, true) &&
            getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL &&
            getSystemService(NotificationManager::class.java).currentInterruptionFilter ==
                NotificationManager.INTERRUPTION_FILTER_ALL) {
            try {
                // The emulator's Settings ringtone cache may be empty. Open the
                // selected media URI directly and respect a silent (null) choice.
                val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE)
                    ?: return
                tone = RingtoneManager.getRingtone(this, uri)
                tone?.isLooping = true
                tone?.play()
            } catch (_: SecurityException) {
                // A custom tone may no longer be accessible. Keep the visual test usable.
                stopTone()
            }
        }
    }

    private fun stopTone() {
        tone?.stop()
        tone = null
    }

    private fun complete(result: String) {
        stopTone()
        setResult(Activity.RESULT_OK, Intent().putExtra(RESULT, result))
        finish()
    }

    override fun onPause() {
        stopTone()
        if (!isFinishing) finish()
        super.onPause()
    }
}

@Composable
private fun PuppyStill() {
    Image(painterResource(R.drawable.puppy_start), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

@Composable
private fun BoxScope.ConnectedTest(end: () -> Unit) {
    val start = remember { SystemClock.elapsedRealtime() }
    var seconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            seconds = (SystemClock.elapsedRealtime() - start) / 1000
        }
    }
    Surface(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(20.dp)
        .widthIn(max = 388.dp).fillMaxWidth(), shape = RoundedCornerShape(30.dp), color = Cream) {
        Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(String.format(Locale.ROOT, "Test call connected  ·  %02d:%02d", seconds / 60, seconds % 60),
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Chestnut)
            Text(TEST_NUMBER, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Coal)
            Button(onClick = end, colors = ButtonDefaults.buttonColors(containerColor = Color(0xffcc3945)),
                modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Icon(painterResource(R.drawable.handset), null, Modifier.rotate(135f))
                Spacer(Modifier.width(10.dp))
                Text("End test", fontSize = 17.sp)
            }
        }
    }
}
