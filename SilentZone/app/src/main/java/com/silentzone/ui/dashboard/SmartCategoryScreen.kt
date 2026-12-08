package com.silentzone.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Church
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.LocalHospital
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.silentzone.data.model.CategoryRule
import com.silentzone.data.places.Place
import com.silentzone.location.ProximityPolicy
import com.silentzone.ui.components.FieldLabel
import com.silentzone.ui.components.GroupedList
import com.silentzone.ui.components.ListRow
import com.silentzone.ui.components.RowDivider
import com.silentzone.ui.components.SegmentedChoice
import com.silentzone.ui.theme.Hush

fun categoryIcon(key: String?): ImageVector = when (key) {
    CategoryRule.CATEGORY_WORSHIP -> Icons.Filled.Church
    CategoryRule.CATEGORY_THEATER -> Icons.Filled.Movie
    CategoryRule.CATEGORY_OFFICE -> Icons.Filled.Business
    CategoryRule.CATEGORY_CAFE -> Icons.Filled.LocalCafe
    CategoryRule.CATEGORY_LIBRARY -> Icons.Filled.LocalLibrary
    CategoryRule.CATEGORY_COLLEGE -> Icons.Filled.School
    CategoryRule.CATEGORY_HEALTHCARE -> Icons.Filled.LocalHospital
    else -> Icons.Filled.Place
}

private val RADIUS_PRESETS = listOf(500, 1000, 2000, 5000)

/**
 * The Nearby tab, laid out as items of the home list so the hero scrolls away with it. [itemMotion]
 * gives each item Home's list motion.
 */
@OptIn(ExperimentalLayoutApi::class)
fun LazyListScope.nearbySection(
    selectedCategories: Set<String>,
    searchRadius: Int,
    places: List<Place>,
    scanState: ScanState,
    onToggleCategory: (String) -> Unit,
    onRadius: (Int) -> Unit,
    onSearch: () -> Unit,
    onOpenPlace: (Place) -> Unit,
    onViewOnMap: (Place) -> Unit,
    itemMotion: LazyItemScope.() -> Modifier = { Modifier }
) {
    item(key = "nearby-intro") {
        androidx.compose.foundation.layout.Column(itemMotion().padding(horizontal = 20.dp)) {
            Text(
                "Find cinemas, places of worship, libraries and offices around you, then save the ones you visit.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))
            FieldLabel("Look for")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DashboardViewModel.CATEGORY_LABELS.forEach { (key, label) ->
                    val selected = key in selectedCategories
                    FilterChip(
                        selected = selected,
                        onClick = { onToggleCategory(key) },
                        label = { Text(label) },
                        leadingIcon = { Icon(categoryIcon(key), contentDescription = null, modifier = Modifier.size(18.dp)) },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Hush.colors.quietContainer,
                            selectedLabelColor = Hush.colors.quiet,
                            selectedLeadingIconColor = Hush.colors.quiet
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true, selected = selected,
                            borderColor = Hush.colors.hairline, selectedBorderColor = Hush.colors.quiet
                        )
                    )
                }
            }
            Spacer(Modifier.height(20.dp))
            FieldLabel("Within")
            SegmentedChoice(
                options = RADIUS_PRESETS,
                selected = RADIUS_PRESETS.minBy { kotlin.math.abs(it - searchRadius) },
                onSelect = onRadius,
                label = { ProximityPolicy.formatDistance(it.toFloat()) },
                accent = Hush.colors.quiet
            )
            Spacer(Modifier.height(20.dp))
            val scanning = scanState is ScanState.Partial
            Button(
                onClick = onSearch,
                enabled = !scanning,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Hush.colors.quiet, contentColor = Hush.colors.onQuiet),
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                if (scanning) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Hush.colors.onQuiet)
                    Spacer(Modifier.width(12.dp))
                    Text("Searching near you")
                } else {
                    Text("Search near me", style = MaterialTheme.typography.titleMedium)
                }
            }
            val message = when (scanState) {
                is ScanState.Done -> if (scanState.count == 0) {
                    "Nothing found within ${ProximityPolicy.formatDistance(scanState.radiusMeters.toFloat())}. Try a wider distance or more kinds of place."
                } else null
                is ScanState.Partial -> "Searching… ${scanState.done} of ${scanState.total} kinds checked"
                is ScanState.Failed -> when (scanState.reason) {
                    ScanState.Failed.Reason.NO_LOCATION -> "Turn on location, or search a place by name."
                    ScanState.Failed.Reason.OFFLINE -> "Search needs internet. Check your connection and try again."
                    ScanState.Failed.Reason.UNAVAILABLE -> "Place search isn't responding right now. Try again in a minute."
                }
                else -> null
            }
            if (message != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (scanState is ScanState.Failed) Hush.colors.alert else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (places.isNotEmpty()) {
        item(key = "nearby-results-label") {
            Text(
                "${places.size} found. Tap one to set it up.",
                style = MaterialTheme.typography.titleSmall,
                modifier = itemMotion().padding(start = 20.dp, end = 20.dp, bottom = 10.dp)
            )
        }
        itemsIndexed(places, key = { _, p -> "place-${p.id}" }) { index, place ->
            val shape = groupShape(index, places.size)
            Box(itemMotion().padding(horizontal = 16.dp)) {
                GroupedList(shape = shape) {
                    ListRow(
                        onClick = { onOpenPlace(place) },
                        leading = {
                            Box(
                                Modifier.size(44.dp).clip(CircleShape).background(Hush.colors.quietContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(categoryIcon(place.category), contentDescription = null, tint = Hush.colors.quiet, modifier = Modifier.size(20.dp))
                            }
                        },
                        trailing = {
                            IconButton(onClick = { onViewOnMap(place) }) {
                                Icon(Icons.Filled.Map, contentDescription = "Show ${place.name} on the map", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    ) {
                        Text(place.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${place.typeLabel}, ${ProximityPolicy.formatDistance(place.distanceMeters.toFloat())} away",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (index < places.lastIndex) RowDivider()
                }
            }
        }
    }
}

/** Rounds only the outer corners so consecutive items read as one grouped list. */
fun groupShape(index: Int, count: Int): androidx.compose.ui.graphics.Shape {
    val r = 24.dp
    val top = if (index == 0) r else 0.dp
    val bottom = if (index == count - 1) r else 0.dp
    return androidx.compose.foundation.shape.RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}
