package com.silentzone.ui.dashboard

import android.location.Location
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.silentzone.data.model.TravelAlarm
import com.silentzone.location.ProximityPolicy
import com.silentzone.ui.components.ListRow
import com.silentzone.ui.components.RouteGlyph
import com.silentzone.ui.components.distanceAndBearing
import com.silentzone.ui.theme.Hush

fun tripSummary(alarm: TravelAlarm): String {
    val distance = ProximityPolicy.formatDistance(ProximityPolicy.effectiveRadius(alarm.radius))
    return if (alarm.vibrationOnly) "Vibrates within $distance" else "Rings within $distance"
}

@Composable
fun TripRow(
    alarm: TravelAlarm,
    userLocation: Location?,
    onOpen: () -> Unit,
    onToggle: (Boolean) -> Unit,
    /** Hush can't watch trips right now (location off or not allowed all the time). */
    cantWatch: Boolean = false
) {
    val colors = Hush.colors
    val armed = alarm.isArmed && !alarm.hasTriggeredThisTrip
    val geo = remember(userLocation, alarm.latitude, alarm.longitude) {
        distanceAndBearing(userLocation, alarm.latitude, alarm.longitude)
    }
    ListRow(
        onClick = onOpen,
        leading = { RouteGlyph(armed = armed, arrived = alarm.hasTriggeredThisTrip) },
        trailing = {
            Switch(
                checked = armed,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(checkedTrackColor = colors.arrival, checkedThumbColor = colors.onArrival),
                modifier = Modifier.semantics {
                    contentDescription = if (armed) "Turn off alarm for ${alarm.name}" else "Turn on alarm for ${alarm.name}"
                }
            )
        }
    ) {
        Text(
            alarm.name,
            style = MaterialTheme.typography.titleLarge,
            color = if (armed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            tripSummary(alarm),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        when {
            alarm.hasTriggeredThisTrip -> StatusText("Arrived. Switch on for your next trip.", MaterialTheme.colorScheme.onSurfaceVariant)
            armed && cantWatch -> StatusText("Won't ring until setup is done", colors.alert)
            armed && geo != null -> StatusText("${ProximityPolicy.formatDistance(geo.first)} to go", colors.arrival)
            armed -> StatusText("On", colors.arrival)
            else -> StatusText("Off", MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
