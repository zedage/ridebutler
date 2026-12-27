package io.github.zedage.routecompanion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RouteProgressTest {
    private fun RouteProgress.at(x: Double, y: Double, seconds: Int, bearing: Double? = null) {
        val p = Net.position(x, y)
        update(p.lat, p.lon, seconds * 1000L, bearing)
    }

    private val net = Net().node("a", 0, 0).node("b", 5000, 0).node("c", 5000, 40).node("d", 0, 40)

    @Test
    fun `follows the route and keeps the position beside it`() {
        val p = RouteProgress(net.track("a", "b", noise = 0.0))
        assertFalse(p.onRoute)
        p.at(1000.0, 10.0, 0)
        assertTrue(p.onRoute)
        assertEquals(1000.0, p.positionM, 5.0)
        p.at(1500.0, 800.0, 60)
        assertFalse(p.onRoute)
        assertEquals(1000.0, p.positionM, 5.0)
        p.at(4000.0, 0.0, 400)
        assertTrue(p.onRoute)
        assertEquals(4000.0, p.positionM, 5.0)
    }

    @Test
    fun `does not jump to the other leg of a hairpin`() {
        // Both legs are 40 m apart, and the position is noisy towards the other one
        val p = RouteProgress(net.track("a", "b", "c", "d", noise = 0.0))
        for (s in 0..150) p.at(s * 20.0, 25.0, s)
        assertEquals(3000.0, p.positionM, 5.0)
    }

    @Test
    fun `out and back on the same road counts on`() {
        val p = RouteProgress(net.track("a", "b", "a", noise = 0.0))
        for (s in 0..250) p.at(s * 20.0, 0.0, s, 90.0)
        for (s in 1..100) p.at(5000 - s * 20.0, 0.0, 250 + s, 270.0)
        assertEquals(7000.0, p.positionM, 30.0)
    }

    @Test
    fun `direction decides where a road ridden twice is joined`() {
        val p = RouteProgress(net.track("a", "b", "a", noise = 0.0))
        p.at(2000.0, 0.0, 0, 270.0)
        assertEquals(8000.0, p.positionM, 5.0)
    }

    @Test
    fun `start of a round trip is not taken for its end`() {
        val round = Net().node("a", 0, 0).node("b", 5000, 0).node("c", 5000, 5000).track("a", "b", "c", "a", noise = 0.0)
        val p = RouteProgress(round)
        p.at(5.0, 5.0, 0)
        assertTrue(p.positionM < 50)
    }
}
