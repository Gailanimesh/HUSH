package com.silentzone.ui.dashboard

import android.location.Location
import android.media.AudioManager
import androidx.compose.animation.Animatable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.silentzone.data.model.TravelAlarm
import com.silentzone.location.ProximityPolicy
import com.silentzone.sound.ZoneSoundMode
import com.silentzone.ui.components.GlyphMode
import com.silentzone.ui.components.HushPrimaryButton
import com.silentzone.ui.components.RouteGlyph
import com.silentzone.ui.components.SoundGlyph
import com.silentzone.ui.components.glyphModeFor
import com.silentzone.ui.permission.Readiness
import com.silentzone.ui.theme.AppThemeMode
import com.silentzone.ui.theme.FigureStyle
import com.silentzone.ui.theme.Hush
import com.silentzone.ui.theme.LocalReduceMotion
import com.silentzone.ui.theme.MotionDuration
import com.silentzone.ui.theme.MotionEasing
import com.silentzone.ui.theme.hushExpandIn
import com.silentzone.ui.theme.hushFadeThrough
import com.silentzone.ui.theme.hushShrinkOut
import com.silentzone.ui.theme.hushTween
import com.silentzone.ui.theme.settlingSize

private val HeroShape = RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp)

internal enum class HeroKind { QUIET, DND, SILENT, VIBRATE, RINGER }

/**
 * What the hero says. Only a new [kind] animates the words; a new name or count just updates. The
 * detail also swaps when a [caution] about setup appears or goes.
 */
internal data class HeroCopy(val kind: HeroKind, val headline: String, val detail: String, val caution: Readiness? = null)

internal fun heroCopy(
    sound: SoundState,
    activeZones: Int,
    readiness: Readiness = Readiness.READY,
    tripArmed: Boolean = false
): HeroCopy {
    val quiet = sound.quietZones
    if (quiet.isNotEmpty()) {
        val first = quiet.first()
        // The name has the headline to itself; how many more places are quiet goes below, where an
        // ellipsis can't cut it off.
        val more = when (val others = quiet.size - 1) {
            0 -> ""
            1 -> " Also quiet at 1 more place."
            else -> " Also quiet at $others more places."
        }
        return HeroCopy(
            HeroKind.QUIET,
            "Quiet at ${first.name}",
            "${ZoneSoundMode.getLabel(first.targetMode)} until you leave.$more Your earlier settings come back after."
        )
    }
    val (kind, headline) = when {
        sound.dndOn -> HeroKind.DND to "Do Not Disturb is on"
        sound.ringerMode == AudioManager.RINGER_MODE_SILENT -> HeroKind.SILENT to "Your phone is silent"
        sound.ringerMode == AudioManager.RINGER_MODE_VIBRATE -> HeroKind.VIBRATE to "On vibrate"
        else -> HeroKind.RINGER to "Ringer on"
    }
    val watching = activeZones > 0 || tripArmed
    // Never promise what Hush can't do: say plainly when setup below blocks it.
    val caution = readiness.takeIf { watching && it != Readiness.READY }
    val detail = when {
        caution == Readiness.PAUSED ->
            "Paused. Hush can't watch your places or trips until you finish the step below."
        caution == Readiness.AT_RISK ->
            "Your phone may stop Hush in the background. Finish the step below so places and trips keep working."
        activeZones == 1 -> "Hush will quiet it at your saved place."
        activeZones > 1 -> "Hush will quiet it at $activeZones saved places."
        else -> "Save a place and Hush will quiet your phone whenever you're there."
    }
    return HeroCopy(kind, headline, detail, caution)
}

/**
 * A colour that eases to [target] on the hero's 700 ms clock when the phone's state changes, but
 * changes at once with the theme, so it never lags behind the text drawn over it.
 */
@Composable
internal fun animateStateColor(target: Color): State<Color> {
    val color = remember(Hush.colors.isDark) { Animatable(target) }
    val spec = hushTween<Color>(MotionDuration.Hero)
    LaunchedEffect(color, target) { color.animateTo(target, spec) }
    return color.asState()
}

/** Lets an item's background run past the list's side padding, out to the window's edges. */
private fun Modifier.bleed(padding: PaddingValues): Modifier = layout { measurable, constraints ->
    val left = padding.calculateLeftPadding(layoutDirection).roundToPx()
    val right = padding.calculateRightPadding(layoutDirection).roundToPx()
    val width = constraints.maxWidth + left + right
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-left, 0) }
}

/**
 * The phone's sound, stated. The glyph's fold conducts every change: its colour, the panel behind
 * it and the words all move on the same 700 ms clock. The panel runs to the window's edges; its
 * content keeps to the safe area and the content column.
 */
