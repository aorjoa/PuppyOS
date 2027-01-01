package dev.puppyos.home

import android.graphics.Color
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

// Keep the native controls and their insets. Explicit light/dark styles and disabling
// system contrast enforcement prevent Android from flashing a dark scrim over the bar.
internal fun ComponentActivity.enablePuppyNavigation(overRoom: Boolean = false) {
    val clear = Color.TRANSPARENT
    enableEdgeToEdge(navigationBarStyle = if (overRoom) SystemBarStyle.dark(clear)
        else SystemBarStyle.light(clear, clear))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        window.isNavigationBarContrastEnforced = false
    }
}
