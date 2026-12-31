package io.github.zedage.ridebutler.core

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

    /** Optional: older regions do not have it. */
    const val SPEEDS = "speeds.bin"
    private const val MAGIC = 0x52435244 // RCRD
    private const val VERSION = 2
    private const val SPEEDS_MAGIC = 0x52435350 // RCSP
    private const val SPEEDS_VERSION = 1
    private const val TILES_PER_DEGREE = 10
    private const val COLUMNS = 360 * TILES_PER_DEGREE

    private fun index(degrees: Double, base: Int) = floor((degrees + base) * TILES_PER_DEGREE).toInt()

    private fun tiles(edges: List<RoadEdge>) = edges.groupBy { index(it.lats[0] / E7, 90) * COLUMNS + index(it.lons[0] / E7, 180) }.toSortedMap()

    fun writeRoads(file: File, edges: List<RoadEdge>) {
        val bodies = tiles(edges).mapValues { (_, list) ->
            val bytes = ByteArrayOutputStream()
            DeflaterOutputStream(bytes).use { out ->
                out.varint(list.size)
                var from = 0L
                for (e in list.sortedBy { it.from }) {
                    out.varlong(zigzag(e.from - from))
                    out.varlong(zigzag(e.to - e.from))
                    from = e.from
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
        writeTiles(file, MAGIC, VERSION, bodies)
    }

    /**
     * The speed limits of the same roads. A road is found again by its two junctions, so the file fits to roads of another day too.
     * If two roads connect the same junctions, both must have the same limits.
     */
    fun writeSpeeds(file: File, edges: List<RoadEdge>) {
        val bodies = tiles(edges).mapValues { (_, list) ->
            val known = list.groupBy { it.from to it.to }.values.mapNotNull { same -> same[0].takeIf { e -> e.limit != Limit.UNKNOWN && same.all { it.limit == e.limit } } }
            val bytes = ByteArrayOutputStream()
            DeflaterOutputStream(bytes).use { out ->
                out.varint(known.size)
                var from = 0L
                for (e in known.sortedBy { it.from }) {
                    out.varlong(zigzag(e.from - from))
                    out.varlong(zigzag(e.to - e.from))
                    from = e.from
                    out.varint(e.limit.forward)
                    out.varint(e.limit.backward)
                }
            }
            bytes.toByteArray()
        }
        writeTiles(file, SPEEDS_MAGIC, SPEEDS_VERSION, bodies)
    }

    private fun writeTiles(file: File, magic: Int, version: Int, bodies: Map<Int, ByteArray>) {
        DataOutputStream(BufferedOutputStream(file.outputStream())).use { out ->
            out.writeInt(magic)
            out.writeInt(version)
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

    /**
     * Loads the roads around a track out of all regions. Everything reachable within [radiusM] on the road is inside.
     * Neighbouring regions both have the roads at the border: the same piece is taken once.
     */
    fun readRoads(files: List<File>, track: Track, radiusM: Double): RoadGraph {
        val wanted = tilesAround(track, radiusM)
        val tiles = HashMap<Int, ArrayList<RoadEdge>>()
        for (file in files) RandomAccessFile(file, "r").use { f ->
            for (t in readIndex(f)) {
                if (t.key !in wanted) continue
                val edges = ArrayList<RoadEdge>()
                readTile(body(f, t), edges)
                val known = tiles.putIfAbsent(t.key, edges) ?: continue
                val seen = known.mapTo(HashSet(), ::Piece)
                edges.filterTo(known) { Piece(it) !in seen }
            }
        }
        return RoadGraph(tiles.values.flatten())
    }

    private fun body(f: RandomAccessFile, t: Tile): InputStream {
        val body = ByteArray(t.size)
        f.seek(t.offset)
        f.readFully(body)
        return InflaterInputStream(ByteArrayInputStream(body)).buffered()
    }

    /**
     * All roads with a point within [radiusM] of a position, with their speed limits. Reads one tile after the other and keeps
     * only what is near: this runs beside a large road network. [regions] are folders.
     */
    fun readLimits(regions: List<File>, at: LatLon, radiusM: Double): List<RoadEdge> {
        val y = index(at.lat, 90)
        val x = index(at.lon, 180)
        val wanted = (-1..1).flatMapTo(HashSet()) { j -> (-1..1).map { i -> (y + j) * COLUMNS + x + i } }
        val dLat = (radiusM / METERS_PER_DEGREE * E7).toInt()
        val dLon = (dLat / cos(at.lat * PI / 180)).toInt()
        val lat = (at.lat * E7).toInt()
        val lon = (at.lon * E7).toInt()
        val result = LinkedHashMap<Piece, RoadEdge>()
        for (region in regions) {
            val limits = HashMap<Pair<Long, Long>, Limit>()
            val speeds = File(region, SPEEDS)
            if (speeds.isFile) RandomAccessFile(speeds, "r").use { f ->
                for (t in readIndex(f, SPEEDS_MAGIC, SPEEDS_VERSION)) if (t.key in wanted) readSpeeds(body(f, t), limits)
            }
            RandomAccessFile(File(region, ROADS), "r").use { f ->
                for (t in readIndex(f)) {
                    if (t.key !in wanted) continue
                    val edges = ArrayList<RoadEdge>()
                    readTile(body(f, t), edges)
                    for (e in edges) {
                        if (e.lats.min() > lat + dLat || e.lats.max() < lat - dLat || e.lons.min() > lon + dLon || e.lons.max() < lon - dLon) continue
                        val limit = limits[e.from to e.to]
                        // At a border the neighbour may know the limit
                        if (limit != null || Piece(e) !in result) result[Piece(e)] = RoadEdge(e.from, e.to, e.flags, e.lats, e.lons, limit ?: Limit.UNKNOWN)
                    }
                }
            }
        }
        return result.values.toList()
    }

    private fun readSpeeds(input: InputStream, limits: MutableMap<Pair<Long, Long>, Limit>) {
        var from = 0L
        repeat(input.varint()) {
            from += unzigzag(input.varlong())
            val to = from + unzigzag(input.varlong())
            limits[from to to] = Limit(input.varint(), input.varint())
        }
    }

    /**
     * The parts of the track where no region has any road, also not in the tiles around: an edge is stored where it starts.
     * Reads only the index, so it is fast for the longest track.
     */
    fun missing(files: List<File>, track: Track): List<Gap> {
        val stored = files.flatMapTo(HashSet()) { file -> RandomAccessFile(file, "r").use { f -> readIndex(f).map { it.key } } }
        val known = HashMap<Int, Boolean>()
        val result = ArrayList<Gap>()
        var from = -1.0
        for ((i, p) in track.points.withIndex()) {
            val tile = index(p.lat, 90) * COLUMNS + index(p.lon, 180)
            val isKnown = known.getOrPut(tile) { (-1..1).any { y -> (-1..1).any { x -> tile + y * COLUMNS + x in stored } } }
            if (!isKnown && from < 0) from = track.distances[i]
            if (from >= 0 && (isKnown || i == track.points.lastIndex)) {
                result.add(Gap(from, track.distances[i]))
                from = -1.0
            }
        }
        return result
    }

    private class Tile(val key: Int, val offset: Long, val size: Int)

    /** Two roads can connect the same junctions, so the shape counts too. */
    private data class Piece(val from: Long, val to: Long, val lats: Int, val lons: Int) {
        constructor(e: RoadEdge) : this(e.from, e.to, e.lats.contentHashCode(), e.lons.contentHashCode())
    }

    private fun readIndex(f: RandomAccessFile, magic: Int = MAGIC, version: Int = VERSION): List<Tile> {
        if (f.readInt() != magic || f.readInt() != version) throw IOException("Not a file of version $version")
        val header = ByteArray(f.readInt() * 16)
        f.readFully(header)
        val index = DataInputStream(ByteArrayInputStream(header))
        return List(header.size / 16) { Tile(index.readInt(), index.readLong(), index.readInt()) }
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
        var from = 0L
        repeat(input.varint()) {
            from += unzigzag(input.varlong())
            val to = from + unzigzag(input.varlong())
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

    /**
     * Versions before 0.17 stop at a category they do not know, but only after they have skipped what is far away. For them
     * the shops are at the North Pole, the real position is in the last two columns. Shops first, for [isWithoutShops].
     */
    fun writePlaces(file: File, places: List<Place>) = file.bufferedWriter().use { out ->
        for (p in places.sortedBy { it.category != Category.SHOP }) {
            val rest = listOf(p.name, p.openingHours, p.phone, p.town, p.cuisine, p.stars)
            val fields = listOf<Any?>(p.category.name, p.kind) +
                if (p.category == Category.SHOP) listOf(90, 0) + rest + listOf(p.lat, p.lon) else listOf(p.lat, p.lon) + rest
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
                val at = if (f.size > 11) 10 else 2
                val lat = f[at].toDouble()
                val lon = f[at + 1].toDouble()
                if (index(lat, 90) * COLUMNS + index(lon, 180) !in tiles) return@mapNotNull null
                val category = Category.entries.find { it.name == f[0] } ?: return@mapNotNull null // from a later version
                fun text(i: Int) = f.getOrNull(i)?.ifEmpty { null } // older files have no town, cuisine and stars
                Place(category, f[1], lat, lon, text(4), text(5), text(6), text(7), text(8), text(9)?.toIntOrNull())
            }.toList()
        }
    }

    /**
     * The places around the track are from before there were shops. The list must not say that there are none. Reads the
     * whole file only then.
     */
    fun isWithoutShops(file: File, track: Track, radiusM: Double): Boolean =
        file.useLines { lines -> lines.firstOrNull()?.startsWith(Category.SHOP.name) == false } && readPlaces(file, track, radiusM).isNotEmpty()

    private fun zigzag(v: Int) = (v shl 1) xor (v shr 31)
    private fun unzigzag(v: Int) = (v ushr 1) xor -(v and 1)

    private fun zigzag(v: Long) = (v shl 1) xor (v shr 63)
    private fun unzigzag(v: Long) = (v ushr 1) xor -(v and 1)

    private fun OutputStream.varint(value: Int) = varlong(value.toLong() and 0xffffffffL)

    private fun OutputStream.varlong(value: Long) {
        var v = value
        while (v and 0x7fL.inv() != 0L) {
            write((v and 0x7f or 0x80).toInt())
            v = v ushr 7
        }
        write(v.toInt())
    }

    private fun InputStream.varint(): Int = varlong().toInt()

    private fun InputStream.varlong(): Long {
        var result = 0L
        var shift = 0
        while (true) {
            val b = read()
            if (b < 0) throw IOException("Unexpected end of file")
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }
}
