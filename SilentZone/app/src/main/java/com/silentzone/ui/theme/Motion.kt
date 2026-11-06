package com.silentzone.ui.theme

import android.animation.ValueAnimator
import android.content.Context
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/*
 * Motion — "house lights down".
 * Calm, deliberate and confident, like lights dimming in a theatre. Arrivals decelerate, exits are
 * quicker, and nothing bounces except the map pin landing. Related changes share one clock so they
 * finish together. Every spec goes through the helpers below, so reduce motion turns it all off.
 * Stagger with delayMillis, never with delay(): the system animation scale shortens the first.
 */

/** Durations, in milliseconds. */
object MotionDuration {
    /** Colour and alpha. */
    const val Quick = 150

    /** Content swaps. */
    const val Medium = 280

    /** Sheet-sized moves. */
    const val Calm = 450

    /** The ringer conductor: SoundGlyph's fold, and everything that changes with it. */
    const val Hero = 700

    /** Fade-through: the old content leaves first, then the new one arrives (90 + 210 ms). */
    const val FadeThroughOut = 90
    const val FadeThroughIn = 210
}

object MotionEasing {
    /** Arrivals: a quick start that settles slowly. */
    val EmphasizedDecelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    /** Exits: a gentle start that leaves quickly. */
    val EmphasizedAccelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /** State changes that stay on screen. */
    val Standard: Easing = FastOutSlowInEasing
}

/** Springs, for motion that follows a finger or settles into place. */
enum class HushSpring(val dampingRatio: Float, val stiffness: Float) {
    /** Size and placement. No bounce. */
    Settle(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow),

    /** The map pin setting down: the one bounce in Hush. Use it for nothing else. */
    Land(0.65f, Spring.StiffnessMedium),

    /** Press feedback: quick and firm. No bounce. */
    Press(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium)
}

/** A tween on Hush's tempo, or an instant [snap] when motion is reduced. */
fun <T> motionTween(
    reduceMotion: Boolean,
    durationMillis: Int = MotionDuration.Medium,
    easing: Easing = MotionEasing.Standard,
    delayMillis: Int = 0
): FiniteAnimationSpec<T> = if (reduceMotion) snap() else tween(durationMillis, delayMillis, easing)

/** One of Hush's springs, or an instant [snap] when motion is reduced. */
fun <T> motionSpring(
    reduceMotion: Boolean,
    kind: HushSpring = HushSpring.Settle,
    visibilityThreshold: T? = null
): FiniteAnimationSpec<T> =
    if (reduceMotion) snap() else spring(kind.dampingRatio, kind.stiffness, visibilityThreshold)

/** [motionTween] for the current screen's reduce-motion setting. */
@Composable
@ReadOnlyComposable
fun <T> hushTween(
    durationMillis: Int = MotionDuration.Medium,
    easing: Easing = MotionEasing.Standard,
    delayMillis: Int = 0
): FiniteAnimationSpec<T> = motionTween(LocalReduceMotion.current, durationMillis, easing, delayMillis)

/** [motionSpring] for the current screen's reduce-motion setting. */
@Composable
@ReadOnlyComposable
fun <T> hushSpring(
    kind: HushSpring = HushSpring.Settle,
    visibilityThreshold: T? = null
): FiniteAnimationSpec<T> = motionSpring(LocalReduceMotion.current, kind, visibilityThreshold)

/** For AnimatedContent: the old content fades out quickly, then the new one fades in. */
@Composable
@ReadOnlyComposable
fun hushFadeThrough(): ContentTransform =
    fadeIn(hushTween(MotionDuration.FadeThroughIn, MotionEasing.EmphasizedDecelerate, MotionDuration.FadeThroughOut)) togetherWith
        fadeOut(hushTween(MotionDuration.FadeThroughOut, MotionEasing.EmphasizedAccelerate))

/**
 * This transform with its change of size on the Settle spring, so whatever sits below the content
 * glides to its new place. [clip] hides content that is larger than the size mid-change.
 */
@Composable
@ReadOnlyComposable
fun ContentTransform.settlingSize(clip: Boolean = false): ContentTransform {
    val spec = hushSpring<IntSize>(visibilityThreshold = IntSize.VisibilityThreshold)
    return ContentTransform(targetContentEnter, initialContentExit, targetContentZIndex, SizeTransform(clip) { _, _ -> spec })
}

/** For AnimatedVisibility: content unfolds into place and fades in, so nothing below it jumps. */
@Composable
@ReadOnlyComposable
fun hushExpandIn(): EnterTransition =
    fadeIn(hushTween(MotionDuration.Medium, MotionEasing.EmphasizedDecelerate)) +
        expandVertically(hushSpring(visibilityThreshold = IntSize.VisibilityThreshold))

/** The exit that pairs with [hushExpandIn]. */
@Composable
@ReadOnlyComposable
fun hushShrinkOut(): ExitTransition =
    fadeOut(hushTween(MotionDuration.Quick, MotionEasing.EmphasizedAccelerate)) +
        shrinkVertically(hushSpring(visibilityThreshold = IntSize.VisibilityThreshold))

/**
 * True when the user turned animations off (Remove animations, or animator duration scale 0).
 * Live: it follows the setting while the app is open. Infinite or ambient effects show a still frame.
 */
val LocalReduceMotion = compositionLocalOf { false }

/**
 * Motion is reduced when the animator duration scale is 0, or when animators are off for the whole
 * process (battery saver does this on some phones without touching the setting).
 */
internal fun reduceMotionFrom(animatorDurationScale: Float, animatorsEnabled: Boolean): Boolean =
    animatorDurationScale == 0f || !animatorsEnabled

internal fun readReduceMotion(context: Context): Boolean {
    val scale = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }.getOrDefault(1f)
    return reduceMotionFrom(scale, ValueAnimator.areAnimatorsEnabled())
}

/**
 * Reads reduce motion and keeps it current: a settings observer catches the setting changing while
 * the app is open, Android 13+ reports the process's animator scale directly, and returning to the
 * screen re-reads both (the process's scale can trail the setting by a moment).
 */
@Composable
internal fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state = remember(context) { mutableStateOf(readReduceMotion(context)) }
    DisposableEffect(context, lifecycle) {
        val main = Handler(Looper.getMainLooper())
        val refresh = Runnable { state.value = readReduceMotion(context) }
        val resolver = context.contentResolver
        val settingObserver = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) = refresh.run()
        }
        runCatching {
            resolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, settingObserver
            )
        }
        // Called off the main thread; the state is written on it.
        val stopScaleListener = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listenToAnimatorScale { main.post(refresh) }
        } else {
            null
        }
        val resumeObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh.run()
        }
        lifecycle.addObserver(resumeObserver)
        refresh.run() // it may have changed between the first read and registering

        onDispose {
            resolver.unregisterContentObserver(settingObserver)
            stopScaleListener?.invoke()
            lifecycle.removeObserver(resumeObserver)
            main.removeCallbacks(refresh)
        }
    }
    return state.value
}

/** Calls [onChange] whenever this process's animator duration scale changes. Returns the unregister call. */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun listenToAnimatorScale(onChange: () -> Unit): () -> Unit {
    val listener = ValueAnimator.DurationScaleChangeListener { onChange() }
    ValueAnimator.registerDurationScaleChangeListener(listener)
    return { ValueAnimator.unregisterDurationScaleChangeListener(listener) }
}
