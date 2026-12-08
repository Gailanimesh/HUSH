package com.silentzone.ui.map

import com.silentzone.ui.theme.MotionDuration
import org.maplibre.android.camera.CameraUpdate
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.TransitionOptions

/*
 * MapLibre animates natively and never reads Android's animator scale, so reduce motion has to be
 * applied here: camera changes jump (moveCamera) and paint transitions take no time.
 */

/** A short, eased camera move (fits, nearby places), or a jump under reduce motion. */
internal fun MapLibreMap.easeCameraOrJump(
    update: CameraUpdate,
    reduceMotion: Boolean,
    durationMs: Int = MotionDuration.Calm
) {
    if (reduceMotion) moveCamera(update) else easeCamera(update, durationMs)
}

/** A long flight (a place far away), or a jump under reduce motion. */
internal fun MapLibreMap.flyCameraOrJump(update: CameraUpdate, reduceMotion: Boolean, durationMs: Int) {
    if (reduceMotion) moveCamera(update) else animateCamera(update, durationMs)
}

/**
 * Paint transitions for the whole style (the radius ring fading in, label placement fades), off
 * under reduce motion. Set again after every style load: a new style starts from MapLibre's default.
 */
internal fun Style.applyMotionTransitions(reduceMotion: Boolean, durationMs: Int = MotionDuration.Medium) {
    transition = motionTransition(reduceMotion, durationMs)
}

internal fun motionTransition(reduceMotion: Boolean, durationMs: Int): TransitionOptions =
    if (reduceMotion) TransitionOptions(0, 0, false) else TransitionOptions(durationMs.toLong(), 0, true)
