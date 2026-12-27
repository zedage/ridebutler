package io.github.zedage.routecompanion.core

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.zip.GZIPInputStream

/** The maps of several regions as one. Neighbours share tiles, which are complete in each of them: the first one is enough. */
class MapTiles(files: List<File>) : Closeable {
    // One damaged file must not take away the other maps
    private val maps = files.mapNotNull { file ->
        try {
            MapFile(file)
        } catch (_: IOException) {
            null
        }
    }

    /** The unpacked vector tile, null outside of all maps. Can be called from several threads. */
    fun tile(z: Int, x: Int, y: Int): ByteArray? {
        val id = tileId(z, x, y) ?: return null
        return maps.firstNotNullOfOrNull { it.tile(id) }
    }

    override fun close() = maps.forEach { it.close() }

    companion object {
        /** Number of a tile in a PMTiles file: all smaller zoom levels, then along the Hilbert curve. */
        internal fun tileId(z: Int, x: Int, y: Int): Long? {
            if (z !in 0..26 || x !in 0 until (1 shl z) || y !in 0 until (1 shl z)) return null
            var id = ((1L shl (2 * z)) - 1) / 3
            var tx = x
            var ty = y
            for (bit in z - 1 downTo 0) {
                val s = 1 shl bit
                val rx = if (tx and s != 0) 1 else 0
                val ry = if (ty and s != 0) 1 else 0
                id += s.toLong() * s * ((3 * rx) xor ry)
                tx = tx and (s - 1)
                ty = ty and (s - 1)
                if (ry == 0) {
                    if (rx == 1) {
                        tx = s - 1 - tx
                        ty = s - 1 - ty
                    }
                    tx = ty.also { ty = tx }
                }
            }
            return id
        }
    }
}

/** Reader for one PMTiles 3 file. https://github.com/protomaps/PMTiles/blob/main/spec/v3/spec.md */
private class MapFile(file: File) : Closeable {
    private class Directory(val ids: LongArray, val runs: IntArray, val lengths: IntArray, val offsets: LongArray)

    private val channel = FileChannel.open(file.toPath(), StandardOpenOption.READ)
    private val leaves: Long
    private val data: Long
    private val root: Directory
    private val recent = object : LinkedHashMap<Long, Directory>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Long, Directory>) = size > 32
    }

    init {
        try {
            val head = ByteBuffer.wrap(read(0, 127)).order(ByteOrder.LITTLE_ENDIAN)
            val isKnown = String(head.array(), 0, 7, Charsets.US_ASCII) == "PMTiles" && head[7].toInt() == 3
            if (!isKnown || head[97].toInt() != GZIP || head[98].toInt() != GZIP) throw IOException("Unknown map format")
            leaves = head.getLong(40)
            data = head.getLong(56)
            root = directory(head.getLong(8), head.getLong(16).toInt())
        } catch (e: Exception) {
            channel.close()
            throw if (e is IOException) e else IOException(e)
        }
    }

    fun tile(id: Long): ByteArray? {
        var directory = root
        repeat(4) {
            val at = directory.ids.binarySearch(id).let { if (it >= 0) it else -it - 2 }
            if (at < 0) return null
            val offset = directory.offsets[at]
            val length = directory.lengths[at]
            if (directory.runs[at] > 0) {
                return if (id < directory.ids[at] + directory.runs[at]) unzip(read(data + offset, length)) else null
            }
            directory = synchronized(recent) { recent[offset] }
                ?: directory(leaves + offset, length).also { synchronized(recent) { recent[offset] = it } }
        }
        return null
    }

    private fun directory(offset: Long, length: Int): Directory {
        val bytes = unzip(read(offset, length))
        var p = 0
        fun number(): Long {
            var value = 0L
            var shift = 0
            while (true) {
                val b = bytes[p++].toInt()
                value = value or ((b and 127).toLong() shl shift)
                if (b >= 0) return value
                shift += 7
            }
        }
        val n = number().toInt()
        var id = 0L
        val ids = LongArray(n) { id += number(); id }
        val runs = IntArray(n) { number().toInt() }
        val lengths = IntArray(n) { number().toInt() }
        val offsets = LongArray(n)
        // 0: directly behind the one before
        for (i in 0 until n) offsets[i] = number().let { if (it == 0L && i > 0) offsets[i - 1] + lengths[i - 1] else it - 1 }
        return Directory(ids, runs, lengths, offsets)
    }

    private fun read(offset: Long, length: Int): ByteArray {
        val buffer = ByteBuffer.allocate(length)
        while (buffer.hasRemaining()) if (channel.read(buffer, offset + buffer.position()) < 0) throw IOException("Map file is too short")
        return buffer.array()
    }

    private fun unzip(bytes: ByteArray) = GZIPInputStream(bytes.inputStream(), 1 shl 13).use { it.readBytes() }

    override fun close() = channel.close()

    private companion object {
        const val GZIP = 2
    }
}
