package org.daemonlogic.scry.ui.theme

/**
 * The app theme: colour scheme plus light/dark handling.
 *
 * Every screen is wrapped in this so styling never drifts between screens.
 *
 * Spec Ref: §39 User Interface
 */

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme =
    darkColorScheme(
        primary = BrandAccent,
        onPrimary = Color(0xFF003919),
        primaryContainer = PrimaryContainerTone,
        onPrimaryContainer = OnPrimaryContainerTone,
        secondary = BrandBearish,
        onSecondary = Color(0xFF5D170D),
        secondaryContainer = SecondaryContainerTone,
        onSecondaryContainer = OnSecondaryContainerTone,
        tertiary = BrandAmber,
        onTertiary = Color(0xFF402D00),
        tertiaryContainer = Color(0xFFEDBD56),
        onTertiaryContainer = Color(0xFF684C00),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        background = BrandDark,
        onBackground = TextPrimary,
        surface = BrandSurface,
        onSurface = TextPrimary,
        surfaceVariant = BrandBorder,
        onSurfaceVariant = TextSecondary,
        outline = OutlineStrong,
        outlineVariant = OutlineVariant,
        surfaceDim = SurfaceDim,
        surfaceBright = Color(0xFF333B34),
        surfaceContainerLowest = SurfaceContainerLowest,
        surfaceContainerLow = SurfaceContainerLow,
        surfaceContainer = SurfaceContainerTone,
        surfaceContainerHigh = SurfaceContainerHigh,
        surfaceContainerHighest = SurfaceContainerHighest,
    )

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false, // Keep high-contrast institutional dark palette
    content: @Composable () -> Unit,
) {
    val colorScheme = DarkColorScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = BrandDark.toArgb()
            window.navigationBarColor = BrandDark.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = false
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}
