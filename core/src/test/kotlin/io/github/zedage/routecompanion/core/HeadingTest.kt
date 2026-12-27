package io.github.zedage.routecompanion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HeadingTest {
    private val heading = Heading()

    /** [east] and [north] in metres from a point in the Alps. */
    private fun at(east: Double, north: Double, speed: Double? = null, bearing: Double? = null, exact: Double? = null, accuracy: Double = 4.0) =
        heading.update(LatLon(46.5 + north / 111_195, 10.0 + east / (111_195 * 0.68835)), accuracy, speed, bearing, exact)

    @Test
    fun `walking turns at once if the bearing is exact`() {
        at(0.0, 0.0, speed = 1.3, bearing = 90.0, exact = 15.0)
        assertEquals(90.0, heading.degrees)
    }

    @Test
    fun `walking with a vague bearing turns after some metres`() {
        for (m in 0..8) at(m.toDouble(), 0.0, speed = 1.3, bearing = 200.0, exact = 30.0)
        assertNull(heading.degrees)
        for (m in 9..12) at(m.toDouble(), 0.0, speed = 1.3, bearing = 200.0, exact = 80.0)
        assertEquals(90.0, heading.degrees!!, 1.0)
    }

    @Test
    fun `riding uses the bearing even without its accuracy`() {
        at(0.0, 0.0, speed = 10.0, bearing = 270.0)
        assertEquals(270.0, heading.degrees)
    }

    @Test
    fun `standing keeps the direction`() {
        at(0.0, 0.0, speed = 10.0, bearing = 270.0, exact = 3.0)
        at(9.0, 12.0, speed = 0.1, bearing = 33.0, exact = 10.0)
        at(-14.0, 6.0, speed = 0.0)
        assertEquals(270.0, heading.degrees)
    }

    @Test
    fun `phone without speed and bearing`() {
        at(0.0, 0.0)
        at(0.0, -25.0)
        assertNull(heading.degrees)
        at(0.0, -35.0)
        assertEquals(180.0, heading.degrees!!, 1.0)
    }

    @Test
    fun `bad reception does not turn the map`() {
        at(0.0, 0.0, speed = 1.3, accuracy = 25.0)
        at(40.0, 0.0, speed = 1.3, accuracy = 25.0)
        assertNull(heading.degrees)
    }
}
