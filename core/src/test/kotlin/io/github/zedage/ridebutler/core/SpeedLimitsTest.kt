package io.github.zedage.ridebutler.core

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpeedLimitsTest {
    private fun both(kmh: Int) = Limit(kmh, kmh)
    private fun SpeedLimits.at(x: Number, y: Number, bearing: Number, last: Int? = null) =
        at(Net.position(x.toDouble(), y.toDouble()), bearing.toDouble(), last)

    private fun limits(net: Net) = SpeedLimits(net.edges(), Net.position(0.0, 0.0))

    @Test
    fun `limit of the road and the direction`() {
        val l = limits(Net().node("a", 0, 0).node("b", 1000, 0).road("a", "b", limit = Limit(60, 80)))
        assertEquals(60, l.at(500, -4, 90))
        assertEquals(80, l.at(500, 4, 270))
        assertNull(l.at(500, -4, 0), "crossing it")
        assertNull(l.at(500, 60, 90), "beside it")
    }

    @Test
    fun `road without a limit does not take the one beside it`() {
        val l = limits(
            Net().node("a", 0, 0).node("b", 1000, 0).node("c", 0, 18).node("d", 1000, 18)
                .road("a", "b", limit = both(120)).road("c", "d"),
        )
        assertEquals(120, l.at(500, 2, 90))
        assertNull(l.at(500, 17, 90, 120))
    }

    @Test
    fun `equally near roads keep the limit until it is clear`() {
        val l = limits(Net().node("a", 0, 0).node("b", 500, 0).node("c", 1000, 0).road("a", "b", limit = both(80)).road("b", "c", limit = both(50)))
        assertEquals(80, l.at(499, 0, 90, 80))
        assertNull(l.at(501, 0, 90))
        assertEquals(50, l.at(520, 0, 90, 80))
    }

    @Test
    fun `wrong direction of a one-way road is another road`() {
        val l = limits(Net().node("a", 0, 0).node("b", 1000, 0).road("a", "b", oneway = true, limit = both(100)))
        assertNull(l.at(500, 0, 270))
    }

    @Test
    fun `limits survive writing, also without the file and over a border`() {
        val dirs = List(2) { Files.createTempDirectory("region").toFile() }
        try {
            val net = Net().node("a", 0, 0).node("b", 1000, 0).node("c", 2000, 0).node("far", 9000, 0).node("farther", 9900, 0)
                .road("a", "b", limit = Limit(60, 0)).road("b", "c").road("far", "farther", limit = both(80))
            for (d in dirs) RegionPackage.writeRoads(File(d, RegionPackage.ROADS), net.edges())
            val at = Net.position(0.0, 0.0)
            assertEquals(listOf(Limit.UNKNOWN, Limit.UNKNOWN), RegionPackage.readLimits(dirs, at, 3000.0).map { it.limit })
            for (i in 0..1) {
                RegionPackage.writeSpeeds(File(dirs[i], RegionPackage.SPEEDS), net.edges())
                assertEquals(setOf(Limit(60, 0), Limit.UNKNOWN), RegionPackage.readLimits(dirs, at, 3000.0).map { it.limit }.toSet())
                File(dirs[i], RegionPackage.SPEEDS).delete()
            }
        } finally {
            dirs.forEach { it.deleteRecursively() }
        }
    }

    @Test
    fun `two roads between the same junctions with different limits are not known`() {
        val dir = Files.createTempDirectory("region").toFile()
        try {
            val one = Net().node("a", 0, 0).node("b", 1000, 0).road("a", "b", limit = both(60)).edges()[0]
            val other = RoadEdge(one.from, one.to, one.flags, intArrayOf(one.lats[0], one.lats[0] + 5000, one.lats[1]), intArrayOf(one.lons[0], one.lons[0] + 5000, one.lons[1]))
            RegionPackage.writeRoads(File(dir, RegionPackage.ROADS), listOf(one, other))
            RegionPackage.writeSpeeds(File(dir, RegionPackage.SPEEDS), listOf(one, other))
            assertEquals(listOf(Limit.UNKNOWN, Limit.UNKNOWN), RegionPackage.readLimits(listOf(dir), Net.position(0.0, 0.0), 3000.0).map { it.limit })
        } finally {
            dir.deleteRecursively()
        }
    }
}
