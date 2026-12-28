package io.github.zedage.ridebutler.core

import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TunnelsTest {
    private class Road(val kind: String, val isTunnel: Boolean, vararg val points: Pair<Int, Int>)

    private val net = Net().node("a", 0, 0).node("b", 6000, 0)
    private val track = net.track("a", "b")

    private fun find(vararg roads: Road, on: Track = track) = Tunnels(tiles(roads.toList())).along(on, 0.0, on.lengthM)

    private fun assertTunnels(found: List<Tunnel>, vararg expected: Pair<Int, Int>) {
        assertEquals(expected.size, found.size)
        for ((f, e) in found zip expected.toList()) {
            assertEquals(e.first.toDouble(), f.fromM, 35.0)
            assertEquals(e.second.toDouble(), f.toM, 35.0)
        }
    }

    @Test
    fun `long tunnel over several tiles is one`() {
        // A tile is about 1900 m wide here
        assertTunnels(
            find(Road("major_road", false, 0 to 0, 1000 to 0), Road("major_road", true, 1000 to 0, 5000 to 0), Road("major_road", false, 5000 to 0, 6000 to 0)),
            1000 to 5000,
        )
    }

    @Test
    fun `only the wanted part of the track is searched`() {
        val tunnels = Tunnels(tiles(listOf(Road("highway", true, 1000 to 0, 5000 to 0))))
        assertTunnels(tunnels.along(track, 0.0, 900.0))
        assertTunnels(tunnels.along(track, 2000.0, 3000.0), 2000 to 3000)
    }

    @Test
    fun `tunnels for trains and paths do not count`() =
        assertTunnels(find(Road("rail", true, 0 to 0, 6000 to 0), Road("path", true, 0 to 5, 6000 to 5)))

    @Test
    fun `a tunnel below the road does not count`() =
        assertTunnels(find(Road("highway", true, 3000 to -2000, 3000 to 2000), Road("minor_road", false, 0 to 0, 6000 to 0)))

    @Test
    fun `an open road beside the tunnel does not count as tunnel`() {
        val roads = arrayOf(Road("highway", true, 0 to 20, 6000 to 20), Road("minor_road", false, 0 to 0, 6000 to 0))
        assertTunnels(find(*roads))
        val inside = Net().node("a", 0, 20).node("b", 6000, 20).track("a", "b")
        assertTunnels(find(*roads, on = inside), 0 to 6000)
    }

    @Test
    fun `two tunnels with a short piece outside are one, with a long one two`() {
        assertTunnels(find(Road("highway", true, 1000 to 0, 2000 to 0), Road("highway", true, 2100 to 0, 3000 to 0)), 1000 to 3000)
        assertTunnels(find(Road("highway", true, 1000 to 0, 2000 to 0), Road("highway", true, 2400 to 0, 3000 to 0)), 1000 to 2000, 2400 to 3000)
    }

    @Test
    fun `no map and damaged map`() {
        assertTunnels(Tunnels { _, _, _ -> null }.along(track, 0.0, track.lengthM))
        assertFailsWith<java.io.IOException> { Tunnels { _, _, _ -> byteArrayOf(26, 100, 1) }.along(track, 0.0, 100.0) }
    }

    /** Vector tiles as in the map files. Roads are not cut at the border of a tile, which the format allows. */
    private fun tiles(roads: List<Road>): (Int, Int, Int) -> ByteArray? = { z, tileX, tileY ->
        val keys = listOf("kind", "is_tunnel", "name")
        val kinds = roads.map { it.kind }.distinct()
        val features = roads.map { road ->
            val tags = numbers(0, kinds.indexOf(road.kind)) + if (road.isTunnel) numbers(1, kinds.size) else ByteArray(0)
            var x = 0
            var y = 0
            val geometry = ByteArrayOutputStream()
            road.points.forEachIndexed { i, (east, north) ->
                val p = Net.position(east.toDouble(), north.toDouble())
                val n = (1 shl z).toDouble()
                val px = (((p.lon + 180) / 360 * n - tileX) * 4096).toInt()
                val py = (((1 - ln(tan(p.lat * PI / 180) + 1 / cos(p.lat * PI / 180)) / PI) / 2 * n - tileY) * 4096).toInt()
                if (i == 0) geometry.write(numbers(1 or (1 shl 3))) else if (i == 1) geometry.write(numbers(2 or (road.points.size - 1 shl 3)))
                geometry.write(numbers(zigzag(px - x), zigzag(py - y)))
                x = px
                y = py
            }
            part(2, part(2, tags) + numbers(3 shl 3, 2) + part(4, geometry.toByteArray()))
        }
        val values = kinds.map { part(4, part(1, it.toByteArray())) } + part(4, numbers(7 shl 3, 1))
        val layer = part(1, "roads".toByteArray()) + (features + keys.map { part(3, it.toByteArray()) } + values).reduce(ByteArray::plus) + numbers(5 shl 3, 4096)
        part(3, part(1, "water".toByteArray())) + part(3, layer)
    }

    private fun zigzag(v: Int) = (v shl 1) xor (v shr 31)
    private fun part(field: Int, content: ByteArray) = numbers(field shl 3 or 2, content.size) + content
    private fun numbers(vararg values: Int): ByteArray = ByteArrayOutputStream().also { out ->
        for (value in values) {
            var v = value
            while (v and 127.inv() != 0) {
                out.write(v and 127 or 128)
                v = v ushr 7
            }
            out.write(v)
        }
    }.toByteArray()
}
