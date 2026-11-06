package com.silentzone.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeModeTest {

    @Test
    fun systemFollowsTheSystem() {
        assertTrue(AppThemeMode.SYSTEM.isDark(systemDark = true))
        assertFalse(AppThemeMode.SYSTEM.isDark(systemDark = false))
    }

    @Test
    fun aChosenThemeIgnoresTheSystem() {
        assertTrue(AppThemeMode.DARK.isDark(systemDark = false))
        assertFalse(AppThemeMode.LIGHT.isDark(systemDark = true))
    }

    @Test
    fun windowIsThePageColour() {
        // What shows for a moment on recreation must match Home's page, or it flashes.
        assertEquals(Velvet, windowBackground(dark = true))
        assertEquals(Mist, windowBackground(dark = false))
    }
}
