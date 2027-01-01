package dev.puppyos.home

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup.LayoutParams as ViewParams
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay

/**
 * Interactive TextureView overlay for a live TvVirtualDisplayHost (used both in HomeActivity's
 * persistent live TV and in TvActivity fallback).
 */
@Composable
internal fun TvVirtualOverlay(
    host: TvVirtualDisplayHost,
    isFullScreen: Boolean,
    error: String?,
    toggleFullScreen: () -> Unit,
    browse: () -> Unit,
    powerOff: () -> Unit,
    onOutsideTap: ((Bitmap?) -> Unit)? = null,
    onSurfaceReady: (Boolean) -> Unit = {},
    onFallbackWeb: (() -> Unit)? = null
) {
    val config = LocalConfiguration.current
    val metrics = LocalContext.current.resources.displayMetrics
    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    var firstFrame by remember { mutableStateOf(false) }
    var lastFullScreen by remember { mutableStateOf(isFullScreen) }
    var resizingVeil by remember { mutableStateOf(false) }
    var framesSinceResize by remember { mutableIntStateOf(0) }
    if (lastFullScreen != isFullScreen) {
        lastFullScreen = isFullScreen
        resizingVeil = true
        framesSinceResize = 0
    }
    val targetMetrics = remember(isFullScreen, config.screenWidthDp, config.screenHeightDp) {
        virtualDisplayMetrics(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi, isFullScreen)
    }
    val latestTarget by rememberUpdatedState(targetMetrics)
    LaunchedEffect(targetMetrics, textureViewRef) {
        val tv = textureViewRef ?: return@LaunchedEffect
        if (!tv.isAvailable) return@LaunchedEffect
        val (dw, dh, dpi) = targetMetrics
        tv.surfaceTexture?.setDefaultBufferSize(dw, dh)
        host.resize(dw, dh, dpi)
    }
    LaunchedEffect(resizingVeil) {
        if (resizingVeil) {
            // Brief settle window so YouTube finishes its new portrait/landscape layout
            // before fading back in (eliminates stretched/pillarboxed intermediate frames).
            delay(220)
            resizingVeil = false
        }
    }
    val veilAlpha by animateFloatAsState(
        targetValue = if (resizingVeil) 1f else 0f,
        animationSpec = if (resizingVeil) snap() else tween(220, easing = FastOutSlowInEasing),
        label = "tvResizeVeil"
    )
    LaunchedEffect(Unit) {
        // Fallback in case the embedded app is currently static and doesn't emit a new frame quickly.
        delay(140)
        if (!firstFrame) {
            firstFrame = true
            onSurfaceReady(true)
        }
    }
    DisposableEffect(Unit) {
        onDispose { onSurfaceReady(false) }
    }
    if (isFullScreen) {
        val window = checkNotNull(LocalActivity.current).window
        DisposableEffect(Unit) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            val previous = controller.systemBarsBehavior
            val bars = WindowInsetsCompat.Type.systemBars()
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(bars)
            onDispose {
                controller.systemBarsBehavior = previous
                controller.show(bars)
            }
        }
    }

    val revealOverlay = isFullScreen || firstFrame || error != null
    TvScreen(
        isFullScreen = isFullScreen,
        toggleFullScreen = toggleFullScreen,
        browse = browse,
        powerOff = powerOff,
        canFullscreen = error == null,
        onMenuOpen = { host.cancelTouch() },
        onOutsideTap = onOutsideTap?.let { callback ->
            {
                val snapshot = textureViewRef?.takeIf { it.isAvailable }
                    ?.getBitmap(TvScreenMesh.WIDTH, TvScreenMesh.HEIGHT)
                callback(snapshot)
            }
        },
        screenAlpha = if (revealOverlay) 1f else 0f
    ) {
        if (error != null) {
            Column(
                Modifier.fillMaxSize().padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    error,
                    color = Color.White,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
                if (onFallbackWeb != null) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onFallbackWeb,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                    ) {
                        Text("Use YouTube Web")
                    }
                }
            }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (revealOverlay) 1f else 0f },
                factory = { ctx ->
                    var ownedSurface: Surface? = null
                    TextureView(ctx).apply {
                        textureViewRef = this
                        layoutParams = ViewParams(ViewParams.MATCH_PARENT, ViewParams.MATCH_PARENT)
                        isOpaque = true
                        setOnTouchListener { view, event ->
                            host.forwardTouch(event, view.width, view.height)
                        }
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                val (dw, dh, dpi) = latestTarget
                                st.setDefaultBufferSize(dw, dh)
                                val s = Surface(st)
                                ownedSurface = s
                                host.attachSurface(s, dw, dh, dpi)
                            }

                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                                val (dw, dh, dpi) = latestTarget
                                st.setDefaultBufferSize(dw, dh)
                                host.resize(dw, dh, dpi)
                            }

                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                host.detachSurface(ownedSurface)
                                ownedSurface = null
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                                if (!firstFrame) {
                                    firstFrame = true
                                    onSurfaceReady(true)
                                }
                                if (resizingVeil) {
                                    framesSinceResize++
                                    if (framesSinceResize >= 2) resizingVeil = false
                                }
                            }
                        }
                    }
                }
            )
            if (veilAlpha > .01f) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background((if (isFullScreen) Color.Black else Color(0xff141416)).copy(alpha = veilAlpha))
                )
            }
        }
    }
}

