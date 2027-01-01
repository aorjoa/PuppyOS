package dev.puppyos.home

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.core.net.toUri

/** A transparent window over the 3D room. Keeping the TV in its own process
 * prevents a native WebView failure from restarting the home screen. */
class TvActivity : ComponentActivity() {
    companion object {
        private const val EXTRA_VIDEO_URL = "video_url"

        internal fun intent(context: Context, video: VideoLink? = null): Intent =
            Intent(context, TvActivity::class.java).apply {
                if (video != null) putExtra(EXTRA_VIDEO_URL, video.url)
            }

        init {
            // The launcher also uses WebView. Android requires distinct profiles.
            WebView.setDataDirectorySuffix("tv")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enablePuppyNavigation(overRoom = true)
        val initial = intent.getStringExtra(EXTRA_VIDEO_URL)
            ?.takeIf { it.length <= MAX_SHARE_LENGTH }
            ?.let(YouTube::parse)
        val useVirtualApps = TvAppSupport.isAvailable(this)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xff205868))) {
                BackHandler { finish() }
                if (useVirtualApps) {
                    TvSystemExperience(
                        initialVideo = initial,
                        openExternal = ::openExternal,
                        dismiss = ::finish
                    )
                } else {
                    WatchPanel(initial, false, onTv = true, openExternal = ::openExternal,
                        onFullScreenChange = {}, dismiss = ::finish)
                }
            }
        }
    }

    private fun openExternal(url: String) {
        val view = Intent(Intent.ACTION_VIEW, url.toUri())
        if (YouTubeSite.accepts(url)) {
            view.setPackage(YouTubeSite.appPackage)
            if (view.resolveActivity(packageManager) == null) view.setPackage(null)
        }
        try {
            startActivity(view)
            finish()
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "App is unavailable", Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, "Android blocked this app", Toast.LENGTH_SHORT).show()
        }
    }
}
