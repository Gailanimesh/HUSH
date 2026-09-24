package com.silentzone.ui.dashboard

import android.location.Location
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.EditLocationAlt
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.silentzone.ui.map.cursorScrubber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.sound.ZoneSoundMode
import com.silentzone.ui.map.InteractiveMapPickerDialog
import kotlinx.coroutines.launch

/**
 * Apple-grade Segmented Control for iOS-style option picking
 */
@Composable
fun AppleSegmentedControl(
    options: List<Triple<String, ImageVector, Int>>,
    selectedMode: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            options.forEach { (label, icon, mode) ->
                val isSelected = selectedMode == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.surface else Color.Transparent
                        )
                        .clickable { onSelect(mode) }
                        .padding(vertical = 9.dp, horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AddSilenceZoneDialog(
    initialName: String = "",
    initialLat: Double? = null,
    initialLng: Double? = null,
    initialRadius: Float = 150f,
    onDismiss: () -> Unit,
    onConfirm: (name: String, lat: Double, lng: Double, radius: Float, dwellMinutes: Int, targetMode: Int) -> Unit,
    onFetchCurrentLocation: suspend () -> Location?
) {
    var name by remember { mutableStateOf(initialName) }
    var nameValue by remember {
        mutableStateOf(TextFieldValue(text = initialName, selection = TextRange(initialName.length)))
    }
    LaunchedEffect(name) {
        if (name != nameValue.text) {
            nameValue = TextFieldValue(text = name, selection = TextRange(name.length))
        }
    }
    var latText by remember { mutableStateOf(initialLat?.let { "%.6f".format(java.util.Locale.US, it) } ?: "") }
    var lngText by remember { mutableStateOf(initialLng?.let { "%.6f".format(java.util.Locale.US, it) } ?: "") }
    var radius by remember { mutableFloatStateOf(initialRadius.coerceAtLeast(100f)) }
    var dwellMinutes by remember { mutableFloatStateOf(0f) }
    var targetMode by remember { mutableIntStateOf(ZoneSoundMode.VIBRATE) }
    var isLoadingLocation by remember { mutableStateOf(false) }
    var showMapPicker by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    if (showMapPicker) {
        val currentLatVal = latText.toDoubleOrNull() ?: 0.0
        val currentLngVal = lngText.toDoubleOrNull() ?: 0.0
        InteractiveMapPickerDialog(
            initialLat = currentLatVal,
            initialLng = currentLngVal,
            initialRadius = radius,
            initialName = name,
            onFetchCurrentLocation = onFetchCurrentLocation,
            onDismiss = { showMapPicker = false },
            onConfirm = { pickedName, pickedLat, pickedLng, pickedRadius ->
                latText = "%.6f".format(java.util.Locale.US, pickedLat)
                lngText = "%.6f".format(java.util.Locale.US, pickedLng)
                radius = pickedRadius
                if (name.isBlank() && pickedName.isNotBlank() && pickedName != "Selected Location") {
                    name = pickedName
                }
                showMapPicker = false
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Column {
                Text(
                    text = "New Silence Zone",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Phone will automatically adapt sound profile within perimeter",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Zone Name Field
                OutlinedTextField(
                    value = nameValue,
                    onValueChange = {
                        nameValue = it
                        name = it.text
                    },
                    label = { Text("Zone Name") },
                    placeholder = { Text("e.g. Cinema, Church, Office") },
                    leadingIcon = {
                        if (nameValue.text.length > 8 && nameValue.selection.start > 0) {
                            IconButton(
                                onClick = { nameValue = nameValue.copy(selection = TextRange(0)) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FirstPage,
                                    contentDescription = "Jump to beginning",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else {
                            Icon(imageVector = Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    trailingIcon = {
                        if (nameValue.text.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    nameValue = TextFieldValue("", TextRange(0))
                                    name = ""
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "Clear name",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .cursorScrubber(
                            getTextFieldValue = { nameValue },
                            onTextFieldValueChange = {
                                nameValue = it
                                name = it.text
                            }
                        )
                )

                // Coordinates Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        label = { Text("Latitude") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lngText,
                        onValueChange = { lngText = it },
                        label = { Text("Longitude") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.weight(1f)
                    )
                }

                // Quick Action Buttons: GPS & Map Picker
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            coroutineScope.launch {
                                isLoadingLocation = true
                                val loc = onFetchCurrentLocation()
                                if (loc != null) {
                                    latText = "%.6f".format(java.util.Locale.US, loc.latitude)
                                    lngText = "%.6f".format(java.util.Locale.US, loc.longitude)
                                }
                                isLoadingLocation = false
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        enabled = !isLoadingLocation
                    ) {
                        if (isLoadingLocation) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Locating...", fontSize = 12.sp)
                        } else {
                            Icon(imageVector = Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Current GPS", fontSize = 12.sp)
                        }
                    }

                    Button(
                        onClick = {
                            coroutineScope.launch {
                                if (latText.isBlank() || lngText.isBlank()) {
                                    val loc = onFetchCurrentLocation()
                                    if (loc != null) {
                                        latText = "%.6f".format(java.util.Locale.US, loc.latitude)
                                        lngText = "%.6f".format(java.util.Locale.US, loc.longitude)
                                    }
                                }
                                showMapPicker = true
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(imageVector = Icons.Default.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pick on Map", fontSize = 12.sp)
                    }
                }

                // Apple Segmented Control for Sound Mode
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Triggered Sound Profile",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    AppleSegmentedControl(
                        options = listOf(
                            Triple("Vibrate", Icons.Default.Vibration, ZoneSoundMode.VIBRATE),
                            Triple("Silent", Icons.AutoMirrored.Filled.VolumeOff, ZoneSoundMode.SILENT),
                            Triple("DND", Icons.Default.DoNotDisturbOn, ZoneSoundMode.DO_NOT_DISTURB)
                        ),
                        selectedMode = targetMode,
                        onSelect = { targetMode = it }
                    )
                }

                // Radius continuous slider
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Detection Radius",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${radius.toInt()} meters",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Slider(
                        value = radius,
                        onValueChange = { radius = it },
                        valueRange = 50f..1000f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }

                // Dwell Delay continuous slider
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val dwellInt = dwellMinutes.toInt()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Dwell Filter",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (dwellInt == 0) "Immediate (0m)" else "$dwellInt min delay",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Slider(
                        value = dwellMinutes,
                        onValueChange = { dwellMinutes = it },
                        valueRange = 0f..30f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    Text(
                        text = if (dwellInt == 0) "Triggers immediately upon entering the boundary." else "Must remain inside for $dwellInt min before silencing (filters out walk-bys).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            val lat = latText.toDoubleOrNull()
            val lng = lngText.toDoubleOrNull()
            val isValid = name.isNotBlank() && lat != null && lng != null

            Button(
                onClick = {
                    if (isValid) {
                        onConfirm(name.trim(), lat!!, lng!!, radius, dwellMinutes.toInt(), targetMode)
                    }
                },
                shape = RoundedCornerShape(20.dp),
                enabled = isValid
            ) {
                Text("Save Zone", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

@Composable
fun EditSilenceZoneDialog(
    zone: SilenceZone,
    onDismiss: () -> Unit,
    onConfirm: (SilenceZone) -> Unit,
    onFetchCurrentLocation: suspend () -> Location?
) {
    var name by remember { mutableStateOf(zone.name) }
    var nameValue by remember {
        mutableStateOf(TextFieldValue(text = zone.name, selection = TextRange(zone.name.length)))
    }
    LaunchedEffect(name) {
        if (name != nameValue.text) {
            nameValue = TextFieldValue(text = name, selection = TextRange(name.length))
        }
    }
    var latText by remember { mutableStateOf(zone.latitude.toString()) }
    var lngText by remember { mutableStateOf(zone.longitude.toString()) }
    var radius by remember { mutableFloatStateOf(zone.radius) }
    var dwellMinutes by remember { mutableFloatStateOf(zone.dwellMinutes.toFloat()) }
    var targetMode by remember { mutableIntStateOf(zone.targetMode) }
    var isLoadingLocation by remember { mutableStateOf(false) }
    var showMapPicker by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    if (showMapPicker) {
        val currentLatVal = latText.toDoubleOrNull() ?: zone.latitude
        val currentLngVal = lngText.toDoubleOrNull() ?: zone.longitude
        InteractiveMapPickerDialog(
            initialLat = currentLatVal,
            initialLng = currentLngVal,
            initialRadius = radius,
            initialName = name,
            onFetchCurrentLocation = onFetchCurrentLocation,
            onDismiss = { showMapPicker = false },
            onConfirm = { pickedName, pickedLat, pickedLng, pickedRadius ->
                latText = "%.6f".format(java.util.Locale.US, pickedLat)
                lngText = "%.6f".format(java.util.Locale.US, pickedLng)
                radius = pickedRadius
                if (name.isBlank() && pickedName.isNotBlank() && pickedName != "Selected Location") {
                    name = pickedName
                }
                showMapPicker = false
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Column {
                Text(
                    text = "Edit Silence Zone",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Modify coordinates, sound mode, or detection radius",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                OutlinedTextField(
                    value = nameValue,
                    onValueChange = {
                        nameValue = it
                        name = it.text
                    },
                    label = { Text("Zone Name") },
                    leadingIcon = {
                        if (nameValue.text.length > 8 && nameValue.selection.start > 0) {
                            IconButton(
                                onClick = { nameValue = nameValue.copy(selection = TextRange(0)) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FirstPage,
                                    contentDescription = "Jump to beginning",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else {
                            Icon(imageVector = Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    trailingIcon = {
                        if (nameValue.text.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    nameValue = TextFieldValue("", TextRange(0))
                                    name = ""
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "Clear name",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .cursorScrubber(
                            getTextFieldValue = { nameValue },
                            onTextFieldValueChange = {
                                nameValue = it
                                name = it.text
                            }
                        )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        label = { Text("Latitude") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lngText,
                        onValueChange = { lngText = it },
                        label = { Text("Longitude") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            coroutineScope.launch {
                                isLoadingLocation = true
                                val loc = onFetchCurrentLocation()
                                if (loc != null) {
                                    latText = "%.6f".format(java.util.Locale.US, loc.latitude)
                                    lngText = "%.6f".format(java.util.Locale.US, loc.longitude)
                                }
                                isLoadingLocation = false
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        enabled = !isLoadingLocation
                    ) {
                        if (isLoadingLocation) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Locating...", fontSize = 12.sp)
                        } else {
                            Icon(imageVector = Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Current GPS", fontSize = 12.sp)
                        }
                    }

                    Button(
                        onClick = { showMapPicker = true },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(imageVector = Icons.Default.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pick on Map", fontSize = 12.sp)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Triggered Sound Profile",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    AppleSegmentedControl(
                        options = listOf(
                            Triple("Vibrate", Icons.Default.Vibration, ZoneSoundMode.VIBRATE),
                            Triple("Silent", Icons.AutoMirrored.Filled.VolumeOff, ZoneSoundMode.SILENT),
                            Triple("DND", Icons.Default.DoNotDisturbOn, ZoneSoundMode.DO_NOT_DISTURB)
                        ),
                        selectedMode = targetMode,
                        onSelect = { targetMode = it }
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Detection Radius",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${radius.toInt()} meters",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Slider(
                        value = radius,
                        onValueChange = { radius = it },
                        valueRange = 50f..1000f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val dwellInt = dwellMinutes.toInt()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Dwell Filter",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (dwellInt == 0) "Immediate (0m)" else "$dwellInt min delay",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Slider(
                        value = dwellMinutes,
                        onValueChange = { dwellMinutes = it },
                        valueRange = 0f..30f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        },
        confirmButton = {
            val lat = latText.toDoubleOrNull()
            val lng = lngText.toDoubleOrNull()
            val isValid = name.isNotBlank() && lat != null && lng != null

            Button(
                onClick = {
                    if (isValid) {
                        onConfirm(
                            zone.copy(
                                name = name.trim(),
                                latitude = lat!!,
                                longitude = lng!!,
                                radius = radius,
                                dwellMinutes = dwellMinutes.toInt(),
                                targetMode = targetMode
                            )
                        )
                    }
                },
                shape = RoundedCornerShape(20.dp),
                enabled = isValid
            ) {
                Text("Update Zone", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

@Composable
fun AddTravelAlarmDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, lat: Double, lng: Double, radius: Float, vibrationOnly: Boolean, ringtoneUri: String?, ringtoneTitle: String?) -> Unit,
    onFetchCurrentLocation: suspend () -> Location?,
    onPickRingtone: (existingUri: String?, onPicked: (String?, String?) -> Unit) -> Unit = { _, _ -> }
) {
    var name by remember { mutableStateOf("") }
    var nameValue by remember {
        mutableStateOf(TextFieldValue(text = "", selection = TextRange(0)))
    }
    LaunchedEffect(name) {
        if (name != nameValue.text) {
            nameValue = TextFieldValue(text = name, selection = TextRange(name.length))
        }
    }
    var latText by remember { mutableStateOf("") }
    var lngText by remember { mutableStateOf("") }
    var radius by remember { mutableFloatStateOf(500f) }
    var vibrationOnly by remember { mutableStateOf(false) }
    var ringtoneUri by remember { mutableStateOf<String?>(null) }
    var ringtoneTitle by remember { mutableStateOf("Default Alarm Tone") }
    var isLoadingLocation by remember { mutableStateOf(false) }
    var showMapPicker by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    if (showMapPicker) {
        val currentLatVal = latText.toDoubleOrNull() ?: 0.0
        val currentLngVal = lngText.toDoubleOrNull() ?: 0.0
        InteractiveMapPickerDialog(
            initialLat = currentLatVal,
            initialLng = currentLngVal,
            initialRadius = radius,
            initialName = name,
            onFetchCurrentLocation = onFetchCurrentLocation,
            onDismiss = { showMapPicker = false },
            onConfirm = { pickedName, pickedLat, pickedLng, pickedRadius ->
                latText = "%.6f".format(java.util.Locale.US, pickedLat)
                lngText = "%.6f".format(java.util.Locale.US, pickedLng)
                radius = pickedRadius
                if (name.isBlank() && pickedName.isNotBlank() && pickedName != "Selected Location") {
                    name = pickedName
                }
                showMapPicker = false
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Column {
                Text(
                    text = "New Travel Alarm",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Wakes you up when approaching your transit stop",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                OutlinedTextField(
                    value = nameValue,
                    onValueChange = {
                        nameValue = it
                        name = it.text
                    },
                    label = { Text("Destination Name") },
                    placeholder = { Text("e.g. Grand Central, Airport Terminal") },
                    leadingIcon = {
                        if (nameValue.text.length > 8 && nameValue.selection.start > 0) {
                            IconButton(
                                onClick = { nameValue = nameValue.copy(selection = TextRange(0)) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FirstPage,
                                    contentDescription = "Jump to beginning",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else {
                            Icon(imageVector = Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    trailingIcon = {
                        if (nameValue.text.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    nameValue = TextFieldValue("", TextRange(0))
                                    name = ""
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "Clear name",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .cursorScrubber(
                            getTextFieldValue = { nameValue },
                            onTextFieldValueChange = {
                                nameValue = it
                                name = it.text
                            }
                        )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        label = { Text("Latitude") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lngText,
                        onValueChange = { lngText = it },
                        label = { Text("Longitude") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            coroutineScope.launch {
                                isLoadingLocation = true
                                val loc = onFetchCurrentLocation()
                                if (loc != null) {
                                    latText = "%.6f".format(java.util.Locale.US, loc.latitude)
                                    lngText = "%.6f".format(java.util.Locale.US, loc.longitude)
                                }
                                isLoadingLocation = false
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        enabled = !isLoadingLocation
                    ) {
                        if (isLoadingLocation) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Locating...", fontSize = 12.sp)
                        } else {
                            Icon(imageVector = Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Current GPS", fontSize = 12.sp)
                        }
                    }

                    Button(
                        onClick = { showMapPicker = true },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(imageVector = Icons.Default.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pick on Map", fontSize = 12.sp)
                    }
                }

                // Apple Segmented Control for Alarm Type (Sound vs Vibrate Only)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Alarm Profile",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    AppleSegmentedControl(
                        options = listOf(
                            Triple("Sound + Vibrate", Icons.Default.NotificationsActive, 0),
                            Triple("Vibrate Only", Icons.Default.Vibration, 1)
                        ),
                        selectedMode = if (vibrationOnly) 1 else 0,
                        onSelect = { vibrationOnly = (it == 1) }
                    )
                }

                // Alarm Sound Tone Selection (when sound is enabled)
                if (!vibrationOnly) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Alarm Tone",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onPickRingtone(ringtoneUri) { pickedUri, pickedTitle ->
                                        ringtoneUri = pickedUri
                                        ringtoneTitle = pickedTitle ?: "Default Alarm Tone"
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.MusicNote,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = ringtoneTitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = "Tap to choose chime or ringtone",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    text = "Change",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                // Alert Radius slider
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Wake-Up Distance",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${radius.toInt()} meters",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Slider(
                        value = radius,
                        onValueChange = { radius = it },
                        valueRange = 100f..5000f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    Text(
                        text = "Alarm fires when you are within ${radius.toInt()}m of your arrival stop.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            val lat = latText.toDoubleOrNull()
            val lng = lngText.toDoubleOrNull()
            val isValid = name.isNotBlank() && lat != null && lng != null

            Button(
                onClick = {
                    if (isValid) {
                        onConfirm(name.trim(), lat!!, lng!!, radius, vibrationOnly, ringtoneUri, ringtoneTitle)
                    }
                },
                shape = RoundedCornerShape(20.dp),
                enabled = isValid
            ) {
                Text("Arm Alarm", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

@Composable
fun EditTravelAlarmDialog(
    alarm: TravelAlarm,
    onDismiss: () -> Unit,
    onConfirm: (TravelAlarm) -> Unit,
    onFetchCurrentLocation: suspend () -> Location?,
    onPickRingtone: (existingUri: String?, onPicked: (String?, String?) -> Unit) -> Unit = { _, _ -> }
) {
    var name by remember { mutableStateOf(alarm.name) }
    var nameValue by remember {
        mutableStateOf(TextFieldValue(text = alarm.name, selection = TextRange(alarm.name.length)))
    }
    LaunchedEffect(name) {
        if (name != nameValue.text) {
            nameValue = TextFieldValue(text = name, selection = TextRange(name.length))
        }
    }
    var latText by remember { mutableStateOf(alarm.latitude.toString()) }
    var lngText by remember { mutableStateOf(alarm.longitude.toString()) }
    var radius by remember { mutableFloatStateOf(alarm.radius) }
    var vibrationOnly by remember { mutableStateOf(alarm.vibrationOnly) }
    var ringtoneUri by remember { mutableStateOf(alarm.ringtoneUri) }
    var ringtoneTitle by remember { mutableStateOf(alarm.ringtoneTitle ?: "Default Alarm Tone") }
    var isLoadingLocation by remember { mutableStateOf(false) }
    var showMapPicker by remember { mutableStateOf(false) }

    val coroutineScope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    if (showMapPicker) {
        val currentLatVal = latText.toDoubleOrNull() ?: alarm.latitude
        val currentLngVal = lngText.toDoubleOrNull() ?: alarm.longitude
        InteractiveMapPickerDialog(
            initialLat = currentLatVal,
            initialLng = currentLngVal,
            initialRadius = radius,
            initialName = name,
            onFetchCurrentLocation = onFetchCurrentLocation,
            onDismiss = { showMapPicker = false },
            onConfirm = { pickedName, pickedLat, pickedLng, pickedRadius ->
                latText = "%.6f".format(java.util.Locale.US, pickedLat)
                lngText = "%.6f".format(java.util.Locale.US, pickedLng)
                radius = pickedRadius
                if (name.isBlank() && pickedName.isNotBlank() && pickedName != "Selected Location") {
                    name = pickedName
                }
                showMapPicker = false
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Column {
                Text(
                    text = "Edit Travel Alarm",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Update transit destination, arrival radius, or sound mode",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                OutlinedTextField(
                    value = nameValue,
                    onValueChange = {
                        nameValue = it
                        name = it.text
                    },
                    label = { Text("Destination Name") },
                    leadingIcon = {
                        if (nameValue.text.length > 8 && nameValue.selection.start > 0) {
                            IconButton(
                                onClick = { nameValue = nameValue.copy(selection = TextRange(0)) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.FirstPage,
                                    contentDescription = "Jump to beginning",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else {
                            Icon(imageVector = Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    trailingIcon = {
                        if (nameValue.text.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    nameValue = TextFieldValue("", TextRange(0))
                                    name = ""
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = "Clear name",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .cursorScrubber(
                            getTextFieldValue = { nameValue },
                            onTextFieldValueChange = {
                                nameValue = it
                                name = it.text
                            }
                        )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it },
                        label = { Text("Latitude") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lngText,
                        onValueChange = { lngText = it },
                        label = { Text("Longitude") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            coroutineScope.launch {
                                isLoadingLocation = true
                                val loc = onFetchCurrentLocation()
                                if (loc != null) {
                                    latText = "%.6f".format(java.util.Locale.US, loc.latitude)
                                    lngText = "%.6f".format(java.util.Locale.US, loc.longitude)
                                }
                                isLoadingLocation = false
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                        enabled = !isLoadingLocation
                    ) {
                        if (isLoadingLocation) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Locating...", fontSize = 12.sp)
                        } else {
                            Icon(imageVector = Icons.Default.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Current GPS", fontSize = 12.sp)
                        }
                    }

                    Button(
                        onClick = { showMapPicker = true },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(imageVector = Icons.Default.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pick on Map", fontSize = 12.sp)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Alarm Profile",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    AppleSegmentedControl(
                        options = listOf(
                            Triple("Sound + Vibrate", Icons.Default.NotificationsActive, 0),
                            Triple("Vibrate Only", Icons.Default.Vibration, 1)
                        ),
                        selectedMode = if (vibrationOnly) 1 else 0,
                        onSelect = { vibrationOnly = (it == 1) }
                    )
                }

                // Alarm Sound Tone Selection (when sound is enabled)
                if (!vibrationOnly) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Alarm Tone",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onPickRingtone(ringtoneUri) { pickedUri, pickedTitle ->
                                        ringtoneUri = pickedUri
                                        ringtoneTitle = pickedTitle ?: "Default Alarm Tone"
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.MusicNote,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = ringtoneTitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = "Tap to choose chime or ringtone",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    text = "Change",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Wake-Up Distance",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${radius.toInt()} meters",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Slider(
                        value = radius,
                        onValueChange = { radius = it },
                        valueRange = 100f..5000f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
        },
        confirmButton = {
            val lat = latText.toDoubleOrNull()
            val lng = lngText.toDoubleOrNull()
            val isValid = name.isNotBlank() && lat != null && lng != null

            Button(
                onClick = {
                    if (isValid) {
                        onConfirm(
                            alarm.copy(
                                name = name.trim(),
                                latitude = lat!!,
                                longitude = lng!!,
                                radius = radius,
                                vibrationOnly = vibrationOnly,
                                ringtoneUri = ringtoneUri,
                                ringtoneTitle = ringtoneTitle
                            )
                        )
                    }
                },
                shape = RoundedCornerShape(20.dp),
                enabled = isValid
            ) {
                Text("Update Alarm", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}
