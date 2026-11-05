package com.silentzone.ui.dashboard

import com.silentzone.location.ProximityPolicy

/** The pure parts of starting a Nearby scan, kept apart from the ViewModel so they can be tested. */
object NearbyScan {
    /** A location together with the accuracy and age that [ProximityPolicy.usableForNearby] judges. */
    class Candidate<T>(val fix: T, val accuracyMeters: Float?, val ageMillis: Long)

    /** Shown the moment a scan starts, so the progress line is visible before the first category returns. */
    fun startState(total: Int): ScanState = ScanState.Partial(0, total)

    /** The first candidate that passes the Nearby rule: fresh first, then cached. Null when neither does. */
    fun <T> choose(fresh: Candidate<T>?, cached: Candidate<T>?): T? =
        listOfNotNull(fresh, cached)
            .firstOrNull { ProximityPolicy.usableForNearby(it.accuracyMeters, it.ageMillis) }
            ?.fix
}
