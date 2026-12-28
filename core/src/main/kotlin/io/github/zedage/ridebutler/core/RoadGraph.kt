package io.github.zedage.ridebutler.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor

/** Speed limits in km/h in both directions of a road, 0 if not known. */
data class Limit(val forward: Int, val backward: Int) {
    companion object {
        val UNKNOWN = Limit(0, 0)
    }
}

/** One piece of road between two junctions. The shape includes both ends. Junctions have the same number in all regions. */
class RoadEdge(val from: Long, val to: Long, val flags: Int, val lats: IntArray, val lons: IntArray, val limit: Limit = Limit.UNKNOWN) {
    companion object {
        /** May be ridden from [from] to [to]. */
        const val FORWARD = 1

        /** May be ridden from [to] to [from]. */
        const val BACKWARD = 2

        /** Motorway or its ramps: a place beside it cannot be entered from here. */
        const val NO_ACCESS = 4
    }
}

/** A point on an edge: air distance to it and its position measured from the start of the edge. */
class EdgePoint(val edge: Int, val offsetM: Double, val distanceM: Double)

/** Road network in flat arrays, so that large areas fit into the memory of a phone. */
class RoadGraph(edges: List<RoadEdge>) {
    val edgeCount = edges.size
    val nodeCount: Int
    val from = IntArray(edgeCount)
    val to = IntArray(edgeCount)
    val flags = ByteArray(edgeCount)
    val lengthM = FloatArray(edgeCount)
    private val shapeStart = IntArray(edgeCount + 1)
    private val lats: IntArray
    private val lons: IntArray

    /** Edges at a node: [adjacent] from [adjacentStart] of the node up to that of the next one. */
    val adjacentStart: IntArray
    val adjacent: IntArray

    private val cellKeys: LongArray
    private val cellEdges: IntArray

    init {
        val ids = HashMap<Long, Int>(edges.size * 2)
        val shapeSize = edges.sumOf { it.lats.size }
        lats = IntArray(shapeSize)
        lons = IntArray(shapeSize)
        var s = 0
        edges.forEachIndexed { e, edge ->
            from[e] = ids.getOrPut(edge.from) { ids.size }
            to[e] = ids.getOrPut(edge.to) { ids.size }
            flags[e] = edge.flags.toByte()
            shapeStart[e] = s
            var len = 0.0
            for (i in edge.lats.indices) {
                lats[s] = edge.lats[i]
                lons[s] = edge.lons[i]
                if (i > 0) len += distanceM(lats[s - 1] / E7, lons[s - 1] / E7, lats[s] / E7, lons[s] / E7)
                s++
            }
            lengthM[e] = len.toFloat()
        }
        shapeStart[edgeCount] = s
        nodeCount = ids.size

        adjacentStart = IntArray(nodeCount + 1)
        for (e in 0 until edgeCount) {
            adjacentStart[from[e] + 1]++
            if (from[e] != to[e]) adjacentStart[to[e] + 1]++
        }
        for (n in 0 until nodeCount) adjacentStart[n + 1] += adjacentStart[n]
        val next = adjacentStart.copyOf()
        adjacent = IntArray(adjacentStart[nodeCount])
        for (e in 0 until edgeCount) {
            adjacent[next[from[e]]++] = e
            if (from[e] != to[e]) adjacent[next[to[e]]++] = e
        }

        // Search grid: one long per (cell, edge), sorted. Cell in the upper, edge in the lower bits.
        var entries = LongArray(edgeCount * 2)
        var n = 0
        for (e in 0 until edgeCount) {
            var last = -1L
            for (i in shapeStart[e] until maxOf(shapeStart[e] + 1, shapeStart[e + 1] - 1)) {
                val j = minOf(i + 1, shapeStart[e + 1] - 1)
                val y0 = cell(minOf(lats[i], lats[j]) / E7)
                val y1 = cell(maxOf(lats[i], lats[j]) / E7)
                val x0 = cell(minOf(lons[i], lons[j]) / E7)
                val x1 = cell(maxOf(lons[i], lons[j]) / E7)
                for (y in y0..y1) for (x in x0..x1) {
                    val key = (cellKey(y, x) shl EDGE_BITS) or e.toLong()
                    if (key == last) continue
                    last = key
                    if (n == entries.size) entries = entries.copyOf(n * 2 + 16)
                    entries[n++] = key
                }
            }
        }
        entries = entries.copyOf(n)
        entries.sort()
        cellKeys = LongArray(n) { entries[it] ushr EDGE_BITS }
        cellEdges = IntArray(n) { (entries[it] and EDGE_MASK).toInt() }
    }

