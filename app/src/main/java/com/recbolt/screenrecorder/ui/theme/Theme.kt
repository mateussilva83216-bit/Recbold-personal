package com.recbolt.screenrecorder.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val RecBoltPurpleBlackScheme = darkColorScheme(
    primary = ElectricPurple,
    onPrimary = Color.White,
    primaryContainer = ElevatedViolet,
    onPrimaryContainer = SoftLavender,
    secondary = BrightViolet,
    onSecondary = Color.White,
    secondaryContainer = DarkVioletCard,
    onSecondaryContainer = CrispWhite,
    tertiary = SoftLavender,
    onTertiary = ObsidianBlack,
    background = ObsidianBlack,
    onBackground = CrispWhite,
    surface = MidnightSurface,
    onSurface = CrispWhite,
    surfaceVariant = DarkVioletCard,
    onSurfaceVariant = MutedLavenderGrey,
    outline = SubtleVioletBorder,
    outlineVariant = Color(0xFF251D3D),
    error = ErrorRed,
    onError = Color.White
)

@Composable
fun RecBoltScreenRecorderTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                window.statusBarColor = ObsidianBlack.toArgb()
                window.navigationBarColor = ObsidianBlack.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
        }
    }

    MaterialTheme(
        colorScheme = RecBoltPurpleBlackScheme,
        typography = Typography,
        content = content
    )
}