package com.example.dosezy.ui.theme

import android.app.Activity
import android.os.Build
import android.view.View
import android.view.Window
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

// Guard: Accessibility flag driving uniform high-contrast outlines across cards, buttons, search bars, and fields
val LocalStrongBorders = compositionLocalOf { false }

/**
 * Returns a uniform accessible [BorderStroke] when Strong Borders is enabled,
 * or [defaultBorder] (null by default) when disabled.
 */
@Composable
fun dosezyStrongBorder(
    color: Color = MaterialTheme.colorScheme.outline,
    width: Dp = 1.5.dp,
    alpha: Float = 0.6f,
    defaultBorder: BorderStroke? = null
): BorderStroke? {
    return if (LocalStrongBorders.current) {
        BorderStroke(width, color.copy(alpha = alpha))
    } else {
        defaultBorder
    }
}

/**
 * Returns unfocused border color for form and dropdown fields:
 * subtle 0.2f outline matching the medicine icon frame by default, or high-contrast 0.65f when Strong Borders is ON.
 */
@Composable
fun dosezyFieldUnfocusedBorderColor(isError: Boolean = false): Color {
    if (isError) return MaterialTheme.colorScheme.error
    return if (LocalStrongBorders.current) {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
    }
}

/**
 * Returns unfocused border color for search bars:
 * borderless (Transparent) by default, or uniform 0.6f outline when Strong Borders is ON.
 */
@Composable
fun dosezySearchBorderColor(): Color {
    return if (LocalStrongBorders.current) {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
    } else {
        Color.Transparent
    }
}

@Composable
fun DosezyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    strongBorders: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val configuration = LocalConfiguration.current
    val currentDensity = LocalDensity.current

    // Reference width of standard mobile displays (412dp - Pixel / Galaxy standard)
    val baselineWidthDp = 412f
    val currentWidthDp = configuration.screenWidthDp.toFloat()

    // Guard: Clamp density downscaling at 0.88f so narrow displays and split-screen panes preserve accessible >=48dp touch targets (#11)
    val scaleFactor = if (currentWidthDp in 1f..<baselineWidthDp) {
        (currentWidthDp / baselineWidthDp).coerceIn(0.88f, 1.0f)
    } else {
        1.0f
    }

    val customDensity = remember(currentDensity, scaleFactor) {
        Density(
            density = currentDensity.density * scaleFactor,
            // Guard: Respect OS accessibility fontScale (with 0.85f lower bound) so low-vision users get large text scaling
            fontScale = currentDensity.fontScale.coerceAtLeast(0.85f)
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        val navSurfaceArgb = colorScheme.surface.toArgb()
        SideEffect {
            val window = (view.context as? Activity)?.window
            window?.let {
                applyEdgeToEdgeSystemBarAppearance(
                    window = it,
                    decorView = view,
                    darkTheme = darkTheme,
                    navigationSurfaceColor = navSurfaceArgb
                )
            }
        }
    }

    CompositionLocalProvider(
        LocalDensity provides customDensity,
        LocalStrongBorders provides strongBorders
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}

/**
 * Configures system status and navigation bar appearance so edge-to-edge bottom bars
 * render without an OS contrast scrim over the 3-button Android navigation area across API 24-36.
 */
internal fun applyEdgeToEdgeSystemBarAppearance(
    window: Window,
    decorView: View,
    darkTheme: Boolean,
    navigationSurfaceColor: Int
) {
    val insetsController = WindowCompat.getInsetsController(window, decorView)
    insetsController.isAppearanceLightStatusBars = !darkTheme
    insetsController.isAppearanceLightNavigationBars = !darkTheme

    // Guard: Disable Android 10+ (API 29+) 3-button navigation contrast scrim so CustomNavigationBar surface color renders seamlessly in both light and dark themes
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        window.isNavigationBarContrastEnforced = false
    }

    // Guard: Keep navigation bar transparent on API 26-34 regardless of system vs in-app theme mismatch; on API 24-25 dark bar preserves white icon legibility
    if (Build.VERSION.SDK_INT in Build.VERSION_CODES.O..Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        @Suppress("DEPRECATION")
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
    } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        @Suppress("DEPRECATION")
        window.navigationBarColor = if (darkTheme) {
            navigationSurfaceColor
        } else {
            android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)
        }
    }
}