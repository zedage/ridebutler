package io.github.zedage.ridebutler.core

import kotlin.math.abs
import kotlin.math.log2

/**
 * The slower, the nearer: at every speed the map shows the way of about the same time ahead. Half the speed is one zoom level.
 * Follows the speed without steps, but a speed that goes up and down a little does not move it back and forth.
 */
class AutoZoom {
    var zoom = NEAREST
        private set
    private var perSecond = 0.0

    /** The speed that counts. The real one pushes it ahead, and may differ by [PLAY_KMH] both ways. */
    private var kmh = SLOWEST_KMH

    /** Fits to the speed at once, before the map starts to follow. */
    fun start(speedMs: Double?) {
        kmh = speedMs?.times(3.6) ?: return
        zoom = goal(kmh)
        perSecond = 0.0
    }

    /** The speed for the next [seconds], null if it is not known: then nothing changes. True if the zoom changed. */
    fun update(speedMs: Double?, seconds: Double): Boolean {
        if (speedMs == null) {
            perSecond = 0.0
            return false
        }
        val now = speedMs * 3.6
        kmh = kmh.coerceIn(now - PLAY_KMH, now + PLAY_KMH)
        val left = goal(kmh) - zoom
        if (abs(left) < 0.002 && abs(perSecond) < 0.002) {
            perSecond = 0.0
            return false
        }
        // A spring that does not swing. Small steps, also after a missing picture.
        var rest = seconds
        while (rest > 0) {
            val step = minOf(rest, 0.05)
            perSecond += (W * W * (goal(kmh) - zoom) - 2 * W * perSecond) * step
            zoom += perSecond * step
            rest -= step
        }
        return true
    }

    companion object {
        private const val NEAREST = 18.5
        private const val SLOWEST_KMH = 30.0
        private const val FASTEST_KMH = 130.0
        private const val PLAY_KMH = 3.0

        /** After a change of the speed the zoom needs about 5 seconds. */
        private const val W = 0.7

        fun goal(kmh: Double) = NEAREST - log2(kmh.coerceIn(SLOWEST_KMH, FASTEST_KMH) / SLOWEST_KMH)
    }
}
