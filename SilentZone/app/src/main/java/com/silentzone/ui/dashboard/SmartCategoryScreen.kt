package com.silentzone.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Church
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.silentzone.data.model.CategoryRule
import com.silentzone.data.places.DiscoveredPlace
import com.silentzone.ui.theme.Emerald600

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartCategoryScreen(
    viewModel: DashboardViewModel,
    onPlaceSelected: (DiscoveredPlace) -> Unit,
    onPlaceViewOnMap: (DiscoveredPlace) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val selectedCategories by viewModel.selectedCategories.collectAsState()
    val searchRadius by viewModel.searchRadius.collectAsState()
    val discoveredPlaces by viewModel.discoveredPlaces.collectAsState()
    val isScanning by viewModel.isScanningPlaces.collectAsState()
    val scanMessage by viewModel.scanStatusMessage.collectAsState()

    val availableCategories = listOf(
        Triple(CategoryRule.CATEGORY_WORSHIP, "Worship Places", Icons.Default.Church),
        Triple(CategoryRule.CATEGORY_THEATER, "Theaters & Cinemas", Icons.Default.Movie),
        Triple(CategoryRule.CATEGORY_OFFICE, "Offices & Meetings", Icons.Default.Business),
        Triple(CategoryRule.CATEGORY_CAFE, "Cafes & Study", Icons.Default.LocalCafe),
        Triple(CategoryRule.CATEGORY_LIBRARY, "Libraries", Icons.Default.LocalLibrary),
        Triple(CategoryRule.CATEGORY_COLLEGE, "Colleges & Schools", Icons.Default.School),
        Triple(CategoryRule.CATEGORY_HEALTHCARE, "Hospitals", Icons.Default.LocalHospital)
    )

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Header Information Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                ),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.TravelExplore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Discover Silent Places Nearby",
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Pick the categories and radius to search around your live GPS location. Tap any detected venue to view on map or configure it as a custom Silence Zone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2. Filter Options Section
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Select Categories to Search",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    availableCategories.forEach { (catKey, label, icon) ->
                        val isSelected = selectedCategories.contains(catKey)
                        FilterChip(
                            selected = isSelected,
                            onClick = { viewModel.toggleCategoryFilter(catKey) },
                            label = { Text(label, fontSize = 12.sp, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal) },
                            leadingIcon = {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                }
            }
        }

        // 3. Radius Control Card (Properly aligned with scale bounds and dedicated Quick Presets)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Search Radius",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = if (searchRadius >= 1000) "${"%.1f".format(searchRadius / 1000f)} km" else "${searchRadius} m",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Fluid Continuous Slider
                    Slider(
                        value = searchRadius.toFloat(),
                        onValueChange = { viewModel.setSearchRadius(it.toInt()) },
                        valueRange = 300f..5000f,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Track Scale Endpoints (Aligned directly with the slider track ends)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "300 m",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "5.0 km",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Labeled Quick Presets Row
                    Text(
                        text = "Quick Presets",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(500 to "500m", 1000 to "1 km", 2000 to "2 km", 3000 to "3 km", 5000 to "5 km").forEach { (rad, label) ->
                            val isSelected = searchRadius == rad
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { viewModel.setSearchRadius(rad) }
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Scan Button
        item {
            Button(
                onClick = { viewModel.scanNearbyQuietPlaces() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                enabled = !isScanning,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                if (isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Acquiring GPS & Scanning...", fontWeight = FontWeight.Bold)
                } else {
                    Icon(imageVector = Icons.Default.Radar, contentDescription = null)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Scan Nearby Places", fontWeight = FontWeight.Bold)
                }
            }
        }

        // 5. Scan Feedback Status Message
        if (scanMessage.isNotBlank()) {
            item {
                Text(
                    text = scanMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = Emerald600,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // 6. Discovered Places Results List
        if (discoveredPlaces.isNotEmpty()) {
            item {
                Text(
                    text = "Discovered Places (${discoveredPlaces.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            items(discoveredPlaces, key = { it.id }) { place ->
                DiscoveredPlaceCard(
                    place = place,
                    onSelect = { onPlaceSelected(place) },
                    onViewOnMap = { onPlaceViewOnMap(place) }
                )
            }
        }
    }
}

@Composable
fun DiscoveredPlaceCard(
    place: DiscoveredPlace,
    onSelect: () -> Unit,
    onViewOnMap: () -> Unit = {}
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect() },
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = place.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusBadge(
                        text = place.categoryLabel,
                        bgColor = MaterialTheme.colorScheme.surfaceVariant,
                        textColor = MaterialTheme.colorScheme.primary
                    )
                    StatusBadge(
                        text = "${place.distanceMeters}m away",
                        bgColor = MaterialTheme.colorScheme.surfaceVariant,
                        textColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // View on Map Action Button (tapping anywhere else on the card selects the place to add zone)
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.clickable { onViewOnMap() }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Place,
                        contentDescription = "View on Map",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Map",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

fun getCategoryIcon(categoryKey: String): ImageVector {
    return when (categoryKey) {
        CategoryRule.CATEGORY_WORSHIP -> Icons.Default.Church
        CategoryRule.CATEGORY_THEATER -> Icons.Default.Movie
        CategoryRule.CATEGORY_OFFICE -> Icons.Default.Business
        CategoryRule.CATEGORY_CAFE -> Icons.Default.LocalCafe
        CategoryRule.CATEGORY_LIBRARY -> Icons.Default.LocalLibrary
        CategoryRule.CATEGORY_COLLEGE -> Icons.Default.School
        CategoryRule.CATEGORY_HEALTHCARE -> Icons.Default.LocalHospital
        else -> Icons.Default.TravelExplore
    }
}
