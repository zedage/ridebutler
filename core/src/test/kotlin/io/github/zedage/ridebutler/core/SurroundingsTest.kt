package io.github.zedage.ridebutler.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SurroundingsTest {
    private fun Net.around(vararg places: Place) = Surroundings(graph(), places.toList(), at("a"), 50_000.0)
    private fun Nearby.names() = list(setOf(Category.FUEL)).map { it.place.name }

    @Test
    fun `nearest on the road first and in all directions`() {
        // "river" is 1 km away in the air, but 9 km over the bridge
        val net = Net().node("w", -4000, 0).node("a", 0, 0).node("b", 4000, 0).node("c", 4000, 1000).node("d", 0, 1000).road("w", "a", "b", "c", "d")
        val around = net.around(net.fuel("river", 0, 1000), net.fuel("east", 3000, 10), net.fuel("west", -2000, 10))
        val list = around.from(net.at("a"), 10_000.0).list(setOf(Category.FUEL))
        assertEquals(listOf("west", "east", "river"), list.map { it.place.name })
        for ((expected, p) in listOf(2010.0, 3010.0, 9000.0).zip(list)) assertEquals(expected, p.aheadM, 20.0)
        assertEquals(listOf<String?>("west", "east"), around.from(net.at("a"), 5_000.0).names())
        // From another position without loading again
        assertEquals(listOf<String?>("east", "river", "west"), around.from(net.at("c"), 10_000.0).names())
    }

    @Test
    fun `several categories in one list, the fuel station before its shop`() {
        val net = Net().node("a", 0, 0).node("b", 5000, 0).road("a", "b")
        val fuel = net.fuel("station", 2000, 10)
        val around = net.around(fuel.copy(category = Category.SLEEP, name = "hotel", lon = net.fuel("", 3000, 10).lon), fuel.copy(category = Category.SHOP), fuel)
        fun names(vararg categories: Category) = around.from(net.at("a"), 10_000.0).list(setOf(*categories)).map { it.place.category }
        assertEquals(listOf(Category.FUEL, Category.SHOP, Category.SLEEP), names(*Category.entries.toTypedArray()))
        assertEquals(listOf(Category.SHOP, Category.SLEEP), names(Category.SLEEP, Category.SHOP))
        assertEquals(emptyList(), names())
    }

    @Test
    fun `one way street`() {
        val net = Net().node("a", 0, 0).node("b", 3000, 0).node("c", 3000, 1000).node("d", 0, 1000)
            .road("a", "b", "c", "d", "a", oneway = true)
        val list = net.around(net.fuel("before", 500, 5), net.fuel("behind", 1500, 5)).from(Net.position(1000.0, 0.0), 20_000.0).list(setOf(Category.FUEL))
        assertEquals(listOf("behind", "before"), list.map { it.place.name })
        assertEquals(505.0, list[0].aheadM, 20.0)
        assertEquals(7505.0, list[1].aheadM, 20.0)
    }

    @Test
    fun `same distance as the way that is drawn, also without a route`() {
        val net = Net().node("a", 0, 0).node("x", 2000, 0).node("b", 9000, 0).node("f", 2000, 3000).road("a", "x", "b").road("x", "f")
        val fuel = net.fuel("f", 2010, 2500)
        val here = Net.position(700.0, 20.0)
        val listed = net.around(fuel).from(here, 20_000.0).list(setOf(Category.FUEL)).single().aheadM
        val way = assertNotNull(DetourPlanner(net.graph()).plan(null, fuel, 0.0, here))
        assertEquals(way.there.lengthM + way.snapM, listed, 1.0)
        assertNull(way.back)
        val ride = DetourRide(way)
        ride.update(here, 0, null, 0.0, false)
        assertFalse(ride.isDone)
        ride.update(LatLon(fuel.lat, fuel.lon), 300_000, null, 0.0, false)
        assertTrue(ride.isDone, "no route to go back to")
    }

    @Test
    fun `a pin beside the road moves onto it, but not onto a motorway`() {
        val net = Net().node("a", 0, 0).node("b", 4000, 0).node("m", 0, 900).node("n", 4000, 900).road("a", "b").road("m", "n", motorway = true)
        val around = net.around(net.fuel("east", 3000, 10))
        val pin = assertNotNull(around.onRoad(Net.position(1000.0, 800.0)))
        assertEquals(0.0, distanceM(Net.position(1000.0, 0.0), pin), 2.0)
        assertEquals(2010.0, around.from(pin, 5_000.0).list(setOf(Category.FUEL)).single().aheadM, 20.0)
        assertNotNull(around.onRoad(net.at("a")))
        assertNull(around.onRoad(Net.position(1000.0, -2500.0)))
    }

    @Test
    fun `no road and no map are not the same as nothing there`() {
        val net = Net().node("a", 0, 0).node("b", 5000, 0).road("a", "b")
        assertEquals(Nearby.State.NO_ROAD, net.around().from(Net.position(0.0, 500.0), 5_000.0).state)
        assertEquals(Nearby.State.KNOWN, net.around().from(net.at("a"), 5_000.0).state)
        val dir = kotlin.io.path.createTempDirectory("region").toFile()
        try {
            RegionPackage.writeRoads(File(dir, RegionPackage.ROADS), net.edges())
            RegionPackage.writePlaces(File(dir, RegionPackage.PLACES), listOf(net.fuel("f", 1000, 5)))
            val near = Surroundings.load(listOf(dir), net.at("a"), 5_000.0)
            assertEquals(listOf<String?>("f"), near.from(net.at("a"), 5_000.0).names())
            assertTrue(near.covers(net.at("a"), 5_000.0))
            assertFalse(near.covers(net.at("b"), 5_000.0))
            val far = Net.position(300_000.0, 0.0)
            assertEquals(Nearby.State.NO_MAP, Surroundings.load(listOf(dir), far, 5_000.0).from(far, 5_000.0).state)
        } finally {
            dir.deleteRecursively()
        }
    }
}
