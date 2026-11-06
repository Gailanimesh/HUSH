package com.silentzone.ui.map

import com.silentzone.BuildConfig
import java.net.URLEncoder

/** Chooses the vector style URL for [HushMap]. */
object MapStyles {
    // OpenFreeMap's own "dark" style has no POI layers, so tapping businesses would not work.
    // Liberty is used for both themes and recoloured at runtime when dark (see MapDarkTheme).
    private const val LIBERTY = "https://tiles.openfreemap.org/styles/liberty"

    // Ids from Ola's /tiles/vector/v1/styles.json (checked 2026-11-05). Ola has a real dark style.
    // The satellite style is the only one with a raster imagery source (Ola's "earth" styles are
    // vector-only); it carries Ola's labels and POI layers over imagery up to zoom 14, India only.
    // Tiles, sprites and glyphs need the key too: OlaMapAuth adds it to those requests.
    private const val OLA_STYLES = "https://api.olamaps.io/tiles/vector/v1/styles/"
    private const val OLA_LIGHT = "default-light-standard"
    private const val OLA_DARK = "default-dark-standard"
    private const val OLA_SATELLITE = "default-dark-standard-satellite"

    // Measured 2026-11-06: Ola's satellite TileJSON maxzoom is 14 and the imagery is about 10 m per
    // pixel (256 px tiles; past zoom 14 they are only resampled). MapLibre draws 256 px raster
    // tiles at tileSize 512 by default, so zoom 14 is already stretched 2x.
    const val SATELLITE_MAX_ZOOM = 14.0

    fun url(useOla: Boolean, dark: Boolean, satellite: Boolean): String {
        if (!useOla) return LIBERTY
        val style = when {
            satellite -> OLA_SATELLITE
            dark -> OLA_DARK
            else -> OLA_LIGHT
        }
        return "$OLA_STYLES$style/style.json?api_key=${URLEncoder.encode(BuildConfig.OLA_MAPS_API_KEY, "UTF-8")}"
    }

    fun satelliteAvailable(useOla: Boolean): Boolean = useOla

    @Suppress("UNUSED_PARAMETER")
    fun freeFallback(dark: Boolean): String = LIBERTY

    /** True when the free light style is in use and must be recoloured for dark mode. */
    fun needsDarkOverrides(useOla: Boolean, dark: Boolean): Boolean = !useOla && dark
}
