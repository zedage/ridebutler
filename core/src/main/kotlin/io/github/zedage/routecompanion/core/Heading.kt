package io.github.zedage.routecompanion.core

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max

/** Direction of travel for turning the map, also at walking pace. Stays while standing, so that the map does not turn at a red light. */
class Heading {
    /** 0 is north, 90 is east. Null until known. */
    var degrees: Double? = null
        private set
    private var from: LatLon? = null

    /** The last four as reported by GPS, null if the phone does not know them. */
    fun update(at: LatLon, accuracyM: Double, speedMs: Double?, bearing: Double?, bearingAccuracy: Double?) {
        val last = from
        // Some devices report 30 without knowing it
        val isExact = bearingAccuracy != null && bearingAccuracy < 30
        if (bearing != null && speedMs != null && (speedMs > 2 || speedMs > 0.7 && isExact)) {
            degrees = bearing
        } else if (last != null) {
            // Without a usable bearing: the way since the last point, long enough not to be only noise
            val enough = if (speedMs != null && speedMs > 0.7) 10.0 else 30.0
            if (distanceM(last, at) <= max(enough, 2 * accuracyM)) return
            degrees = (atan2((at.lon - last.lon) * cos(at.lat * PI / 180), at.lat - last.lat) * 180 / PI + 360) % 360
        }
        from = at
    }
}
