package io.github.zedage.ridebutler.core

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutoZoomTest {
    private val auto = AutoZoom()

    /** The zoom for every picture. No picture may differ visibly from the one before, and no change may start or end with a kick. */
    private fun ride(vararg kmh: Double, seconds: Int = 1): List<Double> {
        val result = ArrayList<Double>()
        for (v in kmh) repeat(seconds * 60) {
            auto.update(v / 3.6, 1 / 60.0)
            result.add(auto.zoom)
        }
        val steps = result.zipWithNext { a, b -> b - a }
        assertTrue(steps.all { abs(it) < 0.012 }, "too fast")
        assertTrue(steps.zipWithNext { a, b -> abs(b - a) }.all { it < 0.0004 }, "a kick")
        return result
    }

    @Test
    fun `half the speed is one level nearer`() {
        for ((kmh, zoom) in listOf(0.0 to 18.5, 30.0 to 18.5, 60.0 to 17.5, 120.0 to 16.5, 130.0 to 16.385, 200.0 to 16.385)) {
            assertEquals(zoom, AutoZoom.goal(kmh), 0.001)
        }
    }

    @Test
    fun `follows the speed within some seconds and does not swing`() {
        auto.start(60 / 3.6)
        val zooms = ride(100.0, seconds = 12)
        assertEquals(AutoZoom.goal(97.0), zooms.last(), 0.01)
        zooms.zipWithNext { a, b -> assertTrue(b <= a + 1e-9) }
    }

    @Test
    fun `from 79 to 85 and back changes almost nothing`() {
        auto.start(79 / 3.6)
        repeat(4) {
            val zooms = ride(79.0, 81.0, 83.0, 85.0, 85.0, 83.0, 81.0, 79.0)
            assertTrue(zooms.max() - zooms.min() < 0.06, "${zooms.max() - zooms.min()}")
            // Never back and forth
            zooms.zipWithNext { a, b -> assertTrue(b <= a + 1e-9) }
        }
    }

    @Test
    fun `hard braking and stop and go stay calm`() {
        auto.start(120 / 3.6)
        ride(120.0, 95.0, 70.0, 45.0, 20.0, 0.0, 0.0, 0.0)
        val zooms = ride(0.0, 15.0, 28.0, 12.0, 0.0, 0.0, 20.0, 30.0, 10.0, 0.0, seconds = 2)
        assertEquals(18.5, zooms.last(), 0.05)
        assertTrue(zooms.takeLast(600).let { it.max() - it.min() } < 0.05)
    }

    @Test
    fun `stays without a speed`() {
        auto.start(50 / 3.6)
        val before = auto.zoom
        assertFalse(auto.update(null, 10.0))
        assertEquals(before, auto.zoom)
    }
}
