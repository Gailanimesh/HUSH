package com.silentzone.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class LayoutTest {

    private val insets = PaddingValues(start = 48.dp, top = 24.dp, end = 0.dp, bottom = 16.dp)
    private val breathingRoom = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp)

    @Test
    fun paddingsAddSideBySide() {
        val sum = insets + breathingRoom
        assertEquals(68.dp, sum.calculateLeftPadding(LayoutDirection.Ltr))
        assertEquals(20.dp, sum.calculateRightPadding(LayoutDirection.Ltr))
        assertEquals(24.dp, sum.calculateTopPadding())
        assertEquals(112.dp, sum.calculateBottomPadding())
    }

    @Test
    fun startAndEndFollowTheLayoutDirection() {
        val sum = insets + breathingRoom
        // Right to left, start is on the right.
        assertEquals(20.dp, sum.calculateLeftPadding(LayoutDirection.Rtl))
        assertEquals(68.dp, sum.calculateRightPadding(LayoutDirection.Rtl))
    }

    @Test
    fun equalSumsAreEqual() {
        assertEquals(insets + breathingRoom, insets + breathingRoom)
        assertEquals((insets + breathingRoom).hashCode(), (insets + breathingRoom).hashCode())
    }

    @Test
    fun contentStopsGrowingAt640() {
        assertEquals(640.dp, MaxContentWidth)
    }
}
