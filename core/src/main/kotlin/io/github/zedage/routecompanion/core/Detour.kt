package io.github.zedage.routecompanion.core

import io.github.zedage.routecompanion.core.ReachablePlace.Companion.DETOUR_WEIGHT
import java.io.File

/**
 * The way from the route to a place and back. It leaves the route at [leaveM], or starts at the rider if [fromRider].
 * [back] reaches the route at [rejoinM], null if there is no way back.
 */
class Detour(
    val place: Place, val leaveM: Double, val fromRider: Boolean, val there: Track, val back: Track?, val rejoinM: Double,
    /** Air distance from the end of the road to the place. */
    val snapM: Double,
) {
    companion object {
        /** So much of the route may be left out at most to come back to it further on. */
        const val MAX_MISSED_M = 5_000.0
        private const val MARGIN_M = 8_000.0

        /**
         * [leaveM] is the exit from the list, [detourM] its detour. [rider] is given if the rider is not on the route before
         * the exit any more: then the way starts there. Null if there is no way.
         */
        fun plan(regions: List<File>, track: Track, place: Place, leaveM: Double, detourM: Double, rider: LatLon? = null): Detour? {
            val center = LatLon(place.lat, place.lon)
            val radius = maxOf(detourM, rider?.let { distanceM(it, center) } ?: 0.0) + MARGIN_M
            val graph = RegionPackage.readRoads(regions.map { File(it, RegionPackage.ROADS) }, Track(null, listOf(center)), radius)
            return DetourPlanner(graph).plan(track, place, leaveM, rider)
        }
    }
}

/** Finds the ways of a [Detour] in the roads around the place. */
class DetourPlanner(private val graph: RoadGraph) {
    /** Where a way may start or end: a junction or a point on an edge. [cost] in metres is added to the length of the way. */
    private class End(val node: Int, val edge: Int, val offsetM: Double, val cost: Double, val routeM: Double)

    private class Way(val points: List<LatLon>, val start: End, val end: End)

    fun plan(track: Track, place: Place, leaveM: Double, rider: LatLon? = null): Detour? {
        val access = graph.access(place.lat, place.lon)
        val visits = visits(track, leaveM - 1000, leaveM + Detour.MAX_MISSED_M + 1000)
        val doors = access.map { End(-1, it.edge, it.offsetM, it.distanceM, 0.0) }

        val there = if (rider != null) {
            val near = graph.near(rider.lat, rider.lon, MAX_RIDER_M)
            val nearest = near.firstOrNull() ?: return null
            find(near.filter { it.distanceM <= nearest.distanceM + 5 }.map { End(-1, it.edge, it.offsetM, 0.0, leaveM) }, doors)
        } else {
            // The same rating as in the list, so that both choose the same exit
            val exits = visits.filter { it.routeM in leaveM - EXIT_M..leaveM + EXIT_M }
            find(exits.map { End(it.node, -1, 0.0, (it.routeM - leaveM + EXIT_M) / DETOUR_WEIGHT, it.routeM) }, doors)
        } ?: return null

        val left = there.start.routeM
        // Further on is better, but the riders have chosen their route: leaving out some of it must save more than a little
        val ahead = visits.filter { it.routeM in left..left + Detour.MAX_MISSED_M }
            .map { End(it.node, -1, 0.0, -ROUTE_VALUE * (it.routeM - left), it.routeM) }
        val back = find(doors, ahead)
        return Detour(
            place, left, rider != null, Track(null, there.points), back?.let { Track(null, it.points) }, back?.end?.routeM ?: left,
            there.end.cost,
        )
    }

    /** The junctions of the route between two route metres. */
    private fun visits(track: Track, fromM: Double, toM: Double): List<NodeVisit> {
        val first = track.distances.indexOfLast { it <= fromM }.coerceAtLeast(0)
        val last = track.distances.indexOfFirst { it >= toM }.let { if (it < 0) track.points.lastIndex else it }
        val part = Track(null, track.points.subList(first, last + 1))
        return MapMatcher(graph).match(part).visits.map { NodeVisit(it.node, it.routeM + track.distances[first]) }
    }

