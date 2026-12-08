package com.silentzone.ui.dashboard

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.silentzone.ui.theme.HushSpring
import com.silentzone.ui.theme.LocalReduceMotion
import com.silentzone.ui.theme.MotionDuration
import com.silentzone.ui.theme.MotionEasing
import com.silentzone.ui.theme.motionSpring
import com.silentzone.ui.theme.motionTween
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** A tab's rows drift in this far from the side they come from: fixed, so tablets don't slide further. */
private val TabDrift = 12.dp

/** On a cold start, Home's parts rise this far into place as the splash lifts. */
private val IntroRise = 8.dp
private const val INTRO_STAGGER = 60
internal const val INTRO_DURATION = MotionDuration.Medium + 2 * INTRO_STAGGER

/**
 * How far [group] has risen into place at [time], from 0 to 1 of the cold-start intro. Group 0 is
 * the hero's words, 1 the setup card and tabs, 2 the rows; each starts 60 ms after the one before
 * and takes the Medium duration, so the whole rise is over in 400 ms.
 */
internal fun introProgress(time: Float, group: Int): Float {
    val elapsed = time * INTRO_DURATION - group * INTRO_STAGGER
    return MotionEasing.EmphasizedDecelerate.transform((elapsed / MotionDuration.Medium).coerceIn(0f, 1f))
}

private val ItemFadeIn = motionTween<Float>(
    reduceMotion = false,
    durationMillis = MotionDuration.FadeThroughIn,
    easing = MotionEasing.EmphasizedDecelerate,
    delayMillis = MotionDuration.FadeThroughOut
)
private val ItemFadeOut = motionTween<Float>(
    reduceMotion = false,
    durationMillis = MotionDuration.FadeThroughOut,
    easing = MotionEasing.EmphasizedAccelerate
)
private val ItemPlacement = motionSpring(reduceMotion = false, kind = HushSpring.Settle, visibilityThreshold = IntOffset.VisibilityThreshold)

/**
 * Home's shared motion. List items fade through when they arrive or leave and glide when the list
 * around them changes; a tab's rows drift in from the side of the tab they came from; and on a cold
 * start the screen rises into place as the splash lifts, while the hero glyph unfolds from the
 * splash's line. Everything here is read while placing or drawing, never while composing.
 */
@Stable
internal class HomeMotion(val reduceMotion: Boolean, firstTab: HomeTab, hidden: Boolean) {
    private var arrivingTab by mutableStateOf(firstTab)
    private var shownTab = firstTab
    private val drift = Animatable(0f)
    private val intro = Animatable(if (hidden) 0f else 1f)

    /** True while the cold-start rise plays. */
    val introRunning by derivedStateOf { intro.value < 1f }

    /** How far through the rise Home is, from 0 to 1; read while drawing. */
    val introTime: Float get() = intro.value

    /** True until the rise starts: the hero glyph waits folded, like the mark on the splash. */
    var glyphWaiting by mutableStateOf(hidden)
        private set

    suspend fun rise() {
        glyphWaiting = false
        intro.animateTo(1f, motionTween(reduceMotion, INTRO_DURATION, LinearEasing))
    }

    suspend fun showTab(tab: HomeTab, rtl: Boolean) {
        val from = shownTab
        shownTab = tab
        arrivingTab = tab
        if (from == tab || reduceMotion) return
        // Going forward the rows come from the right (the left in RTL), going back from the other side.
        val forward = (tab.ordinal > from.ordinal) != rtl
        drift.snapTo(if (forward) TabDrift.value else -TabDrift.value)
        drift.animateTo(
            0f,
            motionTween(false, MotionDuration.FadeThroughIn, MotionEasing.EmphasizedDecelerate, MotionDuration.FadeThroughOut)
        )
    }

    /** The sideways drift of [tab]'s rows; rows leaving with the old tab stay where they are. */
    fun driftPx(tab: HomeTab, density: Density): Int =
        if (tab == arrivingTab) with(density) { drift.value.dp.roundToPx() } else 0
}

/** The cold-start rise for [group] (see [introProgress]); nothing once it is over. */
internal fun Modifier.introRise(motion: HomeMotion, group: Int): Modifier = if (!motion.introRunning) {
    this
} else {
    graphicsLayer {
        val p = introProgress(motion.introTime, group)
        alpha = p
        translationY = (1f - p) * IntroRise.toPx()
    }
}

@Composable
internal fun rememberHomeMotion(tab: HomeTab, listsLoaded: Boolean): HomeMotion {
    val reduceMotion = LocalReduceMotion.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The rise plays once per launch; after a rotation Home is simply there.
    var introPending by rememberSaveable { mutableStateOf(true) }
    val motion = remember(reduceMotion) { HomeMotion(reduceMotion, tab, hidden = introPending && !reduceMotion) }
    val loaded by rememberUpdatedState(listsLoaded)
    LaunchedEffect(motion) {
        if (!introPending) return@LaunchedEffect
        // It starts as the splash lifts, once the lists are in. A slow database never keeps Home hidden.
        withTimeoutOrNull(DashboardViewModel.LOAD_WAIT_MS) { snapshotFlow { loaded }.first { it } }
        introPending = false
        motion.rise()
    }
    LaunchedEffect(motion, tab) { motion.showTab(tab, rtl) }
    return motion
}

/**
 * Motion for an item below the hero, in the lazy list's item [scope]: it fades through as it arrives
 * or leaves and glides when the list around it changes. A tab's own rows ([tab]) also drift in when
 * the tab changes.
 */
internal fun Modifier.homeItem(scope: LazyItemScope, motion: HomeMotion, tab: HomeTab? = null): Modifier {
    val placed = if (motion.reduceMotion) this else with(scope) { this@homeItem.animateItem(ItemFadeIn, ItemPlacement, ItemFadeOut) }
    val drifting = if (tab == null) placed else placed.offset { IntOffset(motion.driftPx(tab, this), 0) }
    return drifting.introRise(motion, group = if (tab == null) 1 else 2)
}

/**
 * Changing the theme dims the house lights instead of flicking a switch: [change] photographs the
 * screen, applies the new theme underneath and fades the photograph away. Under reduce motion, or
 * when a photograph can't be taken, the theme simply changes.
 */
@Stable
internal class ThemeCrossfade(val layer: GraphicsLayer, private val scope: CoroutineScope) {
    /** The screen in the old theme, while it fades. */
    var photo by mutableStateOf<ImageBitmap?>(null)
        private set
    val fade = Animatable(0f)
    private var running: Job? = null

    fun change(reduceMotion: Boolean, apply: () -> Unit) {
        if (reduceMotion || running?.isActive == true) {
            apply()
            return
        }
        running = scope.launch {
            val shot = try {
                layer.toImageBitmap()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (shot == null) {
                apply()
                return@launch
            }
            fade.snapTo(1f)
            photo = shot
            apply()
            try {
                fade.animateTo(0f, motionTween(reduceMotion = false, durationMillis = MotionDuration.Medium))
            } finally {
                photo = null
            }
        }
    }
}

@Composable
internal fun rememberThemeCrossfade(): ThemeCrossfade {
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    return remember(layer, scope) { ThemeCrossfade(layer, scope) }
}

/** Records the screen for [ThemeCrossfade] as it draws, and lays the fading photograph on top. */
internal fun Modifier.themeCrossfade(crossfade: ThemeCrossfade): Modifier = drawWithContent {
    crossfade.layer.record { this@drawWithContent.drawContent() }
    drawLayer(crossfade.layer)
    crossfade.photo?.let { drawImage(it, alpha = crossfade.fade.value) }
}
