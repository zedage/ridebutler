package io.github.zedage.ridebutler.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A position as the app knows it, about once a second. [line] and [lineM] if the rider is on a line. The arrow goes on from here
 * for [goOnMs], but not further than [endM] of the line.
 */
class Sighting(
    val at: LatLon, val heading: Double?, val speedMs: Double?, val timeMs: Long,
    val line: Track? = null, val lineM: Double = 0.0, val goOnMs: Long = GO_ON_MS, val endM: Double = Double.MAX_VALUE,
) {
    companion object {
        const val GO_ON_MS = 1_500L
    }
}

/**
 * Turns one position a second into a smooth movement, for every picture of the map. Between two positions the arrow goes on at the
 * measured speed, along the line or in the direction of travel. The error to the next position fades away. Only for drawing:
 * no distance may use it.
 */
class SmoothRide {
    var at: LatLon? = null
        private set

    /** 0 is north, 90 is east. Null until known. */
    var heading: Double? = null
        private set

    private var seen: Sighting? = null
    private var speed = 0.0

    /** Degrees per second, beside a line. */
    private var turn = 0.0
    private var turnSpeed = 0.0

    // On a line: metre and speed along it, and what is left of the way to it. Beside a line: speed to the east and north.
    private var line: Track? = null
    private var m = 0.0
    private var v = 0.0
    private var besideX = 0.0
    private var besideY = 0.0
    private var vx = 0.0
    private var vy = 0.0
    private var lastMs = 0.0
    private var wasStill = false

    fun see(new: Sighting) {
        val last = seen
        val seconds = if (last == null) 0.0 else (new.timeMs - last.timeMs) / 1000.0
        speed = (new.speedMs ?: if (last != null && seconds > 0.2) distanceM(last.at, new.at) / seconds else 0.0).coerceIn(0.0, MAX_SPEED_MS)
        turn = if (last?.heading != null && new.heading != null && seconds in 0.2..2.5 && speed > SLOW_MS) {
            (angle(last.heading, new.heading) / seconds).coerceIn(-MAX_TURN, MAX_TURN)
        } else {
            0.0
        }
        seen = new
        val from = at
        if (from == null || distanceM(from, new.at) > JUMP_M) return jump(new)
        if (heading == null) heading = new.heading
        if (new.line !== line || new.line != null && abs(new.lineM - m) > JUMP_M) change(from, new)
    }

    /** The app was not visible, or the map starts anew: continues at the next position without a movement to it. */
    fun reset() {
        at = null
        heading = null
        seen = null
    }

    private fun jump(to: Sighting) {
        at = to.at
        heading = to.heading
        line = to.line
        m = to.lineM
        val moving = if (speed < STANDING_MS) 0.0 else speed
        v = moving * way(to)
        besideX = 0.0
        besideY = 0.0
        val h = (to.heading ?: 0.0) * PI / 180
        vx = moving * sin(h)
        vy = moving * cos(h)
        turnSpeed = 0.0
        lastMs = 0.0
    }

    /** To a line, away from it or to another one, without a jump on the map. */
    private fun change(from: LatLon, to: Sighting) {
        val old = line
        if (old != null) {
            val h = old.direction(m) * PI / 180
            vx = v * sin(h)
            vy = v * cos(h)
        }
        line = to.line
        val new = to.line ?: return
        val h = new.direction(to.lineM) * PI / 180
        val (x, y) = metres(new.at(to.lineM), from)
        m = (to.lineM + x * sin(h) + y * cos(h)).coerceIn(0.0, new.lengthM)
        v = vx * sin(h) + vy * cos(h)
        metres(new.at(m), from).let { besideX = it.first; besideY = it.second }
    }

    /** 1 along the line, -1 against it. */
    private fun way(s: Sighting): Int {
        val track = s.line ?: return 1
        return if (s.heading != null && abs(angle(track.direction(s.lineM), s.heading)) > 90) -1 else 1
    }

    /** Moves on to a time. False if nothing on the map changes until the next position. */
    fun moveTo(nowMs: Double): Boolean {
        val s = seen ?: return false
        val isNew = lastMs == 0.0
        var ms = if (isNew) 0.0 else (nowMs - lastMs).coerceAtLeast(0.0)
        lastMs = nowMs
        if (ms > PAUSE_MS) {
            ms = 0.0
            if (distanceM(at!!, s.at) > 2 * NOISE_M) {
                jump(s)
                lastMs = nowMs
                return true
            }
        }
        val oldAt = at!!
        val oldHeading = heading
        // Nobody asked for pictures while standing: the first one after it must not make up for the time
        if (wasStill) ms = minOf(ms, STEP_MS)
        // Small steps, so that a missing picture does not change the movement
        while (ms > 0) {
            val step = minOf(ms, STEP_MS)
            step(s, nowMs - ms + step, step / 1000)
            ms -= step
        }
        val isStill = distanceM(oldAt, at!!) < 0.002 && oldHeading == heading && nowMs - s.timeMs > 0 && speed < STANDING_MS
        wasStill = !isNew && isStill
        return !wasStill
    }

