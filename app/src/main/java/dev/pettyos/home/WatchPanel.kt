package dev.pettyos.home

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay

@Composable
internal fun WatchPanel(
    initial: VideoLink?, invalidShare: Boolean, openExternal: (String) -> Unit,
    onFullScreenChange: (Boolean) -> Unit, dismiss: () -> Unit
) {
    val context = LocalContext.current
    var page by remember { mutableStateOf(YouTubeSite.home) }
    var player by remember { mutableStateOf(initial) }
    var history by remember { mutableStateOf<Bundle?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var fullScreen by remember { mutableStateOf<FullScreenVideo?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        if (invalidShare) Toast.makeText(context, "Share a YouTube video or Shorts link.", Toast.LENGTH_SHORT).show()
    }
    val video = player
    key(attempt, video) {
        var error by remember { mutableStateOf<String?>(null) }
        var progress by remember { mutableIntStateOf(0) }
        var canGoBack by remember { mutableStateOf(false) }
        val browser = remember {
            if (WebView.getCurrentWebViewPackage() == null) null
            else YouTubePlayer(context, page, history, video, openExternal, onFullScreen = { fullScreen = it },
                onNavigation = { url, back -> page = url; canGoBack = back },
                onProgress = { progress = it }, onError = { error = it })
        }
        val active = browser?.takeIf { error == null }
        val selected = remember(page) { YouTube.parse(page) }
        val back: (() -> Unit)? = when {
            video != null -> ({ player = null })
            active != null && canGoBack -> active::goBack
            else -> null
        }
        fun play(link: VideoLink) {
            if (video == null) {
                // Preserve navigation without leaving another WebView playing in the background.
                history = active?.let { view -> Bundle().also { view.saveState(it) } }
            }
            player = link
        }
        BackHandler(enabled = back != null) { back?.invoke() }
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()
            .padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.TopCenter) {
            val height = when {
                expanded -> maxHeight
                video != null -> minOf(maxHeight, maxOf(200.dp, minOf(maxWidth, 640.dp) * 9 / 16) + 49.dp)
                maxHeight < 510.dp -> maxHeight
                else -> (maxHeight * .47f).coerceIn(370.dp, 540.dp)
            }
            Surface(color = Color.White, contentColor = Ink, shape = RoundedCornerShape(22.dp),
                shadowElevation = 6.dp, modifier = Modifier.widthIn(max = if (expanded) maxWidth else 640.dp)
                    .fillMaxWidth().height(height)) {
                Column {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (active == null) {
                            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(error ?: "Android WebView is unavailable. Open YouTube in the app.")
                                Spacer(Modifier.height(12.dp))
                                OutlinedButton(onClick = {
                                    if (video == null) history = null
                                    attempt++
                                }) { Text("Try again") }
                            }
                        } else {
                            AndroidView(factory = { active }, modifier = Modifier.fillMaxSize(),
                                onRelease = { it.release() })
                            LifecycleResumeEffect(active) {
                                active.onResume()
                                onPauseOrDispose { active.pauseVideo() }
                            }
                            if (progress < 100) {
                                LinearProgressIndicator(progress = { progress / 100f },
                                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth())
                                LaunchedEffect(progress) {
                                    delay(25_000)
                                    error = "YouTube didn’t load. Check your connection and try again."
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = Ink.copy(alpha = .1f))
                    WatchControls(
                        back = back, expanded = expanded, resize = { expanded = !expanded },
                        external = { openExternal(video?.url ?: page) }, dismiss = dismiss,
                        selected = selected.takeIf { video == null }, play = ::play
                    )
                }
            }
        }
    }
    fullScreen?.let { custom ->
        val window = checkNotNull(LocalActivity.current).window
        DisposableEffect(custom) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            val previous = controller.systemBarsBehavior
            val bars = WindowInsetsCompat.Type.systemBars()
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(bars)
            onFullScreenChange(true)
            onDispose {
                controller.systemBarsBehavior = previous
                controller.show(bars)
                onFullScreenChange(false)
            }
        }
        BackHandler { custom.exit() }
        Box(Modifier.fillMaxSize().background(Color.Black).displayCutoutPadding()) {
            AndroidView(factory = { custom.view }, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun WatchControls(
    back: (() -> Unit)?, expanded: Boolean, resize: () -> Unit,
    external: () -> Unit, dismiss: () -> Unit, selected: VideoLink?, play: (VideoLink) -> Unit
) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { back?.invoke() }, enabled = back != null,
            modifier = Modifier.semantics { contentDescription = "Back in YouTube" }) {
            val color = LocalContentColor.current
            Canvas(Modifier.size(20.dp)) {
                val w = size.width
                for (y in listOf(.12f, .88f)) drawLine(color, Offset(.3f*w, .5f*w),
                    Offset(.68f*w, y*w), 2.dp.toPx(), StrokeCap.Round)
            }
        }
        if (selected != null) {
            Button(onClick = { play(selected) }, contentPadding = PaddingValues(horizontal = 10.dp)) {
                Text("Play here")
            }
        } else {
            TextButton(onClick = {
                val link = clipboardVideo(context)
                if (link != null) play(link)
                else Toast.makeText(context, "Copy a YouTube video link first.", Toast.LENGTH_SHORT).show()
            }) { Text("Paste link") }
        }
        IconButton(onClick = external, modifier = Modifier.semantics {
            contentDescription = "Open YouTube app"
        }) {
            Canvas(Modifier.size(18.dp)) {
                val w = size.width
                val stroke = 1.8.dp.toPx()
                val corner = Offset(w, 0f)
                drawLine(Ink, center, corner, stroke, StrokeCap.Round)
                drawLine(Ink, corner, Offset(.62f*w, 0f), stroke, StrokeCap.Round)
                drawLine(Ink, corner, Offset(w, .38f*w), stroke, StrokeCap.Round)
                drawLine(Ink, Offset(.39f*w, .07f*w), Offset(0f, .07f*w), stroke, StrokeCap.Round)
                drawLine(Ink, Offset(0f, .07f*w), Offset(0f, w), stroke, StrokeCap.Round)
                drawLine(Ink, Offset(0f, w), Offset(.93f*w, w), stroke, StrokeCap.Round)
                drawLine(Ink, Offset(.93f*w, w), Offset(.93f*w, .61f*w), stroke, StrokeCap.Round)
            }
        }
        IconButton(onClick = resize, modifier = Modifier.semantics {
            contentDescription = if (expanded) "Show puppy" else "Expand YouTube"
        }) {
            Canvas(Modifier.size(18.dp)) {
                for (i in 0..1) for (j in 0..1) {
                    val corner = Offset(i * size.width, j * size.height)
                    val d = (center - corner) * .65f
                    val start = if (expanded) corner + d else corner
                    drawLine(Ink, start, corner + Offset(d.x, 0f), 1.8.dp.toPx(), StrokeCap.Round)
                    drawLine(Ink, start, corner + Offset(0f, d.y), 1.8.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        Close(dismiss)
    }
}

private fun clipboardVideo(context: Context): VideoLink? {
    val clip = context.getSystemService(ClipboardManager::class.java).primaryClip ?: return null
    val text = clip.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text ?: return null
    return if (text.length <= MAX_SHARE_LENGTH) YouTube.parse(text.toString()) else null
}
