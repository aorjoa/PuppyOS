package dev.pettyos.home

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

// Keep the native controls and their insets. Explicit light/dark styles prevent
// Android from inserting its three-button contrast scrim over the artwork.
internal fun ComponentActivity.enablePettyNavigation(overRoom: Boolean = false) {
    val clear = Color.TRANSPARENT
    enableEdgeToEdge(navigationBarStyle = if (overRoom) SystemBarStyle.dark(clear)
        else SystemBarStyle.light(clear, clear))
}
