package io.github.zedage.ridebutler.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetourSearchTest {
    private fun assertNear(expected: Double, actual: Double, tolerance: Double = 60.0) =
        assertTrue(actual in expected - tolerance..expected + tolerance, "expected about $expected but was $actual")

    private fun List<ReachablePlace>.exit(from: Double = 0.0, corridor: Double = 20_000.0) = single().nextExit(from, corridor)

    @Test
    fun `place on the route has no detour`() {
        val net = Net().node("a", 0, 0).node("b", 5000, 0).road("a", "b")
        val exit = assertNotNull(net.search(net.track("a", "b"), net.fuel("f", 3000, 15)).exit())
        assertNear(3000.0, exit.routeM)
        assertNear(15.0, exit.detourM, 5.0)
    }

    @Test
    fun `detour follows the road and not the air line`() {
        // The place is 1 km away across a river, the bridge is 4 km further on
        val net = Net().node("a", 0, 0).node("bridge", 6000, 0).node("b", 9000, 0)
            .node("north", 6000, 1000).node("village", 2000, 1000)
            .road("a", "bridge", "b").road("bridge", "north", "village")
        val places = net.search(net.track("a", "bridge", "b"), net.fuel("f", 2000, 1005))
        val exit = assertNotNull(places.exit())
        assertNear(6000.0, exit.routeM)
        assertNear(5000.0, exit.detourM)
        assertNull(places.exit(corridor = 2000.0))
        assertNear(5000.0, places.single().backM!!)
    }

    @Test
    fun `no way from a bridge down to the road below`() {
        // The side road passes under the route without a junction
        val net = Net().node("a", 0, 0).node("b", 4000, 0).node("s", 2000, -2000).node("n", 2000, 2000)
            .road("a", "b").road("s", "n")
        assertTrue(net.search(net.track("a", "b"), net.fuel("f", 2010, 500)).isEmpty())
    }

    @Test
    fun `motorway is left only at the exit`() {
        val net = Net().node("a", 0, 0).node("exit", 8000, 0).node("b", 12000, 0)
            .node("ramp", 8300, 300).node("village", 2000, 300)
            .road("a", "exit", "b", oneway = true, motorway = true)
            .road("exit", "ramp", oneway = true, motorway = true)
            .road("ramp", "village")
        // 50 m beside the motorway at km 2, but reached only from the exit at km 8
        val places = net.search(net.track("a", "exit", "b"), net.fuel("f", 2000, 80))
        assertTrue(places.isEmpty(), "220 m from the nearest road is too far")
        val exit = assertNotNull(net.search(net.track("a", "exit", "b"), net.fuel("f", 2000, 250)).exit())
        assertNear(8000.0, exit.routeM)
        assertNear(6770.0, exit.detourM)
    }

    @Test
    fun `station on the other carriageway is not on the route`() {
        val net = Net().node("a", 0, 0).node("b", 10000, 0).node("c", 10000, 30).node("d", 0, 30)
            .node("in", 5200, 30).node("yard", 5000, 80).node("out", 4800, 30)
            .road("a", "b", oneway = true, motorway = true).road("c", "in", "out", "d", oneway = true, motorway = true)
            .road("in", "yard", "out", oneway = true)
        assertTrue(net.search(net.track("a", "b"), net.fuel("f", 5000, 85)).isEmpty())
    }

    @Test
    fun `one way makes the way back longer`() {
        val net = Net().node("a", 0, 0).node("x", 3000, 0).node("y", 5000, 0).node("b", 8000, 0).node("f", 3000, 1000)
            .road("a", "x", "y", "b").road("x", "f", "y", oneway = true)
        val place = net.search(net.track("a", "x", "y", "b"), net.fuel("f", 3000, 1005)).single()
        assertNear(1000.0, place.nextExit(0.0, 20_000.0)!!.detourM)
        assertNear(2236.0, place.backM!!)
    }

    @Test
    fun `after the best exit the next one is offered`() {
        val net = Net().node("a", 0, 0).node("x", 3000, 0).node("y", 9000, 0).node("b", 12000, 0).node("f", 3000, 2000)
            .road("a", "x", "y", "b").road("x", "f", "y")
        val places = net.search(net.track("a", "x", "y", "b"), net.fuel("f", 3000, 2005))
        assertNear(2000.0, places.exit()!!.detourM)
        val later = assertNotNull(places.exit(from = 3500.0))
        assertTrue(later.routeM >= 3500 && later.detourM > 2000)
    }

    @Test
    fun `passed place is not ahead any more`() {
        val net = Net().node("a", 0, 0).node("x", 3000, 0).node("f", 3000, 500).node("c", 5500, 0).node("d", 5500, 900).node("b", 9000, 0)
            .road("a", "x", "c", "b").road("x", "f").road("c", "d")
        val places = net.search(net.track("a", "x", "c", "b"), net.fuel("f", 3000, 500))
        assertNear(3000.0, places.exit(from = 2500.0)!!.routeM)
        assertNull(places.exit(from = 3100.0))
    }

    @Test
    fun `round trip offers the first pass and then the second`() {
        val net = Net().node("a", 0, 0).node("x", 2000, 0).node("y", 2000, 8000).node("z", 0, 8000)
            .road("a", "x", "y", "z", "a")
        val track = net.track("a", "x", "y", "z", "a", "x")
        val places = net.search(track, net.fuel("f", 1000, 10))
        assertNear(1000.0, places.exit()!!.routeM)
        assertNear(21000.0, places.exit(from = 1500.0, corridor = 500.0)!!.routeM)
        assertNull(places.exit(from = 21500.0, corridor = 500.0))
    }

    @Test
    fun `out and back on the same road`() {
        val net = Net().node("a", 0, 0).node("x", 2000, 0).node("pass", 6000, 0).node("f", 2000, 700)
            .road("a", "x", "pass").road("x", "f")
        val track = net.track("a", "x", "pass", "x", "a")
        val places = net.search(track, net.fuel("f", 2000, 700))
        assertNear(2000.0, places.exit()!!.routeM)
        assertNear(10000.0, places.exit(from = 6500.0)!!.routeM)
        assertNear(700.0, places.exit(from = 6500.0)!!.detourM)
    }

    @Test
    fun `list is sorted by the distance on the route and filtered`() {
        val net = Net().node("a", 0, 0).node("b", 9000, 0).road("a", "b")
        val places = net.search(net.track("a", "b"), net.fuel("late", 7000, 5), net.fuel("early", 2000, 5))
        assertEquals(listOf("early", "late"), upcoming(places, setOf(Category.FUEL), 0.0, 1000.0).map { it.place.name })
        val next = upcoming(places, setOf(Category.FUEL), 5000.0, 1000.0).single()
        assertEquals("late", next.place.name)
        assertNear(2000.0, next.aheadM)
        assertTrue(upcoming(places, setOf(Category.SLEEP), 0.0, 1000.0).isEmpty())
    }
}
