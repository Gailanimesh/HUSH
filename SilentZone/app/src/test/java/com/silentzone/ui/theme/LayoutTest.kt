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

    // --- Content column ---

    @Test
    fun phoneColumnKeepsOnlyTheInsets() {
        assertEquals(0.dp to 0.dp, centredColumnGaps(width = 393.dp, left = 0.dp, right = 0.dp))
        // Landscape phone, 3-button bar on the right, cutout on the left: still narrower than the cap.
        assertEquals(32.dp to 48.dp, centredColumnGaps(width = 700.dp, left = 32.dp, right = 48.dp))
    }

    @Test
    fun wideColumnIsCappedAndCentred() {
        assertEquals(320.dp to 320.dp, centredColumnGaps(width = 1280.dp, left = 0.dp, right = 0.dp))
    }

    @Test
    fun wideColumnIsCentredBetweenUnevenInsets() {
        // 915 dp landscape phone: 835 dp between the insets, so 97.5 dp to spare on each side.
        val (left, right) = centredColumnGaps(width = 915.dp, left = 32.dp, right = 48.dp)
        assertEquals(129.5.dp, left)
        assertEquals(145.5.dp, right)
        assertEquals(640.dp, 915.dp - left - right)
    }

    @Test
    fun columnPaddingFollowsTheLayoutDirection() {
        val padding = ContentColumnPadding(width = 1000.dp, insets = PaddingValues(start = 40.dp, end = 0.dp))
        assertEquals(200.dp, padding.calculateLeftPadding(LayoutDirection.Ltr))
        assertEquals(160.dp, padding.calculateRightPadding(LayoutDirection.Ltr))
        // Right to left, the start inset is on the right.
        assertEquals(160.dp, padding.calculateLeftPadding(LayoutDirection.Rtl))
        assertEquals(200.dp, padding.calculateRightPadding(LayoutDirection.Rtl))
        assertEquals(0.dp, padding.calculateTopPadding())
        assertEquals(0.dp, padding.calculateBottomPadding())
    }

    @Test
    fun equalColumnPaddingsAreEqual() {
        val insets = PaddingValues(start = 48.dp)
        assertEquals(ContentColumnPadding(800.dp, insets), ContentColumnPadding(800.dp, insets))
        assertEquals(ContentColumnPadding(800.dp, insets).hashCode(), ContentColumnPadding(800.dp, insets).hashCode())
    }
}
