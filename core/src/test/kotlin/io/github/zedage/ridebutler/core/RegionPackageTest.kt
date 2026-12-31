package io.github.zedage.ridebutler.core

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class RegionPackageTest {
    private val net = Net().node("a", 0, 0).node("b", 5000, 0).node("far", 200_000, 0).node("farther", 201_000, 0)
        .road("a", "b", oneway = true).road("far", "farther")

    private fun <T> withFile(block: (File) -> T): T {
        val file = File.createTempFile("region", null)
        return try { block(file) } finally { file.delete() }
    }

    @Test
    fun `roads survive writing and only the area of the track is read`() = withFile { file ->
        RegionPackage.writeRoads(file, net.edges())
        val graph = RegionPackage.readRoads(listOf(file), net.track("a", "b"), 20_000.0)
        assertEquals(1, graph.edgeCount)
        assertEquals(5000f, graph.lengthM[0], 5f)
        assertEquals(true to false, graph.allows(0, true) to graph.allows(0, false))
    }

    @Test
    fun `two regions become one network`() = withFile { west ->
        withFile { east ->
            // Both have the road over the border from "b" to "c"
            val all = Net().node("a", 0, 0).node("b", 3000, 0).node("c", 6000, 0).node("d", 9000, 0).road("a", "b", "c", "d")
            RegionPackage.writeRoads(west, all.edges().take(2))
            RegionPackage.writeRoads(east, all.edges().drop(1))
            val track = all.track("a", "d")
            val graph = RegionPackage.readRoads(listOf(west, east), track, 5_000.0)
            assertEquals(3 to 4, graph.edgeCount to graph.nodeCount)
            assertEquals(emptyList(), MapMatcher(graph).match(track).gaps)
            assertEquals(emptyList(), RegionPackage.missing(listOf(west, east), track))
        }
    }

    @Test
    fun `missing country far ahead is known from the start`() = withFile { file ->
        val long = Net().node("a", 0, 0).node("b", 50_000, 0).node("c", 200_000, 0).road("a", "b", "c")
        RegionPackage.writeRoads(file, long.edges().take(1))
        // Only the tile at the start has a road here, a real region has roads everywhere
        val gap = RegionPackage.missing(listOf(file), long.track("a", "b", "c")).single()
        assertEquals(true, gap.fromM < 30_000)
        assertEquals(200_000.0, gap.toM, 100.0)
    }

    @Test
    fun `place of two regions is listed once`() {
        val a = net.fuel("Alpha", 0, 0)
        val nameless = net.fuel("", 100, 0).copy(name = null)
        val list = listOf(a, a.copy(openingHours = "24/7"), nameless, nameless, net.fuel("Alpha", 500, 0))
        assertEquals(listOf("24/7", null, null), distinctPlaces(list).map { it.openingHours })
    }

    @Test
    fun `places survive writing`() = withFile { file ->
        val near = net.fuel("Tab\tand Ünicode", 100, 0).copy(openingHours = "24/7", town = "Alphaville", cuisine = "pizza;italian", stars = 3)
        RegionPackage.writePlaces(file, listOf(near, net.fuel("far", 200_000, 0)))
        assertEquals(listOf(near.copy(name = "Tab and Ünicode")), RegionPackage.readPlaces(file, net.track("a", "b"), 20_000.0))
    }

    @Test
    fun `shops are far away for older versions`() = withFile { file ->
        val shop = Place(Category.SHOP, "bakery", 47.0, 8.0, "Beta", "24/7", null, "Alphaville")
        val fuel = Place(Category.FUEL, "fuel", 47.0, 8.0, "Alpha", null, null)
        val track = Track(null, listOf(LatLon(47.0, 8.0), LatLon(47.0, 8.01)))
        RegionPackage.writePlaces(file, listOf(fuel, shop))
        assertEquals(listOf(shop, fuel), RegionPackage.readPlaces(file, track, 1_000.0))
        // What versions before 0.17 read as position
        assertEquals(listOf("90", "0"), file.readLines().first().split('\t').slice(2..3))
        assertEquals(false, RegionPackage.isWithoutShops(file, track, 1_000.0))
        file.writeText("LATER\tx\t47.0\t8.0\n")
        assertEquals(emptyList(), RegionPackage.readPlaces(file, track, 1_000.0))
    }

    @Test
    fun `a file without shops is noticed only where it has places`() = withFile { file ->
        RegionPackage.writePlaces(file, listOf(Place(Category.FUEL, "fuel", 47.0, 8.0, "Alpha", null, null)))
        fun track(lat: Double) = Track(null, listOf(LatLon(lat, 8.0), LatLon(lat, 8.01)))
        assertEquals(listOf(true, false), listOf(47.0, 50.0).map { RegionPackage.isWithoutShops(file, track(it), 1_000.0) })
    }

    @Test
    fun `places of an older file have no town, kitchen and stars`() = withFile { file ->
        file.writeText("SLEEP\thotel\t47.0\t8.0\tAlpha\t\t\n")
        val track = Track(null, listOf(LatLon(47.0, 8.0), LatLon(47.0, 8.01)))
        assertEquals(listOf(Place(Category.SLEEP, "hotel", 47.0, 8.0, "Alpha", null, null)), RegionPackage.readPlaces(file, track, 1_000.0))
    }
}
