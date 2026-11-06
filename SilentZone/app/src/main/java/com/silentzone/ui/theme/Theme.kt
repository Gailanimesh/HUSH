package com.silentzone.ui.theme

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color.TRANSPARENT
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

enum class AppThemeMode { SYSTEM, LIGHT, DARK }

/** Whether this mode draws Hush dark, given whether the system is dark. */
fun AppThemeMode.isDark(systemDark: Boolean): Boolean = when (this) {
    AppThemeMode.SYSTEM -> systemDark
    AppThemeMode.DARK -> true
    AppThemeMode.LIGHT -> false
}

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
    inversePrimary = LilacInk, // the snackbar's action, on the Chalk snackbar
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
    inversePrimary = LilacGlow, // the snackbar's action, on the Ink snackbar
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

// Behind 3-button and 2-button navigation on Android 8–9, which draw no contrast scrim of their own:
// the same strength as androidx's defaults, in Hush's own tones.
private val LightNavigationScrim = Mist.copy(alpha = 0.9f).toArgb()
private val DarkNavigationScrim = Velvet.copy(alpha = 0.5f).toArgb()

/**
 * [navigationBarScrim] keeps a scrim behind button navigation so its icons stay legible over
 * content that scrolls under it. A screen that is one flat colour edge to edge can turn it off.
 */
@Composable
fun HushTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    navigationBarScrim: Boolean = true,
    content: @Composable () -> Unit
) {
    val dark = themeMode.isDark(isSystemInDarkTheme())
    val reduceMotion = rememberReduceMotion()

    // The bars follow Hush's theme, not the system's: both the icons and, on Android 8–9, the
    // navigation bar's scrim, which enableEdgeToEdge() otherwise picks from the system theme.
    val view = LocalView.current
    if (!view.isInEditMode) {
        val activity = view.context.findActivity()
        DisposableEffect(activity, dark, navigationBarScrim) {
            activity?.enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.auto(TRANSPARENT, TRANSPARENT) { dark },
                navigationBarStyle = when {
                    navigationBarScrim -> SystemBarStyle.auto(LightNavigationScrim, DarkNavigationScrim) { dark }
                    dark -> SystemBarStyle.dark(TRANSPARENT)
                    else -> SystemBarStyle.light(TRANSPARENT, TRANSPARENT)
                }
            )
            onDispose { }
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

/**
 * The page colour, for the window behind Compose. It shows for a moment whenever the activity is
 * recreated (rotation, fold, resize), so it must follow Hush's theme, not the system's.
 */
fun windowBackground(dark: Boolean): Color = if (dark) DarkScheme.background else LightScheme.background

object Hush {
    val colors: HushColors
        @Composable @ReadOnlyComposable get() = LocalHushColors.current
}

private tailrec fun Context.findActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
