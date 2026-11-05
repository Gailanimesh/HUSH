package com.silentzone.ui.map

import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.BackgroundLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.backgroundColor
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.fillExtrusionColor
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.SymbolLayer

private const val BACKGROUND = "#15111B"
private const val WATER = "#1B2232"
private const val LAND = "#1E1826"
private const val GREEN = "#221B2B"
private const val BUILDING = "#2A2234"
private const val ROAD = "#3A3046"
private const val ROAD_MAJOR = "#4A3F57"
private const val LABEL = "#E6DEEC"
private val MAJOR_ROADS = listOf("motorway", "trunk", "primary")
private val GREEN_HINTS = listOf("park", "wood", "grass", "landcover", "forest")

/** Recolours a light OpenFreeMap style in place with Hush's dark palette (no colour inversion). */
internal fun applyDarkOverrides(style: Style) {
    for (layer in style.layers) {
        val id = layer.id
        when (layer) {
            is BackgroundLayer -> layer.setProperties(backgroundColor(BACKGROUND))
            is FillLayer -> layer.setProperties(
                fillColor(
                    when {
                        "water" in id -> WATER
                        "building" in id -> BUILDING
                        GREEN_HINTS.any { it in id } -> GREEN
                        else -> LAND
                    }
                )
            )
            is FillExtrusionLayer -> layer.setProperties(fillExtrusionColor(BUILDING))
            is LineLayer -> layer.setProperties(
                lineColor(
                    when {
                        "water" in id -> WATER
                        MAJOR_ROADS.any { it in id } -> ROAD_MAJOR
                        else -> ROAD
                    }
                )
            )
            is SymbolLayer -> layer.setProperties(
                textColor(LABEL),
                textHaloColor(BACKGROUND),
                textHaloWidth(1.2f)
            )
        }
    }
}