@Composable
internal fun HeroPanel(
    sound: SoundState,
    activeZones: Int,
    readiness: Readiness,
    trip: TravelAlarm?,
    ringingTrip: TravelAlarm?,
    location: Location?,
    themeMode: AppThemeMode,
    background: State<Color>,
    compact: Boolean,
    columnPadding: PaddingValues,
    topInsets: WindowInsets,
    motion: HomeMotion,
    onCycleTheme: () -> Unit,
    onRestoreSound: () -> Unit,
    onStopAlarm: () -> Unit,
    onOpenTrips: () -> Unit
) {
    val colors = Hush.colors
    val quiet = sound.quietZones.isNotEmpty()
    val copy = heroCopy(sound, activeZones, readiness, tripArmed = trip != null)
    val glyphColor = animateStateColor(if (quiet) colors.quiet else MaterialTheme.colorScheme.onSurface)
    val glyphMode = if (motion.glyphWaiting) GlyphMode.QUIET else glyphModeFor(sound.ringerMode, quiet || sound.dndOn)
    val largeText = LocalDensity.current.fontScale > 1.3f
    val headlineStyle = if (compact || largeText) MaterialTheme.typography.displaySmall else MaterialTheme.typography.displayMedium
    val gap = if (compact) 12.dp else 16.dp

    Column(
        Modifier
            .bleed(columnPadding)
            .drawWithCache {
                val outline = HeroShape.createOutline(size, layoutDirection, this)
                onDrawBehind { drawOutline(outline, background.value) }
            }
            .padding(columnPadding)
            .windowInsetsPadding(topInsets.only(WindowInsetsSides.Top))
            .padding(start = 24.dp, end = 12.dp, top = 4.dp, bottom = if (compact) 16.dp else 28.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Hush",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).semantics { heading() }
            )
            ThemeButton(themeMode, onCycleTheme)
        }
        if (compact) {
            // Short windows: the glyph sits beside the words, so the tabs and lists stay in view.
            Spacer(Modifier.height(4.dp))
            Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                SoundGlyph(glyphMode, { glyphColor.value }, Modifier.size(width = 64.dp, height = 40.dp))
                Spacer(Modifier.width(16.dp))
                HeroHeadline(copy, headlineStyle, Modifier.weight(1f).introRise(motion, 0))
            }
        } else {
            Spacer(Modifier.height(28.dp))
            SoundGlyph(glyphMode, { glyphColor.value }, Modifier.size(width = 96.dp, height = 60.dp))
            Spacer(Modifier.height(18.dp))
            HeroHeadline(copy, headlineStyle, Modifier.padding(end = 12.dp).introRise(motion, 0))
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.padding(end = 12.dp).introRise(motion, 0)) {
            HeroDetail(copy)
            AnimatedVisibility(visible = quiet, enter = hushExpandIn(), exit = hushShrinkOut(), label = "restore") {
                Column {
                    Spacer(Modifier.height(gap))
                    OutlinedButton(
                        onClick = onRestoreSound,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, colors.quiet.copy(alpha = 0.5f))
                    ) {
                        Text("Restore sound now", color = colors.quiet)
                    }
                }
            }
            HeroTrip(
                trip = ringingTrip ?: trip,
                ringing = ringingTrip != null,
                location = location,
                gap = gap + 4.dp,
                onStop = onStopAlarm,
                onOpen = onOpenTrips
            )
        }
    }
}

@Composable
private fun ThemeButton(mode: AppThemeMode, onClick: () -> Unit) {
    val swap = fadeIn(hushTween(MotionDuration.Medium, MotionEasing.EmphasizedDecelerate)) togetherWith
        fadeOut(hushTween(MotionDuration.Quick, MotionEasing.EmphasizedAccelerate))
    val turn = hushTween<Float>(MotionDuration.Medium, MotionEasing.Standard)
    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = "Appearance: ${mode.name.lowercase()}. Tap to change." }
    ) {
        // The new icon turns in as the old one turns away.
        AnimatedContent(mode, transitionSpec = { swap }, label = "themeIcon") { shown ->
            val rotation by transition.animateFloat(transitionSpec = { turn }, label = "turn") { state ->
                when (state) {
                    EnterExitState.PreEnter -> -90f
                    EnterExitState.Visible -> 0f
                    EnterExitState.PostExit -> 90f
                }
            }
            Icon(
                when (shown) {
                    AppThemeMode.SYSTEM -> Icons.Filled.BrightnessAuto
                    AppThemeMode.DARK -> Icons.Filled.DarkMode
                    AppThemeMode.LIGHT -> Icons.Filled.LightMode
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer { rotationZ = rotation }
            )
        }
    }
}

private val HeroTextRise = 8.dp

/** The hero's words change with the phone: the old ones lift away, then the new ones rise into place. */
@Composable
private fun heroTextSwap(): ContentTransform {
    val rise = with(LocalDensity.current) { HeroTextRise.roundToPx() }
    val fadeInSpec = hushTween<Float>(MotionDuration.FadeThroughIn, MotionEasing.EmphasizedDecelerate, MotionDuration.FadeThroughOut)
    val slideInSpec = hushTween<IntOffset>(MotionDuration.FadeThroughIn, MotionEasing.EmphasizedDecelerate, MotionDuration.FadeThroughOut)
    val fadeOutSpec = hushTween<Float>(MotionDuration.FadeThroughOut, MotionEasing.EmphasizedAccelerate)
    val slideOutSpec = hushTween<IntOffset>(MotionDuration.FadeThroughOut, MotionEasing.EmphasizedAccelerate)
    return (
        (fadeIn(fadeInSpec) + slideInVertically(slideInSpec) { rise }) togetherWith
            (fadeOut(fadeOutSpec) + slideOutVertically(slideOutSpec) { -rise })
        ).settlingSize()
}

