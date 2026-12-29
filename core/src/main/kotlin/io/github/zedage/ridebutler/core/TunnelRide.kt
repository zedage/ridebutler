package io.github.zedage.ridebutler.core

/** Route metre and speed in a tunnel. The speed is 0 at its end. */
class Guess(val routeM: Double, val speedMs: Double)

/**
 * Guesses the position in a tunnel, where GPS is missing: on along the line at the last speed, at most to the end of the
 * tunnel. Only for drawing. Distances to places must not use it: in a traffic jam they would be too short.
 */
class TunnelRide {
    private var line: Track? = null
    private var lastM = 0.0
    private var lastMs = 0L
    private val speeds = ArrayDeque<Double>()

    /** The rider was measured at [routeM] of [on]. */
    fun measured(on: Track, routeM: Double, speedMs: Double?, timeMs: Long) {
        if (line !== on) {
            reset()
            line = on
        } else if (timeMs <= lastMs) {
            return
        }
        val speed = speedMs ?: if (speeds.isEmpty() && lastMs == 0L) null else ((routeM - lastM) * 1000 / (timeMs - lastMs)).coerceIn(0.0, MAX_SPEED_MS)
        if (speed != null) speeds.addLast(speed)
        if (speeds.size > SPEEDS) speeds.removeFirst()
        lastM = routeM
        lastMs = timeMs
    }

    /** The rider is on no line, or the app was not visible. */
    fun reset() {
        line = null
        lastMs = 0
        speeds.clear()
    }

    /** Position now, null if GPS is there, no tunnel is near or the rider was standing. */
    fun guess(on: Track, tunnels: List<Tunnel>, nowMs: Long): Guess? {
        if (nowMs - lastMs < MISSING_MS) return null
        val (tunnel, speed) = entered(on, tunnels) ?: return null
        val m = lastM + speed * (nowMs - lastMs) / 1000
        return if (m < tunnel.toM) Guess(m, speed) else Guess(tunnel.toM, 0.0)
    }

    /** The tunnel that may take GPS away soon, null if there is none. */
    fun near(on: Track, tunnels: List<Tunnel>): Tunnel? = entered(on, tunnels)?.first

    /**
     * Such a vague position does not count in a tunnel. But some time after the end it does: in a narrow valley it may not get
     * better, and the distances must go on.
     */
    fun isTooVague(on: Track, tunnels: List<Tunnel>, accuracyM: Double, nowMs: Long): Boolean {
        if (accuracyM <= VAGUE_M) return false
        val (tunnel, speed) = entered(on, tunnels) ?: return false
        return nowMs - lastMs < (tunnel.toM - lastM) / speed * 1000 + PATIENCE_MS
    }

    /** The tunnel at the last measured position or just after it, with the speed. */
    private fun entered(on: Track, tunnels: List<Tunnel>): Pair<Tunnel, Double>? {
        if (line !== on || speeds.isEmpty()) return null
        val speed = speeds.average()
        if (speed < STANDING_MS || speeds.last() < STANDING_MS) return null
        val tunnel = tunnels.find { it.toM > lastM } ?: return null
        return (tunnel to speed).takeIf { tunnel.fromM <= lastM + NEAR_M + speed * NEAR_S }
    }

    private companion object {
        const val MISSING_MS = 2_500L
        const val SPEEDS = 5
        const val STANDING_MS = 1.5
        const val MAX_SPEED_MS = 50.0
        const val VAGUE_M = 50.0
        const val PATIENCE_MS = 30_000.0

        // GPS can end somewhat before the tunnel
        const val NEAR_M = 50.0
        const val NEAR_S = 3
    }
}
