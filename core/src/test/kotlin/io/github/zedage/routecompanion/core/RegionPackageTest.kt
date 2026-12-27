package io.github.zedage.routecompanion.core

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
        val graph = RegionPackage.readRoads(file, net.track("a", "b"), 20_000.0)
        assertEquals(1, graph.edgeCount)
        assertEquals(5000f, graph.lengthM[0], 5f)
        assertEquals(true to false, graph.allows(0, true) to graph.allows(0, false))
    }

    @Test
    fun `places survive writing`() = withFile { file ->
        val near = net.fuel("Tab\tand Ünicode", 100, 0).copy(openingHours = "24/7", town = "Alphaville")
        RegionPackage.writePlaces(file, listOf(near, net.fuel("far", 200_000, 0)))
        assertEquals(listOf(near.copy(name = "Tab and Ünicode")), RegionPackage.readPlaces(file, net.track("a", "b"), 20_000.0))
    }

    @Test
    fun `places of an older file have no town`() = withFile { file ->
        file.writeText("SLEEP\thotel\t47.0\t8.0\tAlpha\t\t\n")
        val track = Track(null, listOf(LatLon(47.0, 8.0), LatLon(47.0, 8.01)))
        assertEquals(listOf(Place(Category.SLEEP, "hotel", 47.0, 8.0, "Alpha", null, null)), RegionPackage.readPlaces(file, track, 1_000.0))
    }
}
