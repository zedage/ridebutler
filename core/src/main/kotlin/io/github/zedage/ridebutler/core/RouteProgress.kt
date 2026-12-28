package io.github.zedage.ridebutler.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max

/**
 * Follows the position along the track. The nearest point alone is not enough: on hairpins, round trips and roads ridden
 * twice it would jump. So the search first looks a little ahead of the last position, and at the whole track only if
 * nothing is there.
 */
class RouteProgress(val track: Track) {
    /** Last known position on the route. Kept while the rider is beside it. */
    var positionM = 0.0
        private set

    /** False before the first position on the route and while the rider is beside it. */
    var onRoute = false
        private set

    private var lastTimeMs = 0L
    private var started = false

    /** [bearing] in degrees if the rider moves, otherwise null. */
    fun update(lat: Double, lon: Double, timeMs: Long, bearing: Double? = null) {
        if (started) {
            val seconds = max(0L, timeMs - lastTimeMs) / 1000.0
            val near = best(lat, lon, bearing, positionM - BACK_M, positionM + AHEAD_M + seconds * MAX_SPEED_MS)
            if (near != null) return accept(near, timeMs)
        }
        val any = best(lat, lon, bearing, 0.0, track.lengthM)
        if (any != null) return accept(any, timeMs)
        onRoute = false
        // The time stays: after a detour the window has grown with the time away
    }

    /**
     * The point on the line to draw for a rider at [at]: riders keep to one side of the road and GPS is not exact. Null if the
     * rider is too far away or rides in another direction, such as after a wrong turn: that must be visible.
     */
    fun onLine(at: LatLon, bearing: Double?): LatLon? {
        if (!onRoute || bearing != null && lineAngle(bearing, track.direction(positionM)) > MAX_TURN) return null
        return track.at(positionM).takeIf { distanceM(it, at) <= MAX_DRAWN_BESIDE_M }
    }

    private fun accept(m: Double, timeMs: Long) {
        positionM = m
        onRoute = true
        started = true
        lastTimeMs = timeMs
    }

    /** Best point of the track between two route metres. Among equal ones the first wins. */
    private fun best(lat: Double, lon: Double, bearing: Double?, fromM: Double, toM: Double): Double? {
        val kx = METERS_PER_DEGREE * cos(lat * PI / 180)
        var bestCost = Double.MAX_VALUE
        var result: Double? = null
        for (i in 1 until track.points.size) {
            val m0 = track.distances[i - 1]
            val m1 = track.distances[i]
            if (m1 < fromM) continue
            if (m0 > toM) break
            val a = track.points[i - 1]
            val b = track.points[i]
            val ax = (a.lon - lon) * kx
            val ay = (a.lat - lat) * METERS_PER_DEGREE
            val dx = (b.lon - a.lon) * kx
            val dy = (b.lat - a.lat) * METERS_PER_DEGREE
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val distance = hypot(ax + t * dx, ay + t * dy)
            if (distance > MAX_BESIDE_M) continue
            val cost = distance + if (bearing != null && against(bearing, dx, dy)) WRONG_WAY_M else 0.0
            // A later point must be clearly better, so that noise does not skip a loop
            if (cost < bestCost - if (result != null && m0 - result!! > LOOP_M) CLEARLY_M else 0.0) {
                bestCost = cost
                result = m0 + t * (m1 - m0)
            }
        }
        return result
    }

    private fun against(bearing: Double, dx: Double, dy: Double): Boolean {
        val direction = Math.toDegrees(kotlin.math.atan2(dx, dy))
        return abs((bearing - direction + 540).mod(360.0) - 180) > 100
    }

    private companion object {
        const val MAX_BESIDE_M = 60.0
        const val MAX_DRAWN_BESIDE_M = 25.0
        const val MAX_TURN = 60.0
        const val BACK_M = 300.0
        const val AHEAD_M = 500.0
        const val MAX_SPEED_MS = 50.0
        const val WRONG_WAY_M = 100.0
        const val LOOP_M = 300.0
        const val CLEARLY_M = 25.0
    }
}
