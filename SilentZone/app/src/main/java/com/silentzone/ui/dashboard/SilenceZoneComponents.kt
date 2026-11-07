package com.silentzone.ui.dashboard

import android.location.Location
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
                colors = SwitchDefaults.colors(checkedTrackColor = colors.quiet, checkedThumbColor = colors.onQuiet),
                modifier = Modifier.semantics {
                    contentDescription = if (zone.isActive) "Pause ${zone.name}" else "Resume ${zone.name}"
                }
            )
        }
    ) {
        Text(
            zone.name,
            style = MaterialTheme.typography.titleLarge,
            color = if (zone.isActive) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            zoneSummary(zone),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        when {
            !zone.isActive -> StatusText("Paused", MaterialTheme.colorScheme.onSurfaceVariant)
            quiet -> Row(verticalAlignment = Alignment.CenterVertically) {
                StatusText("Quiet now", colors.quiet)
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = onRestoreSound, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) {
                    Text("Restore sound", style = MaterialTheme.typography.labelMedium, color = colors.quiet)
                }
            }
            cantWatch -> StatusText("Not watched until setup is done", colors.alert)
            geo != null -> StatusText("${ProximityPolicy.formatDistance(geo.first)} away", MaterialTheme.colorScheme.onSurfaceVariant)
            else -> StatusText("Watching", MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun StatusText(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = color)
}
