package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.example.domain.model.AccentPreset
import com.example.domain.model.ThemeMode

val VybeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

val LocalAnimationsEnabled = staticCompositionLocalOf { true }

@Composable
fun VybeTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentPreset: AccentPreset = AccentPreset.ELECTRIC_BLUE,
    animationsEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val isAmoled = themeMode == ThemeMode.AMOLED
    val darkTheme = when (themeMode) {
        ThemeMode.AMOLED -> true
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (darkTheme) {
        val bg = if (isAmoled) AmoledBg else GraphiteBg
        val surface = if (isAmoled) AmoledSurface else GraphiteSurface
        val surfaceLow = if (isAmoled) AmoledSurfaceLow else GraphiteSurfaceLow
        val surfaceContainer = if (isAmoled) AmoledSurfaceContainer else GraphiteSurfaceContainer
        val surfaceHigh = if (isAmoled) AmoledSurfaceHigh else GraphiteSurfaceHigh
        val surfaceHighest = if (isAmoled) AmoledSurfaceHighest else GraphiteSurfaceHighest
        val outline = if (isAmoled) AmoledOutline else GraphiteOutline
        val divider = if (isAmoled) AmoledDivider else GraphiteDivider
        darkColorScheme(
            primary = accentPreset.darkPrimary,
            onPrimary = accentPreset.onPrimaryDark,
            primaryContainer = accentPreset.darkContainer,
            onPrimaryContainer = TextPrimaryDark,
            secondary = accentPreset.darkPrimary.copy(alpha = 0.85f),
            onSecondary = accentPreset.onPrimaryDark,
            secondaryContainer = surfaceHigh,
            onSecondaryContainer = TextPrimaryDark,
            tertiary = accentPreset.darkPrimary,
            background = bg,
            onBackground = TextPrimaryDark,
            surface = surface,
            onSurface = TextPrimaryDark,
            surfaceVariant = surfaceContainer,
            onSurfaceVariant = TextSecondaryDark,
            surfaceContainerLowest = bg,
            surfaceContainerLow = surfaceLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceHigh,
            surfaceContainerHighest = surfaceHighest,
            outline = outline,
            outlineVariant = divider,
            error = ErrorDark,
            onError = Color.White,
        )
    } else {
        lightColorScheme(
            primary = accentPreset.lightPrimary,
            onPrimary = accentPreset.onPrimaryLight,
            primaryContainer = accentPreset.lightContainer,
            onPrimaryContainer = Color(0xFF0A1D3D),
            secondary = accentPreset.lightPrimary,
            onSecondary = accentPreset.onPrimaryLight,
            secondaryContainer = StudioLightSurfaceContainer,
            onSecondaryContainer = TextPrimaryLight,
            tertiary = accentPreset.lightPrimary,
            background = StudioLightBg,
            onBackground = TextPrimaryLight,
            surface = StudioLightSurface,
            onSurface = TextPrimaryLight,
            surfaceVariant = StudioLightSurfaceContainer,
            onSurfaceVariant = TextSecondaryLight,
            surfaceContainerLowest = StudioLightSurface,
            surfaceContainerLow = StudioLightBg,
            surfaceContainer = StudioLightSurfaceContainer,
            surfaceContainerHigh = StudioLightSurfaceHigh,
            surfaceContainerHighest = StudioLightOutline,
            outline = StudioLightOutline,
            outlineVariant = StudioLightDivider,
            error = ErrorLight,
            onError = Color.White,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalAnimationsEnabled provides animationsEnabled) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VybeTypography,
            shapes = VybeShapes,
            content = content,
        )
    }
}