    fun allows(edge: Int, forward: Boolean) =
        flags[edge].toInt() and (if (forward) RoadEdge.FORWARD else RoadEdge.BACKWARD) != 0

    fun isNoAccess(edge: Int) = flags[edge].toInt() and RoadEdge.NO_ACCESS != 0

    /** All edges within [radiusM] of a point, nearest first. */
    fun near(lat: Double, lon: Double, radiusM: Double): List<EdgePoint> {
        val dLat = radiusM / METERS_PER_DEGREE
        val dLon = dLat / cos(lat * PI / 180)
        val seen = HashSet<Int>()
        val result = ArrayList<EdgePoint>()
        for (y in cell(lat - dLat)..cell(lat + dLat)) for (x in cell(lon - dLon)..cell(lon + dLon)) {
            val key = cellKey(y, x)
            var i = lowerBound(key)
            while (i < cellKeys.size && cellKeys[i] == key) {
                val e = cellEdges[i++]
                if (!seen.add(e)) continue
                val p = project(lat, lon, lats, lons, shapeStart[e], shapeStart[e + 1])
                if (p.distanceM <= radiusM) result.add(EdgePoint(e, p.offsetM.coerceAtMost(lengthM[e].toDouble()), p.distanceM))
            }
        }
        result.sortBy { it.distanceM }
        return result
    }

    /** Where a place is entered: the nearest road, and others that are practically as near, such as both sides of a junction. */
    fun access(lat: Double, lon: Double): List<EdgePoint> {
        val near = near(lat, lon, MAX_SNAP_M).filter { !isNoAccess(it.edge) }
        val nearest = near.firstOrNull() ?: return emptyList()
        return near.takeWhile { it.distanceM <= nearest.distanceM + SNAP_TOLERANCE_M }
    }

    /** Where a rider starts: like [access], but also from a motorway. Empty if no road is near. */
    fun start(at: LatLon): List<EdgePoint> {
        val near = near(at.lat, at.lon, MAX_SNAP_M)
        val nearest = near.firstOrNull() ?: return emptyList()
        return near.takeWhile { it.distanceM <= nearest.distanceM + SNAP_TOLERANCE_M }
    }

    /** The line of an edge between two positions on it, backwards if [toM] is before [fromM]. */
    fun shape(edge: Int, fromM: Double, toM: Double): List<LatLon> {
        if (fromM > toM) return shape(edge, toM, fromM).asReversed()
        val result = ArrayList<LatLon>()
        var m = 0.0
        for (i in shapeStart[edge] until shapeStart[edge + 1] - 1) {
            val a = LatLon(lats[i] / E7, lons[i] / E7)
            val b = LatLon(lats[i + 1] / E7, lons[i + 1] / E7)
            val length = distanceM(a, b)
            fun at(x: Double) = ((x - m) / length).let { t -> LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t) }
            if (length > 0) {
                if (result.isEmpty() && fromM <= m + length) result.add(at(fromM))
                if (result.isNotEmpty()) {
                    if (toM <= m + length) return result.apply { add(at(toM)) }
                    result.add(b)
                }
            }
            m += length
        }
        // Lengths are rounded: the end may be some millimetres short
        val end = shapeStart[edge + 1] - 1
        return result.apply { add(LatLon(lats[end] / E7, lons[end] / E7)) }
    }

    private fun lowerBound(key: Long): Int {
        var lo = 0
        var hi = cellKeys.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cellKeys[mid] < key) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private companion object {
        const val MAX_SNAP_M = 200.0
        const val SNAP_TOLERANCE_M = 5.0
        const val CELLS_PER_DEGREE = 500 // about 220 m north-south

        // A cell key needs 35 bits, so 28 are left for the edge: room for 268 million
        const val EDGE_BITS = 28
        const val EDGE_MASK = (1L shl EDGE_BITS) - 1

        fun cell(degrees: Double) = floor((degrees + 180) * CELLS_PER_DEGREE).toInt()
        fun cellKey(y: Int, x: Int) = y.toLong() * 360 * CELLS_PER_DEGREE + x
    }
}
