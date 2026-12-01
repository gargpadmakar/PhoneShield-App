package com.padmakar.phonesehield.ui.components

import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * In-window full-screen overlay state hosted inside MainActivity's edge-to-edge root Box.
 * Rendering full-screen screens here instead of android.app.Dialog avoids OEM DialogWindow
 * inset bugs where `WindowInsets.safeDrawing` fails to include bottom 3-button / gesture bars.
 */
class FullScreenOverlayState {
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)
}

val LocalFullScreenOverlay = staticCompositionLocalOf<FullScreenOverlayState?> { null }

@Composable
fun EdgeToEdgeFullScreenDialog(
    onDismissRequest: () -> Unit,
    content: @Composable () -> Unit,
) {
    val overlayHost = LocalFullScreenOverlay.current
    if (overlayHost != null) {
        val latestOnDismiss by rememberUpdatedState(onDismissRequest)
        val latestContent by rememberUpdatedState(content)

        DisposableEffect(overlayHost) {
            overlayHost.content = {
                BackHandler(enabled = true) {
                    latestOnDismiss()
                }
                latestContent()
            }
            onDispose {
                overlayHost.content = null
            }
        }
        return
    }

    val isDarkBackground = MaterialTheme.colorScheme.background.luminance() < 0.5f

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val view = LocalView.current
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                @Suppress("DEPRECATION")
                window.statusBarColor = AndroidColor.TRANSPARENT
                @Suppress("DEPRECATION")
                window.navigationBarColor = AndroidColor.TRANSPARENT
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode =
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                            } else {
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                            }
                    }
                }
                val controller = WindowInsetsControllerCompat(window, view)
                controller.isAppearanceLightStatusBars = !isDarkBackground
                controller.isAppearanceLightNavigationBars = !isDarkBackground
                ViewCompat.requestApplyInsets(view)
            }
        }
        content()
    }
}
