package com.silentzone.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/*
 * Hush palette — "house lights down".
 * The places Hush quiets are cinemas, chapels, libraries and meeting rooms: velvet seats,
 * brass fittings, low light. Lilac marks "quiet", brass marks "arrival", ember marks problems.
 */

// Dark
internal val Velvet = Color(0xFF15111B)
internal val Plum = Color(0xFF201A28)
internal val PlumRaised = Color(0xFF2A2234)
internal val Seam = Color(0xFF3A3046)
internal val Chalk = Color(0xFFF2ECF5)
internal val Dusk = Color(0xFFA699B3)
internal val LilacGlow = Color(0xFFC9B8FF)
internal val LilacDeep = Color(0xFF2C2242)
internal val BrassGlow = Color(0xFFE6B565)
internal val BrassDeep = Color(0xFF3A2C14)
internal val EmberGlow = Color(0xFFFF8B7B)
internal val EmberDeep = Color(0xFF45201C)

// Light
internal val Mist = Color(0xFFF4F1F6)
internal val Paper = Color(0xFFFFFFFF)
internal val PaperRaised = Color(0xFFF9F7FA)
internal val Thread = Color(0xFFE3DCE8)
internal val Ink = Color(0xFF1B1421)
internal val Slate = Color(0xFF6E6278)
internal val LilacInk = Color(0xFF5B3FCF)
internal val LilacWash = Color(0xFFECE6FF)
internal val BrassInk = Color(0xFF8A5A0B)
internal val BrassWash = Color(0xFFF8EDD8)
internal val EmberInk = Color(0xFFB93A2A)
internal val EmberWash = Color(0xFFFBE5E1)

/** Semantic roles Material's scheme has no slot for. */
@Immutable
data class HushColors(
    val quiet: Color,
    val onQuiet: Color,
    val quietContainer: Color,
    val arrival: Color,
    val onArrival: Color,
    val arrivalContainer: Color,
    val alert: Color,
    val alertContainer: Color,
    /** Separates rows and fields. Too faint to be the only edge of a control. */
    val hairline: Color,
    val raised: Color,
    /**
     * The recessed fill behind a choice: the segmented track, a slider's inactive track. It is
     * translucent, so it reads one step deeper on the page and on sheets alike (about 1.25:1).
     */
    val track: Color,
    /**
     * The outline of a control that must be found without its fill, such as an unselected chip.
     * At least 3:1 against the page and sheets in both themes, unlike [hairline].
     */
    val edge: Color,
    val isDark: Boolean
)

internal val DarkHushColors = HushColors(
    quiet = LilacGlow,
    onQuiet = Velvet,
    quietContainer = LilacDeep,
    arrival = BrassGlow,
    onArrival = Velvet,
    arrivalContainer = BrassDeep,
    alert = EmberGlow,
    alertContainer = EmberDeep,
    hairline = Seam,
    raised = PlumRaised,
    track = Chalk.copy(alpha = 0.1f),
    edge = Dusk.copy(alpha = 0.75f),
    isDark = true
)

internal val LightHushColors = HushColors(
    quiet = LilacInk,
    onQuiet = Paper,
    quietContainer = LilacWash,
    arrival = BrassInk,
    onArrival = Paper,
    arrivalContainer = BrassWash,
    alert = EmberInk,
    alertContainer = EmberWash,
    hairline = Thread,
    raised = PaperRaised,
    track = Ink.copy(alpha = 0.1f),
    edge = Slate.copy(alpha = 0.75f),
    isDark = false
)

val LocalHushColors = staticCompositionLocalOf { DarkHushColors }
