package com.silentzone.ui.map

/** Chooses the vector style URL for [HushMap]. Ola styles are added in a later task. */
object MapStyles {
    // OpenFreeMap's own "dark" style has no POI layers, so tapping businesses would not work.
    // Liberty is used for both themes and recoloured at runtime when dark (see MapDarkTheme).
    private const val LIBERTY = "https://tiles.openfreemap.org/styles/liberty"

    @Suppress("UNUSED_PARAMETER")
    fun url(useOla: Boolean, dark: Boolean, satellite: Boolean): String = LIBERTY

    @Suppress("UNUSED_PARAMETER")
    fun satelliteAvailable(useOla: Boolean): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    fun freeFallback(dark: Boolean): String = LIBERTY

    /** True when the free light style is in use and must be recoloured for dark mode. */
    fun needsDarkOverrides(useOla: Boolean, dark: Boolean): Boolean = !useOla && dark
}
