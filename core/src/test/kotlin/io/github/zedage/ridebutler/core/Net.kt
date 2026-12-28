package io.github.zedage.ridebutler.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Small invented road networks. Positions in metres east (x) and north (y) of a point in the sea. */
class Net {
    private val nodes = LinkedHashMap<String, Pair<Double, Double>>()
    private val edges = ArrayList<RoadEdge>()

    fun node(name: String, x: Number, y: Number) = apply { nodes[name] = x.toDouble() to y.toDouble() }

    /** A road through the named nodes. */
    fun road(vararg names: String, oneway: Boolean = false, motorway: Boolean = false, limit: Limit = Limit.UNKNOWN) = apply {
        val flags = RoadEdge.FORWARD or (if (oneway) 0 else RoadEdge.BACKWARD) or (if (motorway) RoadEdge.NO_ACCESS else 0)
        for ((a, b) in names.toList().zipWithNext()) {
            val points = listOf(at(a), at(b))
            edges.add(
                RoadEdge(
                    nodes.keys.indexOf(a).toLong(), nodes.keys.indexOf(b).toLong(), flags,
                    IntArray(2) { Math.round(points[it].lat * E7).toInt() }, IntArray(2) { Math.round(points[it].lon * E7).toInt() }, limit,
                ),
            )
        }
    }

    fun at(name: String) = nodes.getValue(name).let { position(it.first, it.second) }
    fun graph() = RoadGraph(edges)
    fun edges(): List<RoadEdge> = edges

    fun fuel(name: String, x: Number, y: Number) = position(x.toDouble(), y.toDouble())
        .let { Place(Category.FUEL, "fuel", it.lat, it.lon, name, null, null) }

    /** A track along the named nodes with a point every [step] metres, shifted sideways like a real one. */
    fun track(vararg names: String, step: Double = 40.0, noise: Double = 3.0): Track {
        val points = ArrayList<LatLon>()
        var i = 0
        for ((a, b) in names.toList().zipWithNext()) {
            val (x0, y0) = nodes.getValue(a)
            val (x1, y1) = nodes.getValue(b)
            val n = (Math.hypot(x1 - x0, y1 - y0) / step).toInt().coerceAtLeast(1)
            for (k in 0 until n) {
                val shift = noise * sin(i++ / 5.0)
                points.add(position(x0 + (x1 - x0) * k / n + shift, y0 + (y1 - y0) * k / n + shift))
            }
        }
        points.add(at(names.last()))
        return Track("test", points)
    }

    fun search(track: Track, vararg places: Place): List<ReachablePlace> {
        val graph = graph()
        return DetourSearch(graph).run(MapMatcher(graph).match(track), places.toList())
    }

    companion object {
        fun position(x: Double, y: Double): LatLon {
            val lat = 40 + y / METERS_PER_DEGREE
            return LatLon(lat, -30 + x / (METERS_PER_DEGREE * cos(40 * PI / 180)))
        }
    }
}
