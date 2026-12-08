package com.silentzone.ui.dashboard

import android.location.Location
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.silentzone.location.ProximityPolicy
import com.silentzone.sound.SilentBehaviour
import com.silentzone.sound.ZoneSoundMode
import com.silentzone.ui.components.FieldLabel
import com.silentzone.ui.components.SegmentedChoice
import com.silentzone.ui.theme.FigureStyle
import com.silentzone.ui.theme.Hush
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val DELAY_OPTIONS = listOf(0, 2, 5, 10, 15, 30)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZoneEditorSheet(
    draft: ZoneDraft,
    onDraftChange: (ZoneDraft) -> Unit,
    hasDndAccess: Boolean,
    /** Opens Do Not Disturb access; null when this phone has none to grant (low-RAM phones). */
    onAllowDnd: (() -> Unit)?,
    onPickOnMap: () -> Unit,
    onUseMyLocation: suspend () -> Location?,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accent = Hush.colors.quiet
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        modifier = Modifier.belowStatusBar(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        SheetBody {
            Text(
                if (draft.id == 0L) "New quiet place" else "Edit place",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(20.dp))
            NameField(draft.name, "Name", "St. Mary's Church, Office, Library") { onDraftChange(draft.copy(name = it)) }
            Spacer(Modifier.height(24.dp))

            FieldLabel("Where")
            LocationBlock(
                latitude = draft.latitude,
                longitude = draft.longitude,
                accent = accent,
                onPickOnMap = onPickOnMap,
                onUseMyLocation = onUseMyLocation,
                onLocated = { onDraftChange(draft.copy(latitude = it.latitude, longitude = it.longitude)) }
            )
            Spacer(Modifier.height(28.dp))

            FieldLabel("How close") {
                Text("${draft.radius.roundToInt()} m", style = FigureStyle.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize), color = accent)
            }
            Slider(
                value = draft.radius,
                onValueChange = { onDraftChange(draft.copy(radius = (it / 10f).roundToInt() * 10f)) },
                valueRange = 100f..1000f,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Hush.colors.raised, activeTickColor = accent, inactiveTickColor = Hush.colors.hairline)
            )
            Hint("Indoors, GPS drifts by 20–50 m. A radius of 150 m or more avoids false exits.")
            Spacer(Modifier.height(24.dp))

            FieldLabel("When to go quiet")
            ChoiceChips(
                options = DELAY_OPTIONS,
                selected = draft.dwellMinutes.takeIf { it in DELAY_OPTIONS } ?: DELAY_OPTIONS.minBy { abs(it - draft.dwellMinutes) },
                label = { if (it == 0) "Right away" else "$it min" },
                accent = accent,
                onSelect = { onDraftChange(draft.copy(dwellMinutes = it)) }
            )
            Spacer(Modifier.height(24.dp))

            FieldLabel("Sound")
            SegmentedChoice(
                options = listOf(ZoneSoundMode.VIBRATE, ZoneSoundMode.SILENT, ZoneSoundMode.DO_NOT_DISTURB),
                selected = ZoneSoundMode.normalize(draft.targetMode),
                onSelect = { onDraftChange(draft.copy(targetMode = it)) },
                label = { if (it == ZoneSoundMode.DO_NOT_DISTURB) "DND" else ZoneSoundMode.getLabel(it) },
                icon = {
                    when (it) {
                        ZoneSoundMode.SILENT -> Icons.AutoMirrored.Filled.VolumeOff
                        ZoneSoundMode.DO_NOT_DISTURB -> Icons.Filled.DoNotDisturbOn
                        else -> Icons.Filled.Vibration
                    }
                },
                accent = accent
            )
            Spacer(Modifier.height(10.dp))
            Hint(
                when (ZoneSoundMode.normalize(draft.targetMode)) {
                    ZoneSoundMode.SILENT -> when (SilentBehaviour.value) {
                        SilentBehaviour.PLAIN -> "No ring and no vibration. Alarms still sound."
                        SilentBehaviour.BRINGS_DND -> "No ring and no vibration. This phone only lets apps do this by also turning on Do Not Disturb, so DND comes on too. Alarms still sound."
                        else -> "No ring and no vibration. Most phones only let apps do this by also turning on Do Not Disturb, so DND will likely come on too. Alarms still sound."
                    }
                    ZoneSoundMode.DO_NOT_DISTURB -> "Turns on Do Not Disturb, keeping your usual exceptions such as starred contacts."
                    else -> "Calls and notifications vibrate instead of ringing."
                }
            )
            if (ZoneSoundMode.needsPolicyAccess(draft.targetMode) && !hasDndAccess) {
                Spacer(Modifier.height(12.dp))
                if (onAllowDnd != null) {
                    Notice(
                        text = "This needs Do Not Disturb access. Until you allow it, Hush will use vibrate here.",
                        action = "Allow",
                        onAction = onAllowDnd
                    )
                } else {
                    Notice("This phone doesn't let apps change Do Not Disturb, so Hush will use vibrate here.")
                }
            }
            Spacer(Modifier.height(32.dp))

            Button(
                onClick = onSave,
                enabled = draft.name.isNotBlank() && draft.latitude != null,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Hush.colors.onQuiet),
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) {
                Text(if (draft.id == 0L) "Save place" else "Save changes", style = MaterialTheme.typography.titleMedium)
            }
            if (onDelete != null) {
                TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text("Delete place", color = Hush.colors.alert)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlarmEditorSheet(
    draft: AlarmDraft,
    onDraftChange: (AlarmDraft) -> Unit,
    userLocation: Location?,
    onPickOnMap: () -> Unit,
    onUseMyLocation: suspend () -> Location?,
    onPickTone: () -> Unit,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val accent = Hush.colors.arrival
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        modifier = Modifier.belowStatusBar(),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        SheetBody {
            Text(
                if (draft.id == 0L) "New trip" else "Edit trip",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(6.dp))
            Hint("Hush rings when you get close to your stop, so you can sleep or read on the way.")
            Spacer(Modifier.height(20.dp))
            NameField(draft.name, "Destination", "Indiranagar Metro, Home stop") { onDraftChange(draft.copy(name = it)) }
            Spacer(Modifier.height(24.dp))

            FieldLabel("Where")
            LocationBlock(
                latitude = draft.latitude,
                longitude = draft.longitude,
                accent = accent,
                onPickOnMap = onPickOnMap,
                onUseMyLocation = onUseMyLocation,
                onLocated = { onDraftChange(draft.copy(latitude = it.latitude, longitude = it.longitude)) }
            )
            Spacer(Modifier.height(28.dp))

            FieldLabel("Wake me within") {
                Text(ProximityPolicy.formatDistance(draft.radius), style = FigureStyle.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize), color = accent)
            }
            Slider(
                value = draft.radius,
                onValueChange = { onDraftChange(draft.copy(radius = (it / 50f).roundToInt() * 50f)) },
                valueRange = 200f..3000f,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = Hush.colors.raised, activeTickColor = accent, inactiveTickColor = Hush.colors.hairline)
            )
            Hint("About ${minutesAhead(draft.radius)} before arrival at bus or train speed.")

            val alreadyInside = remember(userLocation, draft.latitude, draft.longitude, draft.radius) {
                val lat = draft.latitude
                val lng = draft.longitude
                if (userLocation == null || lat == null || lng == null) false else {
                    val d = FloatArray(1)
                    Location.distanceBetween(userLocation.latitude, userLocation.longitude, lat, lng, d)
                    d[0] <= ProximityPolicy.effectiveRadius(draft.radius)
                }
            }
            if (alreadyInside) {
                Spacer(Modifier.height(12.dp))
                Notice("You're already within this distance, so the alarm would ring as soon as you save.")
            }
            Spacer(Modifier.height(24.dp))

            FieldLabel("Alert")
            SegmentedChoice(
                options = listOf(false, true),
                selected = draft.vibrationOnly,
                onSelect = { onDraftChange(draft.copy(vibrationOnly = it)) },
                label = { if (it) "Vibrate only" else "Sound and vibrate" },
                icon = { if (it) Icons.Filled.Vibration else Icons.Filled.NotificationsActive },
                accent = accent
            )
            if (!draft.vibrationOnly) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onPickTone)
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Alarm sound", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            draft.ringtoneTitle ?: "Your default alarm",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text("Change", style = MaterialTheme.typography.labelLarge, color = accent)
                }
            }
            Hint("Alarms ring even in Silent mode and Do Not Disturb.")
            Spacer(Modifier.height(32.dp))

            Button(
                onClick = onSave,
                enabled = draft.name.isNotBlank() && draft.latitude != null,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Hush.colors.onArrival),
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) {
                Text(if (draft.id == 0L) "Start trip" else "Save trip", style = MaterialTheme.typography.titleMedium)
            }
            if (onDelete != null) {
                TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text("Delete trip", color = Hush.colors.alert)
                }
            }
        }
    }
}

