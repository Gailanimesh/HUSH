package com.silentzone.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HushComponentsTest {

    // --- Press scale ---

    @Test
    fun restingButtonIsFullSize() {
        assertEquals(1f, pressScale(progress = 0f, widthPx = 900f, maxShrinkPx = 36f), 0f)
    }

    @Test
    fun pressedPhoneButtonSinksTo97Percent() {
        assertEquals(0.97f, pressScale(progress = 1f, widthPx = 300f, maxShrinkPx = 36f), 0.0001f)
    }

    @Test
    fun wideButtonSinksNoMoreThanTheCap() {
        // 3% of a 2000 px tablet button would be 60 px; it stops at 36.
        assertEquals(1f - 36f / 2000f, pressScale(progress = 1f, widthPx = 2000f, maxShrinkPx = 36f), 0.0001f)
    }

    @Test
    fun pressScaleFollowsTheSpringPartWay() {
        assertEquals(0.985f, pressScale(progress = 0.5f, widthPx = 300f, maxShrinkPx = 36f), 0.0001f)
    }

    @Test
    fun unmeasuredButtonDoesNotScale() {
        assertEquals(1f, pressScale(progress = 1f, widthPx = 0f, maxShrinkPx = 36f), 0f)
    }

    // --- Segmented layout ---

    private val radii = listOf("500 m", "1 km", "2 km", "5 km")

    @Test
    fun labelsThatFitStayOnOneLine() {
        val layout = segmentLayoutFor(radii, hasIcons = false) { _, _ -> true }
        assertEquals(SegmentLayout.Inline, layout)
    }

    @Test
    fun labelsWrapToTwoLinesBeforeTheyStack() {
        val layout = segmentLayoutFor(radii, hasIcons = false) { _, layout -> layout != SegmentLayout.Inline }
        assertEquals(SegmentLayout.InlineWrapped, layout)
    }

    @Test
    fun oneLongLabelDecidesForTheWholeRow() {
        val layout = segmentLayoutFor(radii, hasIcons = false) { label, layout ->
            layout != SegmentLayout.Inline || label != "500 m"
        }
        assertEquals(SegmentLayout.InlineWrapped, layout)
    }

    @Test
    fun iconsMoveAboveTheLabelBeforeTheOptionsStack() {
        val layout = segmentLayoutFor(listOf("Vibrate", "Silent", "DND"), hasIcons = true) { _, layout ->
            layout == SegmentLayout.Stacked
        }
        assertEquals(SegmentLayout.Stacked, layout)
    }

    @Test
    fun withoutIconsStackingIsSkipped() {
        val layout = segmentLayoutFor(radii, hasIcons = false) { _, layout -> layout == SegmentLayout.Stacked }
        assertEquals(SegmentLayout.List, layout)
    }

    @Test
    fun nothingFitsMeansOneOptionPerLine() {
        val layout = segmentLayoutFor(listOf("Sound and vibrate", "Vibrate only"), hasIcons = true) { _, _ -> false }
        assertEquals(SegmentLayout.List, layout)
    }

    // --- Word breaks ---

    @Test
    fun breakingAtASpaceKeepsWordsWhole() {
        // "Sound and " / "vibrate": the first line ends after the space.
        assertFalse(breaksInsideWord("Sound and vibrate", listOf(10, 17)))
        // "500 " / "m": the unit moves down whole.
        assertFalse(breaksInsideWord("500 m", listOf(4, 5)))
    }

    @Test
    fun aWordWiderThanTheLineIsCaught() {
        assertTrue(breaksInsideWord("Thiruvananthapuram", listOf(10, 18)))
        assertTrue(breaksInsideWord("500 m", listOf(2, 5)))
    }

    @Test
    fun breakingAfterAHyphenIsFine() {
        assertFalse(breaksInsideWord("Wi-Fi off", listOf(3, 9)))
    }

    @Test
    fun oneLineNeverBreaks() {
        assertFalse(breaksInsideWord("Vibrate", listOf(7)))
        assertFalse(breaksInsideWord("", emptyList()))
    }

    // --- Thumb ---

    @Test
    fun thumbCoversOnlyTheOptionsItIsOver() {
        assertEquals(1f, thumbCover(position = 1f, index = 1), 0f)
        assertEquals(0f, thumbCover(position = 1f, index = 0), 0f)
        assertEquals(0f, thumbCover(position = 1f, index = 3), 0f)
        // Halfway between the first two options, each is half covered.
        assertEquals(0.5f, thumbCover(position = 0.5f, index = 0), 0.0001f)
        assertEquals(0.5f, thumbCover(position = 0.5f, index = 1), 0.0001f)
    }

    @Test
    fun thumbStartsAtItsCellLeftToRight() {
        assertEquals(0f, thumbStart(position = 0f, cellSize = 100f, trackSize = 300f, mirrored = false), 0f)
        assertEquals(150f, thumbStart(position = 1.5f, cellSize = 100f, trackSize = 300f, mirrored = false), 0f)
        assertEquals(200f, thumbStart(position = 2f, cellSize = 100f, trackSize = 300f, mirrored = false), 0f)
    }

    @Test
    fun thumbIsMirroredRightToLeft() {
        // The first option sits at the right edge.
        assertEquals(200f, thumbStart(position = 0f, cellSize = 100f, trackSize = 300f, mirrored = true), 0f)
        assertEquals(100f, thumbStart(position = 1f, cellSize = 100f, trackSize = 300f, mirrored = true), 0f)
        assertEquals(0f, thumbStart(position = 2f, cellSize = 100f, trackSize = 300f, mirrored = true), 0f)
    }

    // --- "You" dot ---

    @Test
    fun youDotSitsOnTheBearingFromTheCentre() {
        // Due east (90°), exactly on the edge of a 150 m zone: one ring radius to the right.
        val dot = youDotOffset(radiusMeters = 150f, distanceMeters = 150f, bearingDegrees = 90f, paused = false)!!
        assertEquals(1f, dot.x, 0.0001f)
        assertEquals(0f, dot.y, 0.0001f)
        // Due north is up, which is negative y on screen.
        val north = youDotOffset(radiusMeters = 150f, distanceMeters = 75f, bearingDegrees = 0f, paused = false)!!
        assertEquals(0f, north.x, 0.0001f)
        assertEquals(-0.5f, north.y, 0.0001f)
    }

    @Test
    fun youDotStaysInsideTheGlyph() {
        val far = youDotOffset(radiusMeters = 150f, distanceMeters = 400f, bearingDegrees = 180f, paused = false)!!
        assertEquals(1.45f, far.y, 0.0001f)
    }

    @Test
    fun youDotHidesWhenPausedUnlocatedOrFarAway() {
        assertEquals(null, youDotOffset(150f, 50f, 90f, paused = true))
        assertEquals(null, youDotOffset(150f, null, 90f, paused = false))
        assertEquals(null, youDotOffset(150f, 50f, null, paused = false))
        assertEquals(null, youDotOffset(150f, 450f, 90f, paused = false))
    }

    @Test
    fun youDotUsesTheZonesWorkingRadius() {
        // Radii under 100 m are treated as 100 m, so 100 m away is on the edge.
        val dot = youDotOffset(radiusMeters = 50f, distanceMeters = 100f, bearingDegrees = 90f, paused = false)!!
        assertEquals(1f, dot.x, 0.0001f)
    }
}