    private fun step(s: Sighting, nowMs: Double, dt: Double) {
        val age = (nowMs - s.timeMs).coerceIn(0.0, s.goOnMs.toDouble()) / 1000
        val isOn = nowMs - s.timeMs < s.goOnMs
        val track = line
        val aim: Double?
        if (track != null) {
            val way = way(s)
            val end = minOf(s.endM, track.lengthM)
            val goal = if (way > 0) minOf(s.lineM + speed * age, maxOf(end, s.lineM)) else maxOf(s.lineM - speed * age, 0.0)
            val goalSpeed = if (isOn && goal > 0 && goal < end) speed else 0.0
            v = way * eased(way * v, goalSpeed, way * (goal - m), dt)
            m = (m + v * dt).coerceIn(0.0, track.lengthM)
            val fade = exp(-dt / BESIDE_S)
            besideX *= fade
            besideY *= fade
            at = moved(track.at(m), besideX, besideY)
            // The chord turns evenly, also where the line has corners
            val span = (abs(v) * 0.5).coerceIn(5.0, 20.0)
            val a = track.at(m - span)
            val b = track.at(m + span)
            aim = if (speed < STANDING_MS || distanceM(a, b) < 1) null else bearing(a, b) + if (way > 0) 0.0 else 180.0
            turnTo(aim, 0.0, dt)
        } else {
            val towards = s.heading ?: heading
            val h = (towards ?: 0.0) + turn * age / 2
            val far = if (towards == null) 0.0 else speed * age
            val (x, y) = metres(at!!, moved(s.at, far * sin(h * PI / 180), far * cos(h * PI / 180)))
            // Along the direction of travel and across it: only the first must not go back
            val now = ((towards ?: 0.0) + turn * age) * PI / 180
            val ahead = eased(vx * sin(now) + vy * cos(now), if (isOn && towards != null) speed else 0.0, x * sin(now) + y * cos(now), dt)
            var across = vx * cos(now) - vy * sin(now)
            val left = x * cos(now) - y * sin(now)
            across = if (isStanding(hypot(x, y))) across * exp(-dt / STOP_S) else across + (W * W * left - 2 * W * across) * dt
            vx = ahead * sin(now) + across * cos(now)
            vy = ahead * cos(now) - across * sin(now)
            at = moved(at!!, vx * dt, vy * dt)
            turnTo(s.heading?.let { it + turn * age }, if (isOn) turn else 0.0, dt)
        }
    }

    private fun isStanding(errorM: Double) = speed < STANDING_MS && errorM < NOISE_M

    /** New speed towards a goal that is [left] metres ahead and moves with [goal] m/s. A spring that does not swing. */
    private fun eased(now: Double, goal: Double, left: Double, dt: Double): Double {
        if (isStanding(abs(left))) return now * exp(-dt / STOP_S)
        val new = now + (W * W * left + 2 * W * (goal - now)) * dt
        return if (left > -BACK_M) maxOf(new, 0.0) else new
    }

    private fun turnTo(aim: Double?, goal: Double, dt: Double) {
        val from = heading
        if (aim == null || from == null) {
            turnSpeed = 0.0
            return
        }
        val left = angle(from, aim)
        if (abs(left) < 0.05 && abs(turnSpeed) < 0.1 && goal == 0.0) {
            turnSpeed = 0.0
            return
        }
        turnSpeed += (W_TURN * W_TURN * left + 2 * W_TURN * (goal - turnSpeed)) * dt
        heading = (from + turnSpeed * dt).mod(360.0)
    }

    /** From [a] to [b], -180 to 180. */
    private fun angle(a: Double, b: Double) = (b - a + 540).mod(360.0) - 180

    private fun metres(a: LatLon, b: LatLon) =
        (b.lon - a.lon) * METERS_PER_DEGREE * cos(a.lat * PI / 180) to (b.lat - a.lat) * METERS_PER_DEGREE

    private fun moved(a: LatLon, x: Double, y: Double) =
        LatLon(a.lat + y / METERS_PER_DEGREE, a.lon + x / (METERS_PER_DEGREE * cos(a.lat * PI / 180)))

    private companion object {
        const val JUMP_M = 100.0
        const val PAUSE_MS = 1_500.0
        const val STEP_MS = 20.0
        const val MAX_SPEED_MS = 70.0
        const val STANDING_MS = 1.0
        const val SLOW_MS = 3.0
        const val MAX_TURN = 45.0

        /** GPS moves about so much while standing. */
        const val NOISE_M = 5.0

        /** Braking may leave the arrow so far ahead: it waits instead of going back. */
        const val BACK_M = 15.0
        const val STOP_S = 0.3
        const val BESIDE_S = 0.5

        // How fast errors fade: slowly enough that a new position is not seen
        const val W = 1.8
        const val W_TURN = 5.0
    }
}
