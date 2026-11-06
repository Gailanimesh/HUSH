package com.silentzone.places

import com.silentzone.ui.map.MapStyles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapStylesTest {

    @Test
    fun freeStylesNeedNoKey() {
        assertTrue(MapStyles.url(useOla = false, dark = false, satellite = false).startsWith("https://tiles.openfreemap.org/styles/"))
        assertTrue(MapStyles.url(useOla = false, dark = true, satellite = false).startsWith("https://tiles.openfreemap.org/styles/"))
        assertTrue(MapStyles.freeFallback(dark = true).startsWith("https://tiles.openfreemap.org/styles/"))
    }

    @Test
    fun satelliteUnavailableWithoutOla() {
        assertFalse(MapStyles.satelliteAvailable(false))
    }

    @Test
    fun darkOverridesOnlyForFreeDark() {
        assertTrue(MapStyles.needsDarkOverrides(useOla = false, dark = true))
        assertFalse(MapStyles.needsDarkOverrides(useOla = false, dark = false))
        assertFalse(MapStyles.needsDarkOverrides(useOla = true, dark = true))
        assertFalse(MapStyles.needsDarkOverrides(useOla = true, dark = false))
    }

    @Test
    fun lightAndDarkShareLibertyBase() {
        assertEquals(MapStyles.freeFallback(false), MapStyles.freeFallback(true))
    }

    // Ola URLs carry the real BuildConfig key: only assertTrue/assertFalse here, so a failure
    // never prints a URL into the test report.
    @Test
    fun olaStylesCarryKeyAndDifferByTheme() {
        val light = MapStyles.url(useOla = true, dark = false, satellite = false)
        val dark = MapStyles.url(useOla = true, dark = true, satellite = false)
        assertTrue(light != dark)
        for (url in listOf(light, dark)) {
            assertTrue(url.startsWith(OLA_STYLES))
            assertTrue(url.contains("/style.json?"))
            assertTrue(url.contains("api_key="))
        }
    }

    @Test
    fun satelliteAvailabilityMatchesOla() {
        assertTrue(MapStyles.satelliteAvailable(true))
        assertFalse(MapStyles.satelliteAvailable(false))

        val satellite = MapStyles.url(useOla = true, dark = false, satellite = true)
        assertTrue(satellite.startsWith(OLA_STYLES))
        assertTrue(satellite.contains("api_key="))
        assertTrue(satellite != MapStyles.url(useOla = true, dark = false, satellite = false))
        assertTrue(satellite != MapStyles.url(useOla = true, dark = true, satellite = false))
        // Imagery has no theme.
        assertTrue(satellite == MapStyles.url(useOla = true, dark = true, satellite = true))
        // Without Ola there is no satellite source; the free style is used.
        assertTrue(MapStyles.url(useOla = false, dark = false, satellite = true).startsWith("https://tiles.openfreemap.org/styles/"))
    }

    @Test
    fun satelliteZoomIsCappedWhereOlaImageryEnds() {
        assertEquals(14.0, MapStyles.SATELLITE_MAX_ZOOM, 0.0)
    }

    private companion object {
        const val OLA_STYLES = "https://api.olamaps.io/tiles/vector/v1/styles/"
    }
}