/**
 * Standalone TvActivity host (used when launched via TvActivity directly).
 */
@Composable
internal fun TvSystemExperience(
    initialVideo: VideoLink?,
    openExternal: (String) -> Unit,
    dismiss: () -> Unit
) {
    val context = LocalContext.current
    val nativeYouTube = remember { TvAppSupport.installedYouTubeApp(context.packageManager) }
    var useWebFallback by remember { mutableStateOf(nativeYouTube == null) }
    var launchSeq by remember { mutableIntStateOf(0) }
    var userFullScreen by remember { mutableStateOf(false) }
    var loginFullScreen by remember { mutableStateOf(false) }
    var dismissedLoginFullScreen by remember { mutableStateOf(false) }
    val fullScreen = userFullScreen || (loginFullScreen && !dismissedLoginFullScreen)

    if (useWebFallback || nativeYouTube == null) {
        WatchPanel(
            initial = initialVideo,
            invalidShare = false,
            onTv = true,
            openExternal = openExternal,
            onFullScreenChange = {},
            dismiss = dismiss
        )
        return
    }

    val launchIntent = remember(launchSeq, nativeYouTube, initialVideo) {
        youtubeLaunchIntent(nativeYouTube, if (launchSeq == 0) initialVideo else null)
    }

    var error by remember { mutableStateOf<String?>(null) }
    val host = remember {
        TvVirtualDisplayHost(
            context = context,
            onDisplayEmpty = dismiss,
            onError = { error = it },
            onLoginScreenChanged = { requiresLogin ->
                if (!requiresLogin) dismissedLoginFullScreen = false
                loginFullScreen = requiresLogin
            }
        )
    }
    DisposableEffect(host) {
        onDispose { host.release() }
    }
    LaunchedEffect(launchIntent) {
        error = null
        host.launch(launchIntent)
    }
    BackHandler {
        when {
            userFullScreen && !loginFullScreen -> userFullScreen = false
            error != null -> dismiss()
            !host.sendBack() -> dismiss()
        }
    }

    TvVirtualOverlay(
        host = host,
        isFullScreen = fullScreen,
        error = error,
        toggleFullScreen = {
            if (fullScreen) {
                userFullScreen = false
                if (loginFullScreen) dismissedLoginFullScreen = true
            } else {
                userFullScreen = true
            }
        },
        browse = {
            userFullScreen = false
            loginFullScreen = false
            dismissedLoginFullScreen = false
            launchSeq++
        },
        powerOff = dismiss,
        onFallbackWeb = { useWebFallback = true }
    )
}

internal fun youtubeLaunchIntent(component: android.content.ComponentName, video: VideoLink?): Intent =
    if (video != null) {
        Intent(Intent.ACTION_VIEW, video.url.toUri())
            .setPackage(component.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    } else {
        Intent.makeMainActivity(component)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
    }

internal fun virtualDisplayMetrics(
    viewWidth: Int,
    viewHeight: Int,
    deviceDpi: Int = 320,
    isFullScreen: Boolean = false
): Triple<Int, Int, Int> {
    if (!isFullScreen) return Triple(TvScreenMesh.WIDTH, TvScreenMesh.HEIGHT, TvScreenMesh.DPI)
    if (viewWidth <= 0 || viewHeight <= 0) return Triple(1280, 720, 220)
    // Match exact device dimensions (even-aligned) so Fullscreen fills 100% of the TextureView 1:1.
    val w = (viewWidth / 2) * 2
    val h = (viewHeight / 2) * 2
    val dpi = deviceDpi.coerceIn(160, 480)
    return Triple(w.coerceAtLeast(320), h.coerceAtLeast(240), dpi)
}