private fun minutesAhead(radius: Float): String {
    // ~40 km/h average for city buses and suburban trains.
    val minutes = (radius / (40_000f / 60f)).roundToInt().coerceAtLeast(1)
    return if (minutes == 1) "1 minute" else "$minutes minutes"
}

@Composable
private fun SheetBody(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        content = content
    )
}

@Composable
private fun NameField(value: String, label: String, examples: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.take(60)) },
        label = { Text(label) },
        placeholder = { Text(examples, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.titleLarge,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        shape = MaterialTheme.shapes.small,
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Hush.colors.hairline),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun LocationBlock(
    latitude: Double?,
    longitude: Double?,
    accent: Color,
    onPickOnMap: () -> Unit,
    onUseMyLocation: suspend () -> Location?,
    onLocated: (Location) -> Unit
) {
    val scope = rememberCoroutineScope()
    var locating by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.small, color = Hush.colors.raised, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (latitude != null && longitude != null) formatCoordinates(latitude, longitude) else "No location yet",
                style = MaterialTheme.typography.bodyLarge,
                color = if (latitude != null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (failed) {
                Text(
                    "Couldn't get your location. Check that location is on, or choose on the map.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hush.colors.alert
                )
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    LocationAction(
        icon = Icons.Filled.MyLocation,
        label = if (locating) "Finding you…" else "Use where I am now",
        accent = accent,
        busy = locating,
        onClick = {
            scope.launch {
                locating = true
                failed = false
                val loc = onUseMyLocation()
                locating = false
                if (loc != null) onLocated(loc) else failed = true
            }
        }
    )
    LocationAction(icon = Icons.Filled.Map, label = "Choose on the map", accent = accent, busy = false, onClick = onPickOnMap)
}

@Composable
private fun LocationAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, accent: Color, busy: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = !busy, onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = accent)
        } else {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = accent)
    }
}

fun formatCoordinates(lat: Double, lng: Double): String {
    val ns = if (lat >= 0) "N" else "S"
    val ew = if (lng >= 0) "E" else "W"
    return String.format(Locale.US, "%.4f° %s, %.4f° %s", abs(lat), ns, abs(lng), ew)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChoiceChips(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    accent: Color,
    onSelect: (T) -> Unit
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option == selected,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = accent,
                    selectedLabelColor = MaterialTheme.colorScheme.surface
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true, selected = option == selected,
                    borderColor = Hush.colors.hairline, selectedBorderColor = accent
                )
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Notice(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Surface(shape = MaterialTheme.shapes.small, color = Hush.colors.alertContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Hush.colors.alert, modifier = Modifier.weight(1f))
            if (action != null) {
                TextButton(onClick = onAction) { Text(action, color = Hush.colors.alert) }
            }
        }
    }
}

/**
 * A tall sheet opens all the way up; without this its top (handle and title) slides under the
 * status bar and its icons. The sheet stays anchored to the bottom, so short sheets are unchanged.
 */
@Composable
private fun Modifier.belowStatusBar(): Modifier =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))

