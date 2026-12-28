package me.d3sox.pdfwallet.ui.theme

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect

// same as the androidx.activity defaults
private val LIGHT_NAVIGATION_BAR_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DARK_NAVIGATION_BAR_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)

/** Keeps the icons of the system bars readable when the app's theme differs from the system's. */
@Composable
fun SystemBarColors(darkTheme: Boolean) {
    val activity = LocalActivity.current as ComponentActivity
    DisposableEffect(darkTheme) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                lightScrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT,
            ) { darkTheme },
            // the scrim keeps the navigation bar icons readable before Android 8,
            // which can't draw dark navigation bar icons
            navigationBarStyle = SystemBarStyle.auto(
                lightScrim = LIGHT_NAVIGATION_BAR_SCRIM,
                darkScrim = DARK_NAVIGATION_BAR_SCRIM,
            ) { darkTheme },
        )
        onDispose {}
    }
}
