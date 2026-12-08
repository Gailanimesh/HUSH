package com.silentzone.ui.dashboard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.silentzone.ui.theme.Hush
import com.silentzone.ui.theme.HushSpring
import com.silentzone.ui.theme.LocalReduceMotion
import com.silentzone.ui.theme.MotionDuration
import com.silentzone.ui.theme.MotionEasing
import com.silentzone.ui.theme.hushSpring
import com.silentzone.ui.theme.hushTween
import com.silentzone.ui.theme.motionSpring

/**
 * The status-bar scrim is solid: even 6% see-through let the large hero title show behind the
 * clock and status icons on a real phone.
 */
private const val SCRIM_OPACITY = 1f

/**
 * Whether the tabs are pinned under the status bar: they have scrolled up to [pinAtPx], where the
 * pinned copy sits, or out of view above it. [tabsOffset] is null while the tabs aren't laid out.
 */
internal fun shouldPinTabs(tabsOffset: Int?, firstVisibleIndex: Int, tabsIndex: Int, pinAtPx: Int): Boolean =
    if (tabsOffset != null) tabsOffset <= pinAtPx else firstVisibleIndex > tabsIndex

/**
 * How solid the status-bar scrim is: clear at the top of the list, and fully there once content has
 * scrolled one bar's height under it, so the clock never sits on top of a word.
 */
internal fun statusScrimAlpha(firstVisibleIndex: Int, firstVisibleOffset: Int, barHeightPx: Float): Float = when {
    firstVisibleIndex > 0 -> 1f
    barHeightPx <= 0f -> 0f
    else -> (firstVisibleOffset / barHeightPx).coerceIn(0f, 1f)
}

/**
 * The status-bar scrim, or once the tabs reach the bar, a pinned copy of them, so another tab is
 * always one tap away however deep the list. Over the hero the scrim takes the hero's colour.
 */
@Composable
internal fun TopChrome(
    listState: LazyListState,
    topInsets: WindowInsets,
    columnPadding: PaddingValues,
    pinned: Boolean,
    heroBackground: State<Color>,
    overHero: Boolean,
    tab: HomeTab,
    places: Int,
    trips: Int,
    onSelect: (HomeTab) -> Unit
) {
    val page = MaterialTheme.colorScheme.background
    val heroShare = animateFloatAsState(if (overHero) 1f else 0f, hushTween(MotionDuration.Quick), label = "scrimOverHero")
    if (pinned) {
        Column(Modifier.fillMaxWidth().background(page)) {
            Spacer(Modifier.windowInsetsTopHeight(topInsets))
            SectionTabs(selected = tab, places = places, trips = trips, onSelect = onSelect, modifier = Modifier.padding(columnPadding))
            Spacer(Modifier.height(TabsBottomGap))
        }
    } else {
        Spacer(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(topInsets)
                .drawBehind {
                    val alpha = statusScrimAlpha(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, size.height)
                    if (alpha > 0f) drawRect(lerp(page, heroBackground.value, heroShare.value), alpha = alpha * SCRIM_OPACITY)
                }
        )
    }
}

// --- Tabs -----------------------------------------------------------------------------------

/** Room either side of a tab's label; with the row's own padding, labels start 20 dp in. */
private val TabPadding = 12.dp
private val TabRowPadding = 8.dp
private val TabCellVertical = 6.dp
private val TabIndicatorGap = 6.dp
private val TabIndicatorWidth = 20.dp
private val TabIndicatorHeight = 3.dp
private val TabCountRise = 4.dp

/** Where the tab indicator starts: under the start of the label, which is its right side in RTL. */
internal fun indicatorStart(cellLeft: Float, cellWidth: Float, labelInset: Float, indicatorWidth: Float, rtl: Boolean): Float =
    if (rtl) cellLeft + cellWidth - labelInset - indicatorWidth else cellLeft + labelInset

/**
 * Places, Trips and Nearby. One indicator slides between them and takes the tab's colour: lilac for
 * places, brass for trips. Each tab is a full 48 dp target with a pill-shaped press, and the row
 * scrolls sideways rather than squeezing a label when the text is very large.
 */
