package io.github.zedage.ridebutler.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmoothRideTest {
    private val straight = Net().node("a", 0, 0).node("b", 5000, 0).track("a", "b", noise = 0.0)
    private val ride = SmoothRide()

    private class Drawn(val ms: Double, val at: LatLon, val heading: Double?)

    /** 60 pictures a second up to [toMs]. Each position arrives [lateMs] after it was measured. */
    private fun draw(toMs: Long, seen: List<Sighting>, lateMs: Long = 0): List<Drawn> {
        val waiting = ArrayDeque(seen)
        val result = ArrayList<Drawn>()
        var t = seen.first().timeMs * 1.0 + lateMs
        while (t <= toMs) {
            while (waiting.isNotEmpty() && waiting.first().timeMs + lateMs <= t) ride.see(waiting.removeFirst())
            ride.moveTo(t)
            result.add(Drawn(t, ride.at!!, ride.heading))
            t += 1000 / 60.0
        }
        return result
    }

    private fun onLine(track: Track, second: Int, m: Double, speed: Double?, heading: Double? = track.direction(m)) =
        Sighting(track.at(m), heading, speed, 10_000L + second * 1000, track, m)

    private fun List<Drawn>.speeds() = zipWithNext { a, b -> distanceM(a.at, b.at) * 1000 / (b.ms - a.ms) }
    private fun Drawn.x() = distanceM(straight.at(0.0), at)

    @Test
    fun `one position a second becomes an even movement without a delay`() {
        val drawn = draw(20_000, (0..10).map { onLine(straight, it, it * 20.0, 20.0) }, lateMs = 200).filter { it.ms > 13_000 }
        drawn.speeds().forEach { assertEquals(20.0, it, 0.5) }
        for (d in drawn) if (d.ms < 20_000) assertEquals((d.ms - 10_000) * 0.02, d.x(), 1.0)
        for (d in drawn) assertEquals(90.0, d.heading!!, 0.5)
    }

    @Test
    fun `errors of GPS do not show as steps`() {
        val errors = listOf(0.0, 2.0, -1.5, 1.0, -2.0, 2.0, 0.0, -1.0, 2.0, -2.0, 1.0)
        val drawn = draw(20_000, errors.mapIndexed { i, e -> onLine(straight, i, 100 + i * 20.0 + e, 20.0) }).filter { it.ms > 12_000 }
        val speeds = drawn.speeds()
        speeds.forEach { assertEquals(20.0, it, 5.0) }
        // No picture shows a kick
        speeds.zipWithNext { a, b -> assertTrue(abs(a - b) < 0.6, "$a to $b") }
    }

    @Test
    fun `stays on the line in a hairpin and turns evenly`() {
        val half = (0..18).map { Math.toRadians(it * 10.0) }.map { Net.position(300 + 12 * Math.sin(it), 12 - 12 * Math.cos(it)) }
        val track = Track("t", listOf(Net.position(0.0, 0.0)) + half + Net.position(0.0, 24.0))
        val drawn = draw(45_000, (0..35).map { onLine(track, it, 100 + it * 8.0, 8.0) })
        val lats = IntArray(track.points.size) { Math.round(track.points[it].lat * E7).toInt() }
        val lons = IntArray(track.points.size) { Math.round(track.points[it].lon * E7).toInt() }
        for (d in drawn) assertTrue(project(d.at.lat, d.at.lon, lats, lons, 0, lats.size).distanceM < 0.3)
        drawn.zipWithNext { a, b -> assertTrue(abs((b.heading!! - a.heading!! + 540).mod(360.0) - 180) < 2.0) }
        assertEquals(270.0, drawn.last().heading!!, 1.0)
    }

    @Test
    fun `braking never moves the arrow back`() {
        val speeds = listOf(20.0, 20.0, 20.0, 14.0, 8.0, 2.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        var m = 0.0
        val seen = speeds.mapIndexed { i, v -> onLine(straight, i, m, v).also { _ -> m += (v + speeds.getOrElse(i + 1) { 0.0 }) / 2 } }
        val drawn = draw(20_000, seen)
        drawn.zipWithNext { a, b -> assertTrue(b.x() >= a.x() - 0.001) }
        assertEquals(m, drawn.last().x(), 8.0)
        assertFalse(ride.moveTo(20_050.0), "nothing to draw while standing")
    }

    @Test
    fun `starting again after a stop has no jump`() {
        repeat(5) { ride.see(onLine(straight, it, 100.0, 0.0)); ride.moveTo(10_000.0 + it * 1000) }
        assertFalse(ride.moveTo(14_016.0))
        ride.see(onLine(straight, 5, 103.0, 4.0))
        ride.moveTo(15_000.0)
        assertEquals(100.0, distanceM(straight.at(0.0), ride.at!!), 0.1)
    }

    @Test
    fun `noise while standing moves and turns nothing`() {
        val seen = (0..10).map { Sighting(Net.position(if (it % 2 == 0) 0.0 else 3.0, it % 3.0), 45.0, 0.2, 10_000L + it * 1000) }
        val drawn = draw(20_000, seen)
        assertTrue(drawn.all { distanceM(it.at, drawn.first().at) < 0.01 && it.heading == 45.0 })
    }

    @Test
    fun `without a new position it stops after some time`() {
        val drawn = draw(25_000, (0..5).map { onLine(straight, it, it * 20.0, 20.0) })
        assertEquals(130.0, drawn.last().x(), 6.0)
        assertTrue(drawn.speeds().last() < 0.01)
    }

    @Test
    fun `goes on longer in a tunnel, but not beyond its end`() {
        val seen = (0..5).map { Sighting(straight.at(it * 20.0), 90.0, 20.0, 10_000L + it * 1000, straight, it * 20.0, 4_000, 150.0) }
        val drawn = draw(25_000, seen)
        assertEquals(20.0, drawn.filter { it.ms in 16_300.0..16_900.0 }.speeds().average(), 1.0)
        assertTrue(drawn.all { it.x() < 156 })
    }

    @Test
    fun `beside a line it follows a curve`() {
        // A circle with a radius of 60 m at 12 m/s
        fun at(s: Double) = Math.toRadians(s * 11.459).let { Net.position(60 * Math.sin(it), 60 - 60 * Math.cos(it)) }
        val seen = (0..20).map { Sighting(at(it.toDouble()), (90 - it * 11.459).mod(360.0), 12.0, 10_000L + it * 1000) }
        val drawn = draw(30_000, seen, lateMs = 200).filter { it.ms > 13_000 }
        for (d in drawn) assertTrue(distanceM(d.at, at((d.ms - 10_000) / 1000.0)) < 2.5)
        val turns = drawn.zipWithNext { a, b -> ((b.heading!! - a.heading!! + 540).mod(360.0) - 180) * 1000 / (b.ms - a.ms) }
        turns.forEach { assertEquals(-11.459, it, 2.5) }
    }

    @Test
    fun `leaving the line and coming back has no jump`() {
        val seen = (0..12).map { i ->
            if (i in 4..8) Sighting(Net.position(i * 15.0, 20.0), 90.0, 15.0, 10_000L + i * 1000) else onLine(straight, i, i * 15.0, 15.0)
        }
        draw(22_000, seen).zipWithNext { a, b -> assertTrue(distanceM(a.at, b.at) < 1.2) }
    }

    @Test
    fun `against the line it goes backwards on it`() {
        val drawn = draw(18_000, (0..8).map { onLine(straight, it, 1000 - it * 15.0, 15.0, 270.0) }).filter { it.ms > 13_000 }
        drawn.zipWithNext { a, b -> assertTrue(b.x() < a.x()) }
        assertEquals(270.0, drawn.last().heading!!, 0.5)
    }

    @Test
    fun `a far position is shown at once, and so is one after a pause`() {
        ride.see(onLine(straight, 0, 0.0, 20.0))
        ride.moveTo(10_000.0)
        ride.see(onLine(straight, 1, 900.0, 20.0))
        ride.moveTo(11_000.0)
        assertEquals(900.0, distanceM(straight.at(0.0), ride.at!!), 25.0)
        ride.see(onLine(straight, 60, 980.0, 0.0))
        ride.moveTo(70_000.0)
        assertEquals(980.0, distanceM(straight.at(0.0), ride.at!!), 0.1)
    }

    @Test
    fun `positions at uneven times and without a speed`() {
        val times = listOf(0, 900, 2100, 3000, 4300, 5000, 6100, 7000, 8000)
        val seen = times.map { Sighting(straight.at(it * 0.02), 90.0, null, 10_000L + it, straight, it * 0.02) }
        val drawn = draw(18_000, seen).filter { it.ms > 14_500 }
        drawn.speeds().forEach { assertEquals(20.0, it, 1.5) }
    }
}