@Composable
private fun HeroHeadline(copy: HeroCopy, style: TextStyle, modifier: Modifier = Modifier) {
    val swap = heroTextSwap()
    AnimatedContent(
        targetState = copy,
        // A polite live region holding only the current words, so TalkBack says each change once.
        modifier = modifier.clearAndSetSemantics {
            text = AnnotatedString(copy.headline)
            liveRegion = LiveRegionMode.Polite
        },
        transitionSpec = { swap },
        contentKey = { it.kind },
        label = "headline"
    ) { shown ->
        Text(
            shown.headline,
            style = style,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun HeroDetail(copy: HeroCopy) {
    val swap = heroTextSwap()
    AnimatedContent(targetState = copy, transitionSpec = { swap }, contentKey = { it.kind to it.caution }, label = "detail") { shown ->
        Text(shown.detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private data class ShownTrip(val trip: TravelAlarm, val ringing: Boolean)

/** The armed or ringing trip, unfolding under the hero's words when a trip starts and folding away after. */
@Composable
private fun HeroTrip(trip: TravelAlarm?, ringing: Boolean, location: Location?, gap: Dp, onStop: () -> Unit, onOpen: () -> Unit) {
    val swap = hushFadeThrough().settlingSize(clip = true)
    AnimatedContent(
        targetState = trip?.let { ShownTrip(it, ringing) },
        transitionSpec = { swap },
        contentKey = { it?.trip?.id },
        label = "trip"
    ) { shown ->
        if (shown != null) {
            Column {
                Spacer(Modifier.height(gap))
                TripStrip(shown.trip, shown.ringing, location, onStop, onOpen)
            }
        }
    }
}

/** Below this width, or with large text, the distance goes under the name instead of squeezing it. */
private val TripStripStackBelow = 300.dp

internal fun tripStripStacked(width: Dp, fontScale: Float): Boolean = width < TripStripStackBelow || fontScale > 1.3f

/** Half a breath of the ringing strip; a full one matches the lock-screen ripple's 2.4 s. */
private const val BREATH_MILLIS = 1200

@Composable
private fun TripStrip(trip: TravelAlarm, ringing: Boolean, location: Location?, onStop: () -> Unit, onOpen: () -> Unit) {
    val colors = Hush.colors
    val reduceMotion = LocalReduceMotion.current
    val distance = remember(location, trip.latitude, trip.longitude) {
        location?.let {
            val d = FloatArray(1)
            Location.distanceBetween(it.latitude, it.longitude, trip.latitude, trip.longitude, d)
            d[0]
        }
    }
    // While the alarm rings, the strip breathes like the lock-screen ripple; under reduce motion it holds still.
    val breath = if (ringing && !reduceMotion) {
        rememberInfiniteTransition(label = "arriving").animateFloat(
            initialValue = 1f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(tween(BREATH_MILLIS, easing = MotionEasing.Standard), RepeatMode.Reverse),
            label = "breath"
        )
    } else {
        null
    }
    val container = colors.arrivalContainer
    val shape = MaterialTheme.shapes.small
    val labelSwap = hushFadeThrough()
    val actionSwap = hushFadeThrough().settlingSize()
    val figure = FigureStyle.copy(
        fontSize = MaterialTheme.typography.displaySmall.fontSize,
        lineHeight = MaterialTheme.typography.displaySmall.lineHeight
    )

    // Surface's own onClick keeps the press ripple inside the rounded corners.
    Surface(
        onClick = onOpen,
        shape = shape,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .drawWithCache {
                val outline = shape.createOutline(size, layoutDirection, this)
                onDrawBehind { drawOutline(outline, container, alpha = breath?.value ?: 1f) }
            }
    ) {
        BoxWithConstraints {
            val stacked = tripStripStacked(maxWidth, LocalDensity.current.fontScale)
            val action: @Composable () -> Unit = {
                AnimatedContent(ringing, transitionSpec = { actionSwap }, label = "tripAction") { isRinging ->
                    when {
                        isRinging -> HushPrimaryButton(
                            text = "Stop",
                            onClick = onStop,
                            containerColor = colors.arrival,
                            contentColor = colors.onArrival,
                            textStyle = MaterialTheme.typography.labelLarge
                        )
                        distance != null -> Text(
                            ProximityPolicy.formatDistance(distance),
                            style = figure,
                            color = colors.arrival,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            Row(
                Modifier.padding(start = 6.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RouteGlyph(armed = true, arrived = ringing)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    AnimatedContent(ringing, transitionSpec = { labelSwap }, label = "tripLabel") { isRinging ->
                        Text(
                            if (isRinging) "Arriving now" else "Wake-up alarm",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.arrival
                        )
                    }
                    Text(trip.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (stacked) {
                        Spacer(Modifier.height(4.dp))
                        action()
                    }
                }
                if (!stacked) {
                    Spacer(Modifier.width(12.dp))
                    action()
                }
            }
        }
    }
}
