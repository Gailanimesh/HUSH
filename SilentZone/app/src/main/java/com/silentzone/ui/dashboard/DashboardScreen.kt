package com.silentzone.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.silentzone.data.model.SilenceZone
import com.silentzone.data.model.TravelAlarm
import com.silentzone.ui.permission.PermissionHandler
import com.silentzone.ui.permission.PermissionStatus
import com.silentzone.ui.theme.Amber50
import com.silentzone.ui.theme.Amber500
import com.silentzone.ui.theme.Emerald50
import com.silentzone.ui.theme.Emerald600
import com.silentzone.ui.theme.Rose50
import com.silentzone.ui.theme.Rose500
import com.silentzone.ui.theme.Slate600
import com.silentzone.ui.theme.Slate900

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onRequestLocationPermissions: () -> Unit,
    onRequestBackgroundLocation: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onPickRingtone: (existingUri: String?, onPicked: (String?, String?) -> Unit) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val silenceZones by viewModel.silenceZones.collectAsState()
    val travelAlarms by viewModel.travelAlarms.collectAsState()
    val permissions by viewModel.permissionStatus.collectAsState()
    val userLocation by viewModel.userLocation.collectAsState()
    val isMonitoringActive by viewModel.isMonitoringActive.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var showAddZoneDialog by remember { mutableStateOf(false) }
    var showAddAlarmDialog by remember { mutableStateOf(false) }
    var editingZone by remember { mutableStateOf<SilenceZone?>(null) }
    var editingAlarm by remember { mutableStateOf<TravelAlarm?>(null) }
    var prefilledPlace by remember { mutableStateOf<com.silentzone.data.places.DiscoveredPlace?>(null) }
    var viewingPlaceOnMap by remember { mutableStateOf<com.silentzone.data.places.DiscoveredPlace?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.VolumeOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Hush",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Ambient Shield & Transit Alarms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    val themeMode by viewModel.themeMode.collectAsState()
                    IconButton(onClick = { viewModel.toggleThemeMode() }) {
                        Icon(
                            imageVector = when (themeMode) {
                                com.silentzone.ui.theme.AppThemeMode.LIGHT -> Icons.Default.LightMode
                                com.silentzone.ui.theme.AppThemeMode.DARK -> Icons.Default.DarkMode
                                com.silentzone.ui.theme.AppThemeMode.SYSTEM -> Icons.Default.BrightnessAuto
                            },
                            contentDescription = "Toggle Theme (Light / Dark / System)",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    if (userLocation != null) {
                        StatusBadge(
                            text = if (isMonitoringActive) "● Monitoring" else "● Last location",
                            bgColor = MaterialTheme.colorScheme.primaryContainer,
                            textColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                    } else if (isMonitoringActive) {
                        StatusBadge(
                            text = "● Locating...",
                            bgColor = MaterialTheme.colorScheme.surfaceVariant,
                            textColor = Amber500,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            if (selectedTab != 2) {
                FloatingActionButton(
                    onClick = {
                        if (selectedTab == 0) {
                            prefilledPlace = null
                            showAddZoneDialog = true
                        } else {
                            showAddAlarmDialog = true
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = if (selectedTab == 0) "Add Silence Zone" else "Add Travel Alarm"
                    )
                }
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // Progressive Permission Banner (PRD §3)
            PermissionBanner(
                status = permissions,
                onRequestLocation = onRequestLocationPermissions,
                onRequestBackground = onRequestBackgroundLocation,
                onRequestNotification = onRequestNotificationPermission,
                onOpenDndSettings = { PermissionHandler.openNotificationPolicySettings(context) }
            )

            // Section Tabs: Clean 3-Segment TabRow
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                divider = {},
                indicator = { tabPositions ->
                    if (selectedTab < tabPositions.size) {
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.background(Color.Transparent),
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(imageVector = Icons.AutoMirrored.Filled.VolumeOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Zones (${silenceZones.size})", maxLines = 1)
                        }
                    }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.background(Color.Transparent),
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(imageVector = Icons.Default.Alarm, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Alarms (${travelAlarms.size})", maxLines = 1)
                        }
                    }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    selectedContentColor = MaterialTheme.colorScheme.primary,
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.background(Color.Transparent),
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(imageVector = Icons.Default.TravelExplore, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Discover", maxLines = 1)
                        }
                    }
                )
            }

            // Tab Content
            when (selectedTab) {
                0 -> {
                    if (silenceZones.isEmpty()) {
                        EmptyState(
                            message = "No silence zones defined.\nTap + to add a quiet zone (e.g. Church, Cinema).",
                            actionLabel = "Add Zone",
                            onAction = { showAddZoneDialog = true }
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(silenceZones, key = { it.id }) { zone ->
                                SilenceZoneCard(
                                    zone = zone,
                                    onToggleActive = { viewModel.toggleSilenceZoneActive(zone) },
                                    onCancelSilence = { viewModel.manualCancelSilence(zone) },
                                    onEdit = { editingZone = zone },
                                    onDelete = { viewModel.deleteSilenceZone(zone) },
                                    userLocation = userLocation
                                )
                            }
                        }
                    }
                }
                1 -> {
                    if (travelAlarms.isEmpty()) {
                        EmptyState(
                            message = "No travel alarms configured.\nTap + to add a transit stop destination.",
                            actionLabel = "Add Alarm",
                            onAction = { showAddAlarmDialog = true }
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(travelAlarms, key = { it.id }) { alarm ->
                                TravelAlarmCard(
                                    alarm = alarm,
                                    onToggleArmed = { viewModel.toggleTravelAlarmArmed(alarm) },
                                    onResetAlarm = { viewModel.resetTravelAlarm(alarm) },
                                    onEdit = { editingAlarm = alarm },
                                    onDelete = { viewModel.deleteTravelAlarm(alarm) },
                                    userLocation = userLocation
                                )
                            }
                        }
                    }
                }
                2 -> {
                    SmartCategoryScreen(
                        viewModel = viewModel,
                        onPlaceSelected = { place ->
                            prefilledPlace = place
                            selectedTab = 0
                            showAddZoneDialog = true
                        },
                        onPlaceViewOnMap = { place ->
                            viewingPlaceOnMap = place
                        }
                    )
                }
            }
        }
    }

    if (showAddZoneDialog) {
        AddSilenceZoneDialog(
            initialName = prefilledPlace?.name ?: "",
            initialLat = prefilledPlace?.latitude,
            initialLng = prefilledPlace?.longitude,
            onDismiss = {
                showAddZoneDialog = false
                prefilledPlace = null
            },
            onConfirm = { name, lat, lng, radius, dwell, targetMode ->
                viewModel.addSilenceZone(name, lat, lng, radius, dwell, targetMode)
                showAddZoneDialog = false
                prefilledPlace = null
            },
            onFetchCurrentLocation = { viewModel.getCurrentLocation() }
        )
    }

    if (showAddAlarmDialog) {
        AddTravelAlarmDialog(
            onDismiss = { showAddAlarmDialog = false },
            onConfirm = { name, lat, lng, radius, vibrationOnly, ringtoneUri, ringtoneTitle ->
                viewModel.addTravelAlarm(name, lat, lng, radius, vibrationOnly, ringtoneUri, ringtoneTitle)
                showAddAlarmDialog = false
            },
            onFetchCurrentLocation = { viewModel.getCurrentLocation() },
            onPickRingtone = onPickRingtone
        )
    }

    editingZone?.let { zone ->
        EditSilenceZoneDialog(
            zone = zone,
            onDismiss = { editingZone = null },
            onConfirm = { updatedZone ->
                viewModel.updateSilenceZone(updatedZone)
                editingZone = null
            },
            onFetchCurrentLocation = { viewModel.getCurrentLocation() }
        )
    }

    editingAlarm?.let { alarm ->
        EditTravelAlarmDialog(
            alarm = alarm,
            onDismiss = { editingAlarm = null },
            onConfirm = { updatedAlarm ->
                viewModel.updateTravelAlarm(updatedAlarm)
                editingAlarm = null
            },
            onFetchCurrentLocation = { viewModel.getCurrentLocation() },
            onPickRingtone = onPickRingtone
        )
    }

    viewingPlaceOnMap?.let { place ->
        com.silentzone.ui.map.InteractiveMapPickerDialog(
            initialLat = place.latitude,
            initialLng = place.longitude,
            initialRadius = 150f,
            initialName = place.name,
            onFetchCurrentLocation = viewModel::getCurrentLocation,
            onDismiss = { viewingPlaceOnMap = null },
            onConfirm = { name, lat, lng, radius ->
                viewingPlaceOnMap = null
                prefilledPlace = place.copy(
                    name = name.ifBlank { place.name },
                    latitude = lat,
                    longitude = lng
                )
                selectedTab = 0
                showAddZoneDialog = true
            }
        )
    }
}

@Composable
fun PermissionBanner(
    status: PermissionStatus,
    onRequestLocation: () -> Unit,
    onRequestBackground: () -> Unit,
    onRequestNotification: () -> Unit,
    onOpenDndSettings: () -> Unit
) {
    if (status.isFullyConfigured) return
    val context = LocalContext.current

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = Amber500,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Setup Required for 24/7 Protection",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 14.sp
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            when {
                !status.isLocationEnabled -> {
                    Text(
                        text = "Device GPS / Location is turned OFF. Hush requires device location to detect silent zones and track transit stops.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { PermissionHandler.openLocationSettings(context) },
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Amber500, contentColor = Color.Black)
                    ) {
                        Text("Turn On Device Location", fontWeight = FontWeight.Bold)
                    }
                }

                !status.hasFineLocation -> {
                    Text(
                        text = "Precise location access is needed for instant geofenced sound automation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onRequestLocation,
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Amber500, contentColor = Color.Black)
                    ) {
                        Text("Grant Location", fontWeight = FontWeight.Bold)
                    }
                }

                !status.hasBackgroundLocation -> {
                    Text(
                        text = "Background location keeps your quiet zones and transit alarms active 24/7 when the app is closed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onRequestBackground,
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Amber500, contentColor = Color.Black)
                    ) {
                        Text("Allow in Background (\"Allow all the time\")", fontWeight = FontWeight.Bold)
                    }
                }

                !status.hasNotificationPermission -> {
                    Text(
                        text = "Notification access is required to alert you when reaching transit destinations and entering quiet zones.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = onRequestNotification,
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Amber500, contentColor = Color.Black)
                    ) {
                        Text("Enable Notifications", fontWeight = FontWeight.Bold)
                    }
                }

                !status.hasNotificationPolicyAccess -> {
                    Text(
                        text = "Do Not Disturb / Audio access allows Hush to automatically mute and restore your phone's ringer.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenDndSettings,
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text("Open DND Access Settings")
                    }
                }

                !status.isBatteryOptimizationIgnored -> {
                    Text(
                        text = "Battery Saver may freeze location scanning after 1-2 hours in your pocket. Disable battery optimization for 100% reliable 24/7 scanning.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = { PermissionHandler.requestIgnoreBatteryOptimizations(context) },
                        shape = RoundedCornerShape(20.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Amber500, contentColor = Color.Black)
                    ) {
                        Text("Enable 24/7 Background (No Restrictions)", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyState(
    message: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onAction) {
                Text(actionLabel)
            }
        }
    }
}
