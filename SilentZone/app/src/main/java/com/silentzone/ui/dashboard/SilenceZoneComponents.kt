package com.silentzone.ui.dashboard

import android.location.Location
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.silentzone.data.model.SilenceZone
import com.silentzone.location.ProximityPolicy
import com.silentzone.sound.ZoneSoundMode
import com.silentzone.ui.components.ListRow
import com.silentzone.ui.components.RadiusGlyph
import com.silentzone.ui.components.distanceAndBearing
import com.silentzone.ui.theme.Hush
import com.silentzone.ui.theme.MotionDuration
import com.silentzone.ui.theme.hushFadeThrough
import com.silentzone.ui.theme.hushTween
import com.silentzone.ui.theme.settlingSize

/** "Silent within 150 m, after 5 minutes" — what the zone does, in one plain sentence. */
fun zoneSummary(zone: SilenceZone): String {
    val mode = ZoneSoundMode.getLabel(zone.targetMode)
    val radius = ProximityPolicy.effectiveRadius(zone.radius).toInt()
    val delay = when {
        zone.dwellMinutes <= 0 -> ""
        zone.dwellMinutes == 1 -> ", after 1 minute"
        else -> ", after ${zone.dwellMinutes} minutes"
    }
    return "$mode within $radius m$delay"
}

/** What a place's status line says. The line animates only when this changes, never for a new distance. */
internal enum class ZoneStatus { PAUSED, QUIET, UNWATCHED, DISTANCE, WATCHING }

internal fun zoneStatus(zone: SilenceZone, located: Boolean, cantWatch: Boolean = false): ZoneStatus = when {
    !zone.isActive -> ZoneStatus.PAUSED
    zone.currentlySilenced -> ZoneStatus.QUIET
    cantWatch -> ZoneStatus.UNWATCHED
    located -> ZoneStatus.DISTANCE
    else -> ZoneStatus.WATCHING
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ZoneRow(
    zone: SilenceZone,
    userLocation: Location?,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onRestoreSound: () -> Unit,
    /** Hush can't watch places right now (location off or not allowed all the time). */
    cantWatch: Boolean = false
) {
    val geo = remember(userLocation, zone.latitude, zone.longitude) {
        distanceAndBearing(userLocation, zone.latitude, zone.longitude)
    }
    val colors = Hush.colors
    val quiet = zone.isActive && zone.currentlySilenced
    val nameColor = rowNameColor(active = zone.isActive)
    val statusSwap = statusSwap()

    ListRow(
        onClick = onOpen,
        leading = {
            RadiusGlyph(
                radiusMeters = zone.radius,
                distanceMeters = geo?.first,
                bearingDegrees = geo?.second,
                quiet = quiet,
                paused = !zone.isActive
            )
        },
        trailing = {
            Switch(
                checked = zone.isActive,
                onCheckedChange = onToggle,
                colors = hushSwitchColors(colors.quiet, colors.onQuiet),
                modifier = Modifier.semantics {
                    contentDescription = if (zone.isActive) "Pause ${zone.name}" else "Resume ${zone.name}"
                }
            )
        }
    ) {
        RowName(zone.name, nameColor)
        Spacer(Modifier.height(2.dp))
        RowSummary(zoneSummary(zone))
        Spacer(Modifier.height(2.dp))
        AnimatedContent(zoneStatus(zone, located = geo != null, cantWatch = cantWatch), transitionSpec = { statusSwap }, label = "zoneStatus") { status ->
            when (status) {
                ZoneStatus.PAUSED -> StatusText("Paused", MaterialTheme.colorScheme.onSurfaceVariant)
                // "Restore sound" moves under "Quiet now" when both won't fit on one line.
                ZoneStatus.QUIET -> FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusText("Quiet now", colors.quiet, Modifier.align(Alignment.CenterVertically))
                    TextButton(
                        onClick = onRestoreSound,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text("Restore sound", style = MaterialTheme.typography.labelMedium, color = colors.quiet, maxLines = 1)
                    }
                }
                ZoneStatus.UNWATCHED -> StatusText("Not watched until setup is done", colors.alert)
                ZoneStatus.DISTANCE -> StatusText(
                    geo?.let { "${ProximityPolicy.formatDistance(it.first)} away" }.orEmpty(),
                    MaterialTheme.colorScheme.onSurfaceVariant
                )
                ZoneStatus.WATCHING -> StatusText("Watching", MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun StatusText(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color, modifier = modifier)
}

/** A row's name: two lines before an ellipsis, since names are how rows are told apart. */
@Composable
internal fun RowName(name: String, color: State<Color>) {
    BasicText(
        name,
        style = MaterialTheme.typography.titleLarge,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        color = { color.value }
    )
}

/** What a row does, in up to two lines, so the numbers at the end are never the part cut off. */
@Composable
internal fun RowSummary(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

/** A row's name dims when the place is paused or the trip is off, and brightens when it comes back. */
@Composable
internal fun rowNameColor(active: Boolean): State<Color> = animateColorAsState(
    if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
    hushTween(MotionDuration.Quick),
    label = "rowName"
)

/** A row's status line changes by fading through, and the row eases to its new height. */
@Composable
internal fun statusSwap(): ContentTransform = hushFadeThrough().settlingSize()

/**
 * A switch whose off state can still be found: its thumb and outline take the secondary text tone
 * (at least 3:1), where Material's defaults nearly vanish on Hush's surfaces.
 */
@Composable
internal fun hushSwitchColors(accent: Color, onAccent: Color): SwitchColors = SwitchDefaults.colors(
    checkedTrackColor = accent,
    checkedThumbColor = onAccent,
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedTrackColor = Hush.colors.raised
)
