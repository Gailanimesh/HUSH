package com.silentzone.ui.theme

import android.app.Activity
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class AppThemeMode { SYSTEM, LIGHT, DARK }

private val DarkScheme = darkColorScheme(
    primary = LilacGlow,
    onPrimary = Velvet,
    primaryContainer = LilacDeep,
    onPrimaryContainer = LilacGlow,
    secondary = BrassGlow,
    onSecondary = Velvet,
    secondaryContainer = BrassDeep,
    onSecondaryContainer = BrassGlow,
    tertiary = BrassGlow,
    background = Velvet,
    onBackground = Chalk,
    surface = Velvet,
    onSurface = Chalk,
    surfaceVariant = PlumRaised,
    onSurfaceVariant = Dusk,
    surfaceContainerLowest = Velvet,
    surfaceContainerLow = Plum,
    surfaceContainer = Plum,
    surfaceContainerHigh = PlumRaised,
    surfaceContainerHighest = PlumRaised,
    outline = Seam,
    outlineVariant = Seam,
    error = EmberGlow,
    onError = Velvet,
    errorContainer = EmberDeep,
    onErrorContainer = EmberGlow,
    inverseSurface = Chalk,
    inverseOnSurface = Velvet,
    scrim = Velvet
)

private val LightScheme = lightColorScheme(
    primary = LilacInk,
    onPrimary = Paper,
    primaryContainer = LilacWash,
    onPrimaryContainer = LilacInk,
    secondary = BrassInk,
    onSecondary = Paper,
    secondaryContainer = BrassWash,
    onSecondaryContainer = BrassInk,
    tertiary = BrassInk,
    background = Mist,
    onBackground = Ink,
    surface = Mist,
    onSurface = Ink,
    surfaceVariant = PaperRaised,
    onSurfaceVariant = Slate,
    surfaceContainerLowest = Paper,
    surfaceContainerLow = Paper,
    surfaceContainer = Paper,
    surfaceContainerHigh = PaperRaised,
    surfaceContainerHighest = PaperRaised,
    outline = Thread,
    outlineVariant = Thread,
    error = EmberInk,
    onError = Paper,
    errorContainer = EmberWash,
    onErrorContainer = EmberInk,
    inverseSurface = Ink,
    inverseOnSurface = Mist,
    scrim = Ink
)

/*
 * Radii carry hierarchy: the hero panel is the softest (32), grouped lists 24, sheets 28,
 * controls fully round. Nothing shares one default radius.
 */
private val HushShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

/** True when the user turned animations off (Settings › Accessibility › Remove animations). */
val LocalReduceMotion = staticCompositionLocalOf { false }

@Composable
fun HushTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    val context = LocalContext.current
    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    CompositionLocalProvider(
        LocalHushColors provides if (dark) DarkHushColors else LightHushColors,
        LocalReduceMotion provides reduceMotion
    ) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = HushTypography,
            shapes = HushShapes,
            content = content
        )
    }
}

object Hush {
    val colors: HushColors
        @Composable @ReadOnlyComposable get() = LocalHushColors.current
}