@Composable
internal fun SectionTabs(selected: HomeTab, places: Int, trips: Int, onSelect: (HomeTab) -> Unit, modifier: Modifier = Modifier) {
    val colors = Hush.colors
    val reduceMotion = LocalReduceMotion.current
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Each tab's left edge and width in the row: measured, since both follow the font scale and locale.
    val cells = remember { mutableStateMapOf<HomeTab, Pair<Float, Float>>() }
    val indicatorX = remember { Animatable(0f) }
    val indicatorShown = remember { mutableStateOf(false) }
    val indicatorColor = animateColorAsState(
        if (selected == HomeTab.TRIPS) colors.arrival else colors.quiet,
        hushTween(MotionDuration.Medium),
        label = "indicator"
    )
    val target = cells[selected]?.let { (left, width) ->
        with(density) { indicatorStart(left, width, TabPadding.toPx(), TabIndicatorWidth.toPx(), rtl) }
    }
    LaunchedEffect(target, reduceMotion) {
        if (target == null) return@LaunchedEffect
        if (!indicatorShown.value || reduceMotion) {
            indicatorX.snapTo(target)
            indicatorShown.value = true
        } else {
            indicatorX.animateTo(target, motionSpring(reduceMotion = false, kind = HushSpring.Settle))
        }
    }

    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = TabRowPadding)
            .drawBehind {
                // Until the slide has a starting point, draw straight from the measured tab, so a
                // freshly pinned row never shows a frame without its indicator.
                val x = if (indicatorShown.value) {
                    indicatorX.value
                } else {
                    val (left, width) = cells[selected] ?: return@drawBehind
                    indicatorStart(left, width, TabPadding.toPx(), TabIndicatorWidth.toPx(), rtl)
                }
                val height = TabIndicatorHeight.toPx()
                drawRoundRect(
                    color = indicatorColor.value,
                    topLeft = Offset(x, size.height - TabCellVertical.toPx() - height),
                    size = Size(TabIndicatorWidth.toPx(), height),
                    cornerRadius = CornerRadius(height / 2f)
                )
            }
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        HomeTab.entries.forEach { t ->
            val isSelected = t == selected
            val count = when (t) {
                HomeTab.PLACES -> places
                HomeTab.TRIPS -> trips
                HomeTab.NEARBY -> 0
            }
            val labelColor = animateColorAsState(
                if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                hushTween(MotionDuration.Quick),
                label = "tabLabel"
            )
            Column(
                Modifier
                    .onPlaced { coordinates ->
                        val bounds = coordinates.positionInParent().x to coordinates.size.width.toFloat()
                        if (cells[t] != bounds) cells[t] = bounds
                    }
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .selectable(selected = isSelected, role = Role.Tab, onClick = { onSelect(t) })
                    .padding(horizontal = TabPadding, vertical = TabCellVertical),
                verticalArrangement = Arrangement.Bottom
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    BasicText(
                        t.label,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        softWrap = false,
                        color = { labelColor.value }
                    )
                    TabCount(count)
                }
                // The indicator's lane; the row draws the one indicator in it.
                Spacer(Modifier.height(TabIndicatorGap + TabIndicatorHeight))
            }
        }
    }
}

/** A tab's count rolls a step when a place or trip is added or removed: up as it grows, down as it shrinks. */
@Composable
private fun TabCount(count: Int) {
    val rise = with(LocalDensity.current) { TabCountRise.roundToPx() }
    val fadeInSpec = hushTween<Float>(MotionDuration.Medium, MotionEasing.EmphasizedDecelerate)
    val slideSpec = hushTween<IntOffset>(MotionDuration.Medium, MotionEasing.EmphasizedDecelerate)
    val fadeOutSpec = hushTween<Float>(MotionDuration.Quick, MotionEasing.EmphasizedAccelerate)
    val sizeSpec = hushSpring<IntSize>(visibilityThreshold = IntSize.VisibilityThreshold)
    AnimatedContent(
        targetState = count,
        transitionSpec = {
            val step = if (targetState > initialState) rise else -rise
            (fadeIn(fadeInSpec) + slideInVertically(slideSpec) { step }) togetherWith
                (fadeOut(fadeOutSpec) + slideOutVertically(slideSpec) { -step }) using
                SizeTransform(clip = false) { _, _ -> sizeSpec }
        },
        label = "count"
    ) { shown ->
        if (shown > 0) {
            Row {
                Spacer(Modifier.width(5.dp))
                Text(
                    "$shown",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
