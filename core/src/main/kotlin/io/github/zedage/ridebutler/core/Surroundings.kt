package io.github.zedage.ridebutler.core

import java.io.File

/** What was found around a position, without any route. [isWithoutShops]: see [RegionPackage.isWithoutShops]. */
class Nearby(val at: LatLon, val limitM: Double, val state: State, private val places: List<UpcomingPlace>, val isWithoutShops: Boolean = false) {
    enum class State {
        KNOWN,

        /** No region has this position. */
        NO_MAP,

        /** No road near enough to start from. */
        NO_ROAD,
    }

    /** The nearest first, on the road, all [categories] together. */
    fun list(categories: Set<Category>) = places.filter { it.place.category in categories }
}

/**
 * The roads and places around a position. Stays in memory while the rider moves within it, so that new distances from another
 * position take one short search and no reading of files.
 */
class Surroundings(
    private val graph: RoadGraph, private val places: List<Place>, private val center: LatLon, private val radiusM: Double,
    private val isMapped: Boolean = true, private val isWithoutShops: Boolean = false,
) {
    private class Access(val place: Int, val offsetM: Double, val snapM: Double)

    private val byEdge = HashMap<Int, ArrayList<Access>>().also { map ->
        places.forEachIndexed { i, p -> for (a in graph.access(p.lat, p.lon)) map.getOrPut(a.edge) { ArrayList() }.add(Access(i, a.offsetM, a.distanceM)) }
    }

    /** Whether all roads for this search are loaded. */
    fun covers(at: LatLon, limitM: Double) = distanceM(center, at) + limitM <= radiusM

    /** The nearest point on a road where one can stop: a finger on the map does not hit it exactly. Null if none is within [MAX_PIN_M]. */
    fun onRoad(at: LatLon): LatLon? {
        val p = graph.near(at.lat, at.lon, MAX_PIN_M).firstOrNull { !graph.isNoAccess(it.edge) } ?: return null
        return graph.shape(p.edge, p.offsetM, p.offsetM).first()
    }

    /** Road distance from [at] to every place within [limitM], in all directions. Turning round at the start is allowed. */
    fun from(at: LatLon, limitM: Double): Nearby {
        if (!isMapped) return Nearby(at, limitM, Nearby.State.NO_MAP, emptyList())
        val starts = graph.start(at)
        if (starts.isEmpty()) return Nearby(at, limitM, Nearby.State.NO_ROAD, emptyList())
        val best = DoubleArray(places.size) { Double.MAX_VALUE }
        val dist = DoubleArray(graph.nodeCount) { Double.MAX_VALUE }
        val queue = NodeQueue()
        fun offer(a: Access, roadM: Double) {
            best[a.place] = minOf(best[a.place], roadM + a.snapM)
        }
        fun reach(node: Int, d: Double) {
            if (d > limitM || d >= dist[node]) return
            dist[node] = d
            queue.push(d, node)
        }
        for (s in starts) {
            for (a in byEdge[s.edge].orEmpty()) if (graph.allows(s.edge, a.offsetM >= s.offsetM)) offer(a, kotlin.math.abs(a.offsetM - s.offsetM))
            if (graph.allows(s.edge, true)) reach(graph.to[s.edge], graph.lengthM[s.edge] - s.offsetM)
            if (graph.allows(s.edge, false)) reach(graph.from[s.edge], s.offsetM)
        }
        while (queue.pop()) {
            val n = queue.node
            val d = queue.cost
            if (d > dist[n]) continue
            for (k in graph.adjacentStart[n] until graph.adjacentStart[n + 1]) {
                val e = graph.adjacent[k]
                val length = graph.lengthM[e].toDouble()
                if (graph.from[e] == n && graph.allows(e, true)) {
                    byEdge[e]?.forEach { offer(it, d + it.offsetM) }
                    reach(graph.to[e], d + length)
                }
                if (graph.to[e] == n && graph.allows(e, false)) {
                    byEdge[e]?.forEach { offer(it, d + length - it.offsetM) }
                    reach(graph.from[e], d + length)
                }
            }
        }
        val found = places.indices.filter { best[it] <= limitM }.sortedWith(compareBy({ best[it] }, { places[it].category })).map { UpcomingPlace(places[it], best[it], 0.0, null) }
        return Nearby(at, limitM, Nearby.State.KNOWN, found, isWithoutShops)
    }

    companion object {
        /** So far the rider can move before files are read again. */
        private const val SPARE_M = 3_000.0
        private const val MAX_PIN_M = 2_000.0

        fun load(regions: List<File>, at: LatLon, limitM: Double): Surroundings {
            val point = Track(null, listOf(at))
            val roads = regions.map { File(it, RegionPackage.ROADS) }
            val radius = limitM + SPARE_M
            val places = regions.flatMap { RegionPackage.readPlaces(File(it, RegionPackage.PLACES), point, radius) }
            return Surroundings(
                RegionPackage.readRoads(roads, point, radius), distinctPlaces(places), at, radius, RegionPackage.missing(roads, point).isEmpty(),
                regions.any { RegionPackage.isWithoutShops(File(it, RegionPackage.PLACES), point, limitM) },
            )
        }
    }
}
