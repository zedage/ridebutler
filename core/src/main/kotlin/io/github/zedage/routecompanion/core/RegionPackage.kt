package io.github.zedage.routecompanion.core

import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor

/** Files of a region, described in specs/data-package.md. */
object RegionPackage {
    const val ROADS = "roads.bin"
    const val PLACES = "places.tsv"
    private const val MAGIC = 0x52435244 // RCRD
    private const val VERSION = 1
    private const val TILES_PER_DEGREE = 10
    private const val COLUMNS = 360 * TILES_PER_DEGREE

    private fun index(degrees: Double, base: Int) = floor((degrees + base) * TILES_PER_DEGREE).toInt()

    fun writeRoads(file: File, edges: List<RoadEdge>) {
        val tiles = edges.groupBy { index(it.lats[0] / E7, 90) * COLUMNS + index(it.lons[0] / E7, 180) }.toSortedMap()
        val bodies = tiles.mapValues { (_, list) ->
            val bytes = ByteArrayOutputStream()
            DeflaterOutputStream(bytes).use { out ->
                out.varint(list.size)
                for (e in list) {
                    out.varint(e.from)
                    out.varint(e.to)
                    out.varint(e.flags)
                    out.varint(e.lats.size)
                    var lat = 0
                    var lon = 0
                    for (i in e.lats.indices) {
                        out.varint(zigzag(e.lats[i] - lat))
                        out.varint(zigzag(e.lons[i] - lon))
                        lat = e.lats[i]
                        lon = e.lons[i]
                    }
                }
            }
            bytes.toByteArray()
        }
        DataOutputStream(BufferedOutputStream(file.outputStream())).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeInt(bodies.size)
            var offset = 12L + bodies.size * 16L
            for ((key, body) in bodies) {
                out.writeInt(key)
                out.writeLong(offset)
                out.writeInt(body.size)
                offset += body.size
            }
            for (body in bodies.values) out.write(body)
        }
    }

    /** Loads the roads around a track. Everything reachable within [radiusM] on the road is inside. */
    fun readRoads(file: File, track: Track, radiusM: Double): RoadGraph {
        val wanted = tilesAround(track, radiusM)
        val edges = ArrayList<RoadEdge>()
        RandomAccessFile(file, "r").use { f ->
            if (f.readInt() != MAGIC || f.readInt() != VERSION) throw IOException("Not a road file of version $VERSION")
            val header = ByteArray(f.readInt() * 16)
            f.readFully(header)
            val index = DataInputStream(ByteArrayInputStream(header))
            repeat(header.size / 16) {
                val key = index.readInt()
                val offset = index.readLong()
                val body = ByteArray(index.readInt().takeIf { key in wanted } ?: return@repeat)
                f.seek(offset)
                f.readFully(body)
                readTile(InflaterInputStream(ByteArrayInputStream(body)).buffered(), edges)
            }
        }
        return RoadGraph(edges)
    }

    private fun tilesAround(track: Track, radiusM: Double): Set<Int> {
        val result = HashSet<Int>()
        // One tile more than the radius: an edge is stored where it starts
        val dy = ceil(radiusM / METERS_PER_DEGREE * TILES_PER_DEGREE).toInt() + 1
        var last = -1
        for (p in track.points) {
            val y = index(p.lat, 90)
            val x = index(p.lon, 180)
            if (y * COLUMNS + x == last) continue
            last = y * COLUMNS + x
            val dx = ceil(radiusM / (METERS_PER_DEGREE * cos(p.lat * PI / 180)) * TILES_PER_DEGREE).toInt() + 1
            for (j in y - dy..y + dy) for (i in x - dx..x + dx) result.add(j * COLUMNS + i)
        }
        return result
    }

    private fun readTile(input: InputStream, edges: MutableList<RoadEdge>) {
        repeat(input.varint()) {
            val from = input.varint()
            val to = input.varint()
            val flags = input.varint()
            val size = input.varint()
            val lats = IntArray(size)
            val lons = IntArray(size)
            var lat = 0
            var lon = 0
            for (i in 0 until size) {
                lat += unzigzag(input.varint())
                lon += unzigzag(input.varint())
                lats[i] = lat
                lons[i] = lon
            }
            edges.add(RoadEdge(from, to, flags, lats, lons))
        }
    }

    fun writePlaces(file: File, places: List<Place>) = file.bufferedWriter().use { out ->
        for (p in places) {
            val fields = listOf(p.category.name, p.kind, p.lat, p.lon, p.name, p.openingHours, p.phone, p.town)
            out.write(fields.joinToString("\t") { it?.toString()?.replace(Regex("[\\t\\r\\n]+"), " ") ?: "" })
            out.write("\n")
        }
    }

    /** Places within [radiusM] of the track (air distance). The air distance is never longer than the road. */
    fun readPlaces(file: File, track: Track, radiusM: Double): List<Place> {
        val tiles = tilesAround(track, radiusM)
        return file.useLines { lines ->
            lines.mapNotNull { line ->
                val f = line.split('\t')
                val lat = f[2].toDouble()
                val lon = f[3].toDouble()
                if (index(lat, 90) * COLUMNS + index(lon, 180) !in tiles) return@mapNotNull null
                fun text(i: Int) = f.getOrNull(i)?.ifEmpty { null } // older files have no town
                Place(Category.valueOf(f[0]), f[1], lat, lon, text(4), text(5), text(6), text(7))
            }.toList()
        }
    }

    private fun zigzag(v: Int) = (v shl 1) xor (v shr 31)
    private fun unzigzag(v: Int) = (v ushr 1) xor -(v and 1)

    private fun OutputStream.varint(value: Int) {
        var v = value
        while (v and 0x7f.inv() != 0) {
            write(v and 0x7f or 0x80)
            v = v ushr 7
        }
        write(v)
    }

    private fun InputStream.varint(): Int {
        var result = 0
        var shift = 0
        while (true) {
            val b = read()
            if (b < 0) throw IOException("Unexpected end of file")
            result = result or (b and 0x7f shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }
}
