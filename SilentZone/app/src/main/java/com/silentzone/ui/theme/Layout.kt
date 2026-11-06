package com.silentzone.ui.theme

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/*
 * Fit. Every edge-to-edge surface keeps touch targets and text clear of the system bars and display
 * cutouts on each side it touches; backgrounds may still bleed under them. In landscape that means
 * the sides too: the 3-button bar and the cutout move to a side edge.
 */

/** The bars and cutouts at the left and right edges (landscape navigation bar, side cutout). */
val WindowInsets.Companion.safeHorizontal: WindowInsets
    @Composable @NonRestartableComposable
    get() = safeDrawing.only(WindowInsetsSides.Horizontal)

/** The end edge only: the floating action button's inset, which Material3's Scaffold leaves out. */
val WindowInsets.Companion.safeEnd: WindowInsets
    @Composable @NonRestartableComposable
    get() = safeDrawing.only(WindowInsetsSides.End)

/** The sides and the bottom: what a full-height scrolling list pads its content by. */
val WindowInsets.Companion.safeHorizontalAndBottom: WindowInsets
    @Composable @NonRestartableComposable
    get() = safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)

/** Two paddings added side by side, such as a list's insets and its own breathing room. */
operator fun PaddingValues.plus(other: PaddingValues): PaddingValues = SummedPadding(this, other)

private class SummedPadding(private val a: PaddingValues, private val b: PaddingValues) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
        a.calculateLeftPadding(layoutDirection) + b.calculateLeftPadding(layoutDirection)

    override fun calculateTopPadding(): Dp = a.calculateTopPadding() + b.calculateTopPadding()

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
        a.calculateRightPadding(layoutDirection) + b.calculateRightPadding(layoutDirection)

    override fun calculateBottomPadding(): Dp = a.calculateBottomPadding() + b.calculateBottomPadding()

    override fun equals(other: Any?): Boolean = other is SummedPadding && other.a == a && other.b == b

    override fun hashCode(): Int = 31 * a.hashCode() + b.hashCode()

    override fun toString(): String = "SummedPadding($a + $b)"
}

/** Reading and control columns stop growing here, so lines stay readable on wide windows. */
val MaxContentWidth = 640.dp

/**
 * The one content-width rule: fills the width on phones, and on wider windows (foldables, tablets,
 * landscape) caps the element at [max] and centres it.
 */
fun Modifier.contentWidth(max: Dp = MaxContentWidth): Modifier =
    fillMaxWidth()
        .wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = max)
        .fillMaxWidth()

/**
 * How far a column of at most [max] sits from the left and right of a [width]-wide window: the inset
 * on that side, plus an even share of whatever is left over the cap, so the column is centred
 * between the insets.
 */
internal fun centredColumnGaps(width: Dp, left: Dp, right: Dp, max: Dp = MaxContentWidth): Pair<Dp, Dp> {
    val spare = ((width - left - right - max) / 2).coerceAtLeast(0.dp)
    return (left + spare) to (right + spare)
}

/**
 * [contentWidth] for a lazy list, whose items can't centre themselves: side padding that keeps the
 * list's content clear of [insets] and, on wide windows, caps it at [max] and centres it. [width] is
 * the list's own width. The insets are read when the list measures, so a change to them re-lays out
 * the list without recomposing it. Top and bottom are left to the caller.
 */
class ContentColumnPadding(
    private val width: Dp,
    private val insets: PaddingValues,
    private val max: Dp = MaxContentWidth
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = gaps(layoutDirection).first

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = gaps(layoutDirection).second

    override fun calculateTopPadding(): Dp = 0.dp

    override fun calculateBottomPadding(): Dp = 0.dp

    private fun gaps(layoutDirection: LayoutDirection) = centredColumnGaps(
        width,
        insets.calculateLeftPadding(layoutDirection),
        insets.calculateRightPadding(layoutDirection),
        max
    )

    override fun equals(other: Any?): Boolean =
        other is ContentColumnPadding && other.width == width && other.insets == insets && other.max == max

    override fun hashCode(): Int = (31 * width.hashCode() + insets.hashCode()) * 31 + max.hashCode()

    override fun toString(): String = "ContentColumnPadding(width=$width, insets=$insets, max=$max)"
}
