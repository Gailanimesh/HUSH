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
}
