package dev.puppyos.home

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup.LayoutParams as ViewParams
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

internal class FullScreenVideo(val view: View, val exit: () -> Unit)

/** YouTube's mobile UI owns search, browsing and playback. No native JS bridge. */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
internal class YouTubePlayer(
    context: Context,
    startPage: String,
    history: Bundle?,
    private val video: VideoLink?,
    openExternal: (String) -> Unit,
    private val onFullScreen: (FullScreenVideo?) -> Unit,
    onNavigation: (String, Boolean) -> Unit,
    onProgress: (Int) -> Unit,
    onError: (String) -> Unit,
    private val onTv: Boolean = false
) : WebView(context) {
    private var fullScreenCallback: WebChromeClient.CustomViewCallback? = null
    private var released = false
    private var gone = false

    init {
        require(YouTubeSite.accepts(startPage))
        layoutParams = ViewParams(ViewParams.MATCH_PARENT, ViewParams.MATCH_PARENT)
        setBackgroundColor(if (video == null) Color.WHITE else Color.BLACK)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // A deliberate clip selection starts playback on the TV only.
            mediaPlaybackRequiresUserGesture = !onTv || video == null
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (released || gone) return true
                if (!request.isForMainFrame) return false
                val uri = request.url
                if (video == null && YouTubeSite.accepts(uri.toString())) {
                    if (!onTv || YouTube.parse(uri.toString()) == null) return false
                    onNavigation(uri.toString(), view.canGoBack())
                    return true
                }
                if (request.hasGesture() && uri.scheme == "https" && !uri.host.isNullOrBlank()) {
                    openExternal(uri.toString())
                }
                return true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (released || gone) return
                if (request.isForMainFrame || (video != null && request.url.path == "/iframe_api")) {
                    onError("Can’t reach YouTube. Check your connection and try again.")
                }
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                if (video == null && !released && !gone && url != null && YouTubeSite.accepts(url)) {
                    onNavigation(url, view.canGoBack())
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (released) return true
                gone = true
                endFullScreen()
                onError("The player stopped. Try loading the video again.")
                return true
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, progress: Int) {
                if (!released && video == null) onProgress(progress)
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                if (video == null || released || title == null) return
                // Only accept status codes, never executable commands or URLs.
                when (title) {
                    "YouTube video player" -> onProgress(100)
                    "yt-error-101", "yt-error-150" -> onError("YouTube blocked embedded playback. Open it in YouTube instead.")
                    "yt-error-100" -> onError("This video is private or unavailable.")
                    "yt-error-153" -> onError("YouTube couldn’t verify this player. Open it in YouTube instead.")
                    "yt-offline" -> onError("Can’t reach YouTube. Check your connection and try again.")
                    else -> if (title.startsWith("yt-error-")) onError("This video couldn’t play here. Try again or open YouTube.")
                }
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (released || gone || fullScreenCallback != null) {
                    callback.onCustomViewHidden()
                    return
                }
                fullScreenCallback = callback
                onFullScreen(FullScreenVideo(view, ::endFullScreen))
            }

            override fun onHideCustomView() {
                fullScreenCallback = null
                onFullScreen(null)
            }
        }
        if (video != null) {
            // Give the official iframe its own document with the application ID as Referer.
            val origin = "https://${context.packageName}"
            loadDataWithBaseURL("$origin/", playerPage(video, origin, onTv), "text/html", "UTF-8", null)
        } else if (history == null || restoreState(history) == null) {
            loadUrl(startPage)
        }
    }

    private fun endFullScreen() {
        val callback = fullScreenCallback ?: return
        fullScreenCallback = null
        onFullScreen(null)
        if (!gone) callback.onCustomViewHidden()
    }

    fun pauseVideo() {
        if (released || gone) return
        val pause = if (video == null) "document.querySelectorAll('video,audio').forEach(m => m.pause())"
            else "if (window.player && player.pauseVideo) player.pauseVideo()"
        evaluateJavascript(pause, null)
        onPause()
    }

    fun release() {
        if (released) return
        released = true
        endFullScreen()
        if (gone || !onTv) {
            if (!gone) stopLoading()
            destroy()
            return
        }
        // Pause first, then let YouTube tear down its media pipeline before
        // destroying the detached WebView. Tearing both down in the same frame
        // can crash the IO thread of the emulator's WebView during a stream.
        onResume()
        webChromeClient = null
        val main = Handler(Looper.getMainLooper())
        val dispose = Runnable { destroy() }
        webViewClient = object : WebViewClient() {
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                gone = true
                main.removeCallbacks(dispose)
                main.post(dispose)
                return true
            }
        }
        stopLoading()
        loadUrl("about:blank")
        main.postDelayed(dispose, 1_200)
    }
}

private fun playerPage(video: VideoLink, origin: String, autoplay: Boolean): String {
    require(Regex("[A-Za-z0-9_-]{11}").matches(video.id))
    return """
        <!doctype html>
        <html lang="en"><head>
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <style>
          html,body { margin:0; height:100%; background:#121819; overflow:hidden }
          #video { position:fixed; inset:0; width:100vw; height:100vh; border:0; display:block }
          div#video { display:grid; place-items:center; color:white; font:15px sans-serif }
        </style>
        </head><body>
        <div id="video">Loading YouTube…</div>
        <script>
          function onYouTubeIframeAPIReady() {
            window.player = new YT.Player('video', {
              width:'100%', height:'100%', videoId:'${video.id}',
              playerVars:{origin:'$origin', playsinline:1, controls:1, fs:1, autoplay:${if (autoplay) 1 else 0}, start:${video.startSeconds}},
              events:{
                onReady:function(){document.title='YouTube video player'},
                onError:function(e){document.title='yt-error-'+e.data}
              }
            });
          }
        </script>
        <script src="https://www.youtube.com/iframe_api" onerror="document.title='yt-offline'"></script>
        </body></html>
    """.trimIndent()
}
