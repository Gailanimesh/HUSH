package com.silentzone.places

import com.silentzone.data.places.GeoPoint
import com.silentzone.ui.map.LiftAction
import com.silentzone.ui.map.capZoomTarget
import com.silentzone.ui.map.liftAction
import com.silentzone.ui.map.radiusBounds
import com.silentzone.ui.map.restoreZoomTarget
import com.silentzone.ui.map.shouldApplyZoom
import com.silentzone.ui.map.shouldMoveCamera
import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapCameraSyncTest {
    @Test
    fun cameraFedBackFromIdleDoesNotMove() {
        assertFalse(shouldMoveCamera(12.97, 77.59, GeoPoint(12.97, 77.59)))
    }

    @Test
    fun externalCameraChangeMovesPosition() {
        assertTrue(shouldMoveCamera(12.97, 77.59, GeoPoint(13.0, 77.6)))
    }

    @Test
    fun userZoomIsKeptWhenOnlyCameraChanges() {
        // Camera effect never consults the zoom param; zoom effect is keyed on zoom alone.
        assertFalse(shouldApplyZoom(currentZoom = 15.0, zoomParam = 15.0))
    }

    @Test
    fun changedZoomParamIsApplied() {
        assertTrue(shouldApplyZoom(currentZoom = 17.0, zoomParam = 15.0))
    }

    @Test
    fun fitBoundsAreTheRadiusCircleBox() {
        val center = GeoPoint(12.97, 77.59)
        val b = radiusBounds(center, 1000f)
        val metersPerDegreeLon = 111_320.0 * cos(Math.toRadians(center.latitude))
        assertEquals(1000.0, (b.north - center.latitude) * 111_320.0, 0.5)
        assertEquals(1000.0, (center.latitude - b.south) * 111_320.0, 0.5)
        assertEquals(1000.0, (b.east - center.longitude) * metersPerDegreeLon, 0.5)
        assertEquals(1000.0, (center.longitude - b.west) * metersPerDegreeLon, 0.5)
    }

    @Test
    fun capPullsHigherZoomDownToTheCap() {
        assertEquals(14.0, capZoomTarget(currentZoom = 16.5, maxZoom = 14.0)!!, 0.0)
    }

    @Test
    fun capLeavesLowerZoomAlone() {
        assertNull(capZoomTarget(currentZoom = 12.0, maxZoom = 14.0))
        assertNull(capZoomTarget(currentZoom = 14.0, maxZoom = 14.0))
    }

    @Test
    fun liftingCapRestoresPreviousZoomWhenStillCapped() {
        assertEquals(16.5, restoreZoomTarget(currentZoom = 14.0, cappedZoom = 14.0, previousZoom = 16.5)!!, 0.0)
        assertEquals(16.5, restoreZoomTarget(currentZoom = 14.005, cappedZoom = 14.0, previousZoom = 16.5)!!, 0.0)
    }

    @Test
    fun liftingCapDoesNothingIfUserZoomedSince() {
        assertNull(restoreZoomTarget(currentZoom = 13.0, cappedZoom = 14.0, previousZoom = 16.5))
    }

    @Test
    fun liftingCapDoesNothingWhenNothingWasPulledDown() {
        assertNull(restoreZoomTarget(currentZoom = 14.0, cappedZoom = 14.0, previousZoom = null))
    }

    @Test
    fun liftAfterFitWhileCappedRefitsInsteadOfRestoring() {
        assertEquals(
            LiftAction.Refit,
            liftAction(currentZoom = 14.0, cappedAt = 14.0, pulledFrom = 16.5, refitPending = true, zoomPending = null)
        )
    }

    @Test
    fun liftAfterZoomParamChangeWhileCappedAppliesNewZoom() {
        assertEquals(
            LiftAction.ApplyZoom(16.0),
            liftAction(currentZoom = 14.0, cappedAt = 14.0, pulledFrom = 17.0, refitPending = false, zoomPending = 16.0)
        )
        // A zoom request at or under the cap was never stopped short.
        assertEquals(
            LiftAction.None,
            liftAction(currentZoom = 14.0, cappedAt = 14.0, pulledFrom = null, refitPending = false, zoomPending = 12.0)
        )
    }

    @Test
    fun liftWithNothingPendingRestoresPulledFrom() {
        assertEquals(
            LiftAction.Restore(16.5),
            liftAction(currentZoom = 14.0, cappedAt = 14.0, pulledFrom = 16.5, refitPending = false, zoomPending = null)
        )
        assertEquals(
            LiftAction.None,
            liftAction(currentZoom = 14.0, cappedAt = 14.0, pulledFrom = null, refitPending = false, zoomPending = null)
        )
    }

    @Test
    fun liftAfterUserZoomedDoesNothing() {
        assertEquals(
            LiftAction.None,
            liftAction(currentZoom = 12.0, cappedAt = 14.0, pulledFrom = 16.5, refitPending = false, zoomPending = null)
        )
        assertEquals(
            LiftAction.None,
            liftAction(currentZoom = 12.0, cappedAt = 14.0, pulledFrom = null, refitPending = true, zoomPending = null)
        )
        assertEquals(
            LiftAction.None,
            liftAction(currentZoom = 12.0, cappedAt = 14.0, pulledFrom = null, refitPending = false, zoomPending = 16.0)
        )
    }
}
