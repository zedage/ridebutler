package io.github.zedage.routecompanion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetourTest {
    /** Route a-x-y-b eastwards, the fuel station f north of x. */
    private fun net(yM: Int) = Net().node("a", 0, 0).node("x", 2000, 0).node("y", yM, 0).node("b", yM + 9000, 0).node("f", 2000, 3000)
        .road("a", "x", "y", "b").road("x", "f")
    private fun Net.route() = track("a", "x", "y", "b")
    private fun Net.plan(leaveM: Double, rider: LatLon? = null, place: Place = fuel("f", 2000, 3000)) = DetourPlanner(graph()).plan(route(), place, leaveM, rider)
    private fun assertNear(expected: Double, actual: Double, by: Double = 60.0) = assertEquals(expected, actual, by)
    private fun assertAt(expected: LatLon, actual: LatLon) = assertTrue(distanceM(expected, actual) < 2, "$expected $actual")

    @Test
    fun `the only road is used in both directions`() {
        val net = net(4000)
        val d = assertNotNull(net.plan(2000.0))
        assertNear(3000.0, d.there.lengthM)
        assertAt(net.at("x"), d.there.points.first())
        assertAt(net.at("f"), d.there.points.last())
        assertNear(3000.0, d.back!!.lengthM)
        assertNear(2000.0, d.rejoinM)
    }

    @Test
    fun `comes back further on if at most 5 km are missed`() {
        val net = net(6500).road("f", "y")
        val d = net.plan(2000.0)!!
        assertNear(6500.0, d.rejoinM)
        assertAt(net.at("y"), d.back!!.points.last())
    }

    @Test
    fun `goes back to the exit if more than 5 km would be missed`() {
        assertNear(2000.0, net(7500).road("f", "y").plan(2000.0)!!.rejoinM)
    }

    @Test
    fun `a one way street is not ridden backwards`() {
        val net = Net().node("a", 0, 0).node("x", 2000, 0).node("b", 9000, 0).node("f", 2000, 1000).node("g", 0, 1000)
            .road("a", "x", "b").road("x", "f", oneway = true).road("f", "g", "a")
        val d = DetourPlanner(net.graph()).plan(net.track("a", "x", "b"), net.fuel("f", 2000, 1000), 2000.0)!!
        assertNear(1000.0, d.there.lengthM)
        assertNear(5000.0, d.back!!.lengthM)
        assertNear(2000.0, d.rejoinM)
    }

    @Test
    fun `no way back`() {
        val net = Net().node("a", 0, 0).node("x", 2000, 0).node("b", 9000, 0).node("f", 2000, 1000).node("g", 2000, 2000)
            .road("a", "x", "b").road("x", "f", "g", oneway = true)
        val d = DetourPlanner(net.graph()).plan(net.track("a", "x", "b"), net.fuel("f", 2000, 1000), 2000.0)!!
        assertNull(d.back)
    }

    @Test
    fun `starts at the rider beside the route`() {
        val net = net(4000)
        val d = net.plan(2000.0, rider = Net.position(2010.0, 1000.0))!!
        assertTrue(d.fromRider)
        assertNear(2000.0, d.there.lengthM)
        assertAt(Net.position(2000.0, 1000.0), d.there.points.first())
    }

    @Test
    fun `rider and place on the same piece of road`() {
        val net = net(4000)
        val d = net.plan(2000.0, rider = Net.position(2000.0, 2500.0), place = net.fuel("p", 2020, 1500))!!
        assertNear(1000.0, d.there.lengthM, 1.0)
        assertAt(Net.position(2000.0, 1500.0), d.there.points.last())
    }

    @Test
    fun `length agrees with the list`() {
        val net = net(4000)
        val place = net.fuel("p", 2050, 2200)
        val exit = net.search(net.route(), place).single().exits.first()
        val d = net.plan(exit.routeM, place = place)!!
        assertNear(exit.detourM, d.there.lengthM + d.snapM, 1.0)
        assertNear(exit.routeM, d.leaveM, 1.0)
    }

    /** Rides through the points at 20 m/s and returns what [see] says at each step. */
    private fun <T> ride(ride: DetourRide, route: Track, vararg way: Pair<Int, Int>, see: () -> T): List<T> {
        val progress = RouteProgress(route)
        var time = 0L
        val seen = ArrayList<T>()
        for ((a, b) in way.toList().zipWithNext()) {
            val dx = (b.first - a.first).toDouble()
            val dy = (b.second - a.second).toDouble()
            val n = (Math.hypot(dx, dy) / 20).toInt()
            val bearing = (Math.toDegrees(Math.atan2(dx, dy)) + 360) % 360
            for (i in 0..n) {
                val at = Net.position(a.first + dx * i / n, a.second + dy * i / n)
                time += 1000
                progress.update(at.lat, at.lon, time, bearing)
                ride.update(at, time, bearing, progress.positionM, progress.onRoute)
                seen.add(see())
            }
        }
        return seen
    }

    @Test
    fun `counts down to the place and then back to the route`() {
        val net = net(6000).road("f", "y")
        val ride = DetourRide(net.plan(2000.0)!!)
        ride(ride, net.route(), 0 to 0, 1000 to 0) {}
        assertNear(4000.0, ride.remainingM)
        val left = ride(ride, net.route(), 1000 to 0, 2000 to 0, 2000 to 2900) { ride.remainingM }
        assertTrue(left.zipWithNext().all { (a, b) -> b <= a + 30 }, "$left")
        assertNear(100.0, left.last())
        assertTrue(ride.isOnWay)
        assertFalse(ride.visited)
        ride(ride, net.route(), 2000 to 2900, 2000 to 3000) {}
        assertTrue(ride.visited)
        assertNear(5000.0, ride.remainingM)
        ride(ride, net.route(), 2000 to 3000, 5920 to 60) {}
        assertFalse(ride.isDone)
        ride(ride, net.route(), 5920 to 60, 6000 to 0) {}
        assertTrue(ride.isDone)
    }

    @Test
    fun `another way back also ends it`() {
        val net = net(4000)
        val ride = DetourRide(net.plan(2000.0)!!, visited = true)
        ride(ride, net.route(), 3000 to 1000, 3000 to 0, 3500 to 0) {}
        assertTrue(ride.isDone)
    }

    @Test
    fun `passing a place on the other side before the exit is not arriving`() {
        // The motorway passes f at 100 m, the exit is 3 km later
        val net = Net().node("a", 0, 0).node("x", 5000, 0).node("b", 9000, 0).node("u", 5000, 100).node("f", 2000, 100)
            .road("a", "x", "b", oneway = true, motorway = true).road("x", "u", "f")
        val track = net.track("a", "x", "b")
        val ride = DetourRide(DetourPlanner(net.graph()).plan(track, net.fuel("f", 2000, 30), 5000.0)!!)
        ride(ride, track, 0 to 0, 4000 to 0) {}
        assertFalse(ride.visited)
    }
}
