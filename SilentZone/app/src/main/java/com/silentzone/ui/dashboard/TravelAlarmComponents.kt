package com.silentzone.ui.dashboard

import android.location.Location
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

/** What a trip's status line says. The line animates only when this changes, never for a new distance. */
internal enum class TripStatus { ARRIVED, WONT_RING, DISTANCE, ON, OFF }

internal fun tripStatus(alarm: TravelAlarm, located: Boolean, cantWatch: Boolean = false): TripStatus = when {
    alarm.hasTriggeredThisTrip -> TripStatus.ARRIVED
    !alarm.isArmed -> TripStatus.OFF
    cantWatch -> TripStatus.WONT_RING
    located -> TripStatus.DISTANCE
    else -> TripStatus.ON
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
    val nameColor = rowNameColor(active = armed)
    val statusSwap = statusSwap()
    ListRow(
        onClick = onOpen,
        leading = { RouteGlyph(armed = armed, arrived = alarm.hasTriggeredThisTrip) },
        trailing = {
            Switch(
                checked = armed,
                onCheckedChange = onToggle,
                colors = hushSwitchColors(colors.arrival, colors.onArrival),
                modifier = Modifier.semantics {
                    contentDescription = if (armed) "Turn off alarm for ${alarm.name}" else "Turn on alarm for ${alarm.name}"
                }
            )
        }
    ) {
        RowName(alarm.name, nameColor)
        Spacer(Modifier.height(2.dp))
        RowSummary(tripSummary(alarm))
        Spacer(Modifier.height(2.dp))
        AnimatedContent(tripStatus(alarm, located = geo != null, cantWatch = cantWatch), transitionSpec = { statusSwap }, label = "tripStatus") { status ->
            when (status) {
                TripStatus.ARRIVED -> StatusText("Arrived. Switch on for your next trip.", MaterialTheme.colorScheme.onSurfaceVariant)
                TripStatus.WONT_RING -> StatusText("Won't ring until setup is done", colors.alert)
                TripStatus.DISTANCE -> StatusText(geo?.let { "${ProximityPolicy.formatDistance(it.first)} to go" }.orEmpty(), colors.arrival)
                TripStatus.ON -> StatusText("On", colors.arrival)
                TripStatus.OFF -> StatusText("Off", MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
