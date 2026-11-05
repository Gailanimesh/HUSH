package com.silentzone.places

import com.silentzone.ui.dashboard.NearbyScan
import com.silentzone.ui.dashboard.ScanState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class NearbyScanTest {
    private val fresh = "fresh"
    private val cached = "cached"

    @Test
    fun scanStartsWithZeroProgress() {
        assertEquals(ScanState.Partial(0, 4), NearbyScan.startState(4))
    }

    @Test
    fun usableFreshFixWins() {
        val picked = NearbyScan.choose(
            NearbyScan.Candidate(fresh, 20f, 1_000L),
            NearbyScan.Candidate(cached, 10f, 5_000L)
        )
        assertSame(fresh, picked)
    }

    @Test
    fun cachedFixIsUsedWhenFreshFixIsTooInaccurate() {
        val picked = NearbyScan.choose(
            NearbyScan.Candidate(fresh, 900f, 1_000L),
            NearbyScan.Candidate(cached, 80f, 60_000L)
        )
        assertSame(cached, picked)
    }

    @Test
    fun cachedFixIsUsedWhenFreshFixHasNoAccuracy() {
        val picked = NearbyScan.choose(
            NearbyScan.Candidate(fresh, null, 1_000L),
            NearbyScan.Candidate(cached, 80f, 60_000L)
        )
        assertSame(cached, picked)
    }

    @Test
    fun cachedFixIsUsedWhenThereIsNoFreshFix() {
        assertSame(cached, NearbyScan.choose(null, NearbyScan.Candidate(cached, 80f, 60_000L)))
    }

    @Test
    fun noUsableFixGivesNull() {
        assertNull(
            NearbyScan.choose(
                NearbyScan.Candidate(fresh, 900f, 1_000L),
                NearbyScan.Candidate(cached, 80f, 400_000L)
            )
        )
        assertNull(NearbyScan.choose<String>(null, null))
    }
}