    /** Dijkstra from all [starts] to the cheapest of the [ends]. */
    private fun find(starts: List<End>, ends: List<End>): Way? {
        val cost = DoubleArray(graph.nodeCount) { Double.MAX_VALUE }
        // How a junction was reached: the edge, or if it is a start or beside one, which
        val via = IntArray(graph.nodeCount) { -1 }
        val startOf = arrayOfNulls<End>(graph.nodeCount)
        val queue = NodeQueue()
        fun reach(node: Int, value: Double, edge: Int, start: End?) {
            if (value >= cost[node]) return
            cost[node] = value
            via[node] = edge
            startOf[node] = start
            queue.push(value, node)
        }
        for (s in starts) {
            if (s.node >= 0) {
                reach(s.node, s.cost, -1, s)
            } else {
                if (graph.allows(s.edge, true)) reach(graph.to[s.edge], s.cost + graph.lengthM[s.edge] - s.offsetM, s.edge, s)
                if (graph.allows(s.edge, false)) reach(graph.from[s.edge], s.cost + s.offsetM, s.edge, s)
            }
        }
        while (queue.pop()) {
            val n = queue.node
            if (queue.cost > cost[n]) continue
            val at = queue.cost
            for (k in graph.adjacentStart[n] until graph.adjacentStart[n + 1]) {
                val e = graph.adjacent[k]
                if (graph.from[e] == n && graph.allows(e, true)) reach(graph.to[e], at + graph.lengthM[e], e, null)
                if (graph.to[e] == n && graph.allows(e, false)) reach(graph.from[e], at + graph.lengthM[e], e, null)
            }
        }

        var best = Double.MAX_VALUE
        var result: (() -> Way)? = null
        fun offer(value: Double, way: () -> Way) {
            if (value >= best) return
            best = value
            result = way
        }
        for (end in ends) {
            if (end.node >= 0) {
                if (cost[end.node] < Double.MAX_VALUE) offer(cost[end.node] + end.cost) { trace(end.node, via, startOf, emptyList(), end) }
                continue
            }
            val e = end.edge
            val length = graph.lengthM[e].toDouble()
            val from = graph.from[e]
            val to = graph.to[e]
            if (graph.allows(e, true) && cost[from] < Double.MAX_VALUE) {
                offer(cost[from] + end.offsetM + end.cost) { trace(from, via, startOf, graph.shape(e, 0.0, end.offsetM), end) }
            }
            if (graph.allows(e, false) && cost[to] < Double.MAX_VALUE) {
                offer(cost[to] + length - end.offsetM + end.cost) { trace(to, via, startOf, graph.shape(e, length, end.offsetM), end) }
            }
            for (s in starts) if (s.edge == e && graph.allows(e, end.offsetM >= s.offsetM)) {
                offer(s.cost + kotlin.math.abs(end.offsetM - s.offsetM) + end.cost) { Way(graph.shape(e, s.offsetM, end.offsetM), s, end) }
            }
        }
        return result?.invoke()
    }

    /** Collects the shapes backwards from a junction to the start. */
    private fun trace(last: Int, via: IntArray, startOf: Array<End?>, tail: List<LatLon>, end: End): Way {
        val pieces = arrayListOf(tail)
        var n = last
        while (startOf[n] == null) {
            val e = via[n]
            val length = graph.lengthM[e].toDouble()
            val forward = graph.to[e] == n && (graph.from[e] != n)
            pieces.add(if (forward) graph.shape(e, 0.0, length) else graph.shape(e, length, 0.0))
            n = if (forward) graph.from[e] else graph.to[e]
        }
        val start = startOf[n]!!
        if (start.edge >= 0) {
            val e = start.edge
            // A loop has the same junction at both ends: then the nearer end that may be reached
            val forward = graph.to[e] == n && (graph.from[e] != n || graph.allows(e, true))
            pieces.add(graph.shape(e, start.offsetM, if (forward) graph.lengthM[e].toDouble() else 0.0))
        }
        val points = ArrayList<LatLon>()
        for (piece in pieces.asReversed()) for (p in piece) if (points.lastOrNull() != p) points.add(p)
        return Way(points, start, end)
    }

    private companion object {
        const val MAX_RIDER_M = 200.0
        const val EXIT_M = 500.0
        const val ROUTE_VALUE = 0.9
    }
}

/** Follows the rider on a [Detour]: first to the place, then back until the route is reached. [routeM] is the position at the start. */
class DetourRide(val detour: Detour, visited: Boolean = false, routeM: Double = detour.leaveM) {
    var visited = visited
        private set

    /** The detour is over: back on the route, or arrived where no way leads back. */
    var isDone = false
        private set

    /** To the place, then to the route. Before the exit it includes the way on the route. */
    var remainingM = when {
        visited -> detour.back?.lengthM ?: 0.0
        detour.fromRider -> detour.there.lengthM + detour.snapM
        else -> maxOf(0.0, detour.leaveM - routeM) + detour.there.lengthM + detour.snapM
    }
        private set
    private val there = RouteProgress(detour.there)
    private val back = detour.back?.let(::RouteProgress)

    /** The rider is on the way there or back. */
    val isOnWay get() = if (visited) back?.onRoute == true else there.onRoute

    /** [routeM] and [onRoute] are the position on the route itself. */
    fun update(at: LatLon, timeMs: Long, bearing: Double?, routeM: Double, onRoute: Boolean) {
        if (isDone) return
        if (!visited) {
            val toExit = detour.leaveM - routeM
            // The route may cross the detour somewhere: far before the exit only the route counts
            if (!detour.fromRider && onRoute && toExit > NEAR_EXIT_M) {
                remainingM = toExit + detour.there.lengthM + detour.snapM
                return
            }
            there.update(at.lat, at.lon, timeMs, bearing)
            if (there.onRoute) remainingM = detour.there.lengthM - there.positionM + detour.snapM
            val road = there.onRoute && detour.there.lengthM - there.positionM <= ARRIVED_ROAD_M
            if (!road && distanceM(at, LatLon(detour.place.lat, detour.place.lon)) > ARRIVED_M) return
            visited = true
            remainingM = detour.back?.lengthM ?: 0.0
            isDone = back == null
            return
        }
        val track = detour.back ?: return
        val progress = back ?: return
        progress.update(at.lat, at.lon, timeMs, bearing)
        if (progress.onRoute) remainingM = track.lengthM - progress.positionM
        // Also if the rider found another way back
        isDone = progress.onRoute && remainingM <= REJOINED_M || onRoute && routeM > detour.rejoinM + PAST_M
    }

    private companion object {
        const val NEAR_EXIT_M = 300.0
        const val ARRIVED_ROAD_M = 30.0
        const val ARRIVED_M = 40.0
        const val REJOINED_M = 30.0
        const val PAST_M = 150.0
    }
}
