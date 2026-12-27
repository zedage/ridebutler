package io.github.zedage.routecompanion.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MapTilesTest {
    @Test
    fun `numbers of the tiles as in the specification`() {
        assertEquals(listOf(0L, 1L, 2L, 3L, 4L, 5L), listOf(
            MapTiles.tileId(0, 0, 0), MapTiles.tileId(1, 0, 0), MapTiles.tileId(1, 0, 1), MapTiles.tileId(1, 1, 1), MapTiles.tileId(1, 1, 0), MapTiles.tileId(2, 0, 0),
        ))
        assertEquals(19078479L, MapTiles.tileId(12, 3423, 1763))
        assertNull(MapTiles.tileId(1, 2, 0))
        // Every tile of a zoom level has its own number
        val all = (0 until 32).flatMap { x -> (0 until 32).map { y -> MapTiles.tileId(5, x, y) } }
        assertEquals((341L until 1365L).toList(), all.map { it!! }.sorted())
    }

    @Test
    fun `several maps are read as one`() = withFiles { a, b, broken ->
        // Tile numbers 1 to 4 are zoom 1. Number 3 stands for 3 and 4.
        write(a, listOf(Entry(0, 1, "world"), Entry(1, 1, "west")))
        write(b, listOf(Entry(0, 1, "same world"), Entry(3, 2, "east")), leaf = true)
        broken.writeText("not a map")
        MapTiles(listOf(broken, a, b)).use { maps ->
            fun text(z: Int, x: Int, y: Int) = maps.tile(z, x, y)?.decodeToString()
            assertEquals("world", text(0, 0, 0))
            assertEquals("west", text(1, 0, 0))
            assertEquals("east" to "east", text(1, 1, 1) to text(1, 1, 0))
            assertNull(text(1, 0, 1))
            assertNull(text(2, 0, 0))
        }
    }

    private class Entry(val id: Long, val run: Int, val text: String)

    private fun withFiles(test: (File, File, File) -> Unit) {
        val files = List(3) { File.createTempFile("map", ".pmtiles") }
        try {
            test(files[0], files[1], files[2])
        } finally {
            files.forEach { it.delete() }
        }
    }

    private fun zip(bytes: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(bytes) } }.toByteArray()

    /** Small numbers only, so that each is one byte. */
    private fun directory(ids: List<Long>, runs: List<Int>, lengths: List<Int>): ByteArray {
        val steps = ids.mapIndexed { i, id -> (id - if (i == 0) 0 else ids[i - 1]).toInt() }
        val offsets = ids.indices.map { if (it == 0) 1 else 0 }
        return zip((listOf(ids.size) + steps + runs + lengths + offsets).map { require(it < 128); it.toByte() }.toByteArray())
    }

    private fun write(file: File, entries: List<Entry>, leaf: Boolean = false) {
        val tiles = entries.map { zip(it.text.toByteArray()) }
        val list = directory(entries.map { it.id }, entries.map { it.run }, tiles.map { it.size })
        val root = if (leaf) directory(listOf(entries[0].id), listOf(0), listOf(list.size)) else list
        val leaves = if (leaf) list else ByteArray(0)
        val head = ByteBuffer.allocate(127).order(ByteOrder.LITTLE_ENDIAN).put("PMTiles".toByteArray()).put(3)
        head.putLong(8, 127).putLong(16, root.size.toLong()).putLong(40, 127L + root.size).putLong(56, 127L + root.size + leaves.size)
        head.put(97, 2).put(98, 2)
        file.writeBytes(head.array() + root + leaves + tiles.reduce(ByteArray::plus))
    }
}
