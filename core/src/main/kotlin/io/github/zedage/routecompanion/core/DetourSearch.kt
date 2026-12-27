package io.github.zedage.routecompanion.core

import io.github.zedage.routecompanion.core.ReachablePlace.Companion.DETOUR_WEIGHT

/**
 * Road distance from the route to every place, in one search that starts from the whole route.
 *
 * The route is searched in pieces from its end to its start. A piece continues at a junction only if leaving the route
 * there is better than every later exit found so far (see [ReachablePlace.nextExit]). So each place collects its useful
 * exits, and still has another one when the rider is already past the best one. Turning round does not count as an exit.
 */
class DetourSearch(private val graph: RoadGraph, private val maxDetourM: Double = 20_000.0) {
    /** A place at an edge. [snapM] is the air distance from the road to the place. */
    private class Access(val place: Int, val edge: Int, val offsetM: Double, val snapM: Double)

    fun run(route: MatchedRoute, places: List<Place>): List<ReachablePlace> {
        val accesses = places.indices.flatMap { access(it, places[it]) }
        val byEdge = accesses.groupBy { it.edge }
        val toPlace = Array(places.size) { ArrayList<Exit>() }
        val pieceOf = IntArray(places.size) { -1 }
        val best = DoubleArray(places.size) { Double.MAX_VALUE }

        fun offer(piece: Int, a: Access, routeM: Double, detourM: Double) {
            val rating = routeM + DETOUR_WEIGHT * detourM
            if (detourM > maxDetourM || rating >= best[a.place]) return
            best[a.place] = rating
            if (pieceOf[a.place] == piece) toPlace[a.place].removeLast()
            pieceOf[a.place] = piece
            toPlace[a.place].add(Exit(routeM, detourM))
        }

        val visits = route.visits.groupBy { (it.routeM / PIECE_M).toInt() }
        val rides = route.rides.filter { it.edge in byEdge }.groupBy { (it.fromRouteM / PIECE_M).toInt() }
        val rating = DoubleArray(graph.nodeCount) { Double.MAX_VALUE }
        val queue = NodeQueue()
        val lastPiece = maxOf(visits.keys.maxOrNull() ?: -1, rides.keys.maxOrNull() ?: -1)
        for (piece in lastPiece downTo 0) {
            for (ride in rides[piece].orEmpty()) for (a in byEdge.getValue(ride.edge)) {
                // The place is on the route itself
                val length = ride.toOffsetM - ride.fromOffsetM
                if (length == 0.0) continue // standing still, passes nothing
                val part = (a.offsetM - ride.fromOffsetM) / length
                if (part in 0.0..1.0) offer(piece, a, ride.fromRouteM + part * (ride.toRouteM - ride.fromRouteM), a.snapM)
            }
            queue.clear()
            for (v in visits[piece].orEmpty()) {
                if (v.routeM < rating[v.node]) {
                    rating[v.node] = v.routeM
                    queue.push(v.routeM, v.node, v.routeM.toFloat())
                }
            }
            while (queue.pop()) {
                val n = queue.node
                val cost = queue.cost
                if (cost > rating[n]) continue
                val exitM = queue.tag
                val d = (cost - exitM) / DETOUR_WEIGHT
                for (k in graph.adjacentStart[n] until graph.adjacentStart[n + 1]) {
                    val e = graph.adjacent[k]
                    val length = graph.lengthM[e].toDouble()
                    if (graph.from[e] == n && graph.allows(e, true)) {
                        byEdge[e]?.forEach { offer(piece, it, exitM.toDouble(), d + it.offsetM + it.snapM) }
                        relax(graph.to[e], d + length, exitM, rating, queue)
                    }
                    if (graph.to[e] == n && graph.allows(e, false)) {
                        byEdge[e]?.forEach { offer(piece, it, exitM.toDouble(), d + length - it.offsetM + it.snapM) }
                        relax(graph.from[e], d + length, exitM, rating, queue)
                    }
                }
            }
        }

        val back = wayBack(route, accesses, byEdge, places.size)
        return places.indices.filter { toPlace[it].isNotEmpty() }
            .map { ReachablePlace(places[it], withoutTurningBack(toPlace[it].asReversed()), back[it].takeIf { d -> d != Double.MAX_VALUE }) }
    }

    /**
     * Leaves out the exits after a passed place where the way there only is turning round and riding back: each kilometre
     * further on the route makes the detour a kilometre longer. Otherwise a passed fuel station would seem to lie ahead.
     */
    private fun withoutTurningBack(exits: List<Exit>): List<Exit> = exits.filterIndexed { i, exit ->
        (0 until i).none { j ->
            val further = exit.routeM - exits[j].routeM
            further > 100 && exit.detourM - exits[j].detourM >= 0.9 * further
        }
    }

    private fun relax(node: Int, d: Double, exitM: Float, rating: DoubleArray, queue: NodeQueue) {
        val cost = exitM + DETOUR_WEIGHT * d
        if (d > maxDetourM || cost >= rating[node]) return
        rating[node] = cost
        queue.push(cost, node, exitM)
    }

    /** Distance from each place back to any point of the route: the same search against the riding direction. */
    private fun wayBack(route: MatchedRoute, accesses: List<Access>, byEdge: Map<Int, List<Access>>, count: Int): DoubleArray {
        val result = DoubleArray(count) { Double.MAX_VALUE }
        val dist = DoubleArray(graph.nodeCount) { Double.MAX_VALUE }
        val queue = NodeQueue()
        for (v in route.visits) if (dist[v.node] != 0.0) {
            dist[v.node] = 0.0
            queue.push(0.0, v.node)
        }
        while (queue.pop()) {
            val n = queue.node
            val d = queue.cost
            if (d > dist[n]) continue
            for (k in graph.adjacentStart[n] until graph.adjacentStart[n + 1]) {
                val e = graph.adjacent[k]
                for (forward in booleanArrayOf(true, false)) {
                    if ((if (forward) graph.to[e] else graph.from[e]) != n || !graph.allows(e, forward)) continue
                    val m = if (forward) graph.from[e] else graph.to[e]
                    val next = d + graph.lengthM[e]
                    if (next < dist[m] && next <= maxDetourM * 1.5) {
                        dist[m] = next
                        queue.push(next, m)
                    }
                }
            }
        }
        for (a in accesses) {
            if (graph.allows(a.edge, true)) {
                result[a.place] = minOf(result[a.place], dist[graph.to[a.edge]] + graph.lengthM[a.edge] - a.offsetM + a.snapM)
            }
            if (graph.allows(a.edge, false)) result[a.place] = minOf(result[a.place], dist[graph.from[a.edge]] + a.offsetM + a.snapM)
        }
        for (ride in route.rides) byEdge[ride.edge]?.forEach {
            val lo = minOf(ride.fromOffsetM, ride.toOffsetM)
            val hi = maxOf(ride.fromOffsetM, ride.toOffsetM)
            if (it.offsetM in lo..hi) result[it.place] = minOf(result[it.place], it.snapM)
        }
        return result
    }

    /** The nearest road, and others that are practically as near, such as both sides of a junction. */
    private fun access(index: Int, place: Place): List<Access> {
        val near = graph.near(place.lat, place.lon, MAX_SNAP_M).filter { !graph.isNoAccess(it.edge) }
        val nearest = near.firstOrNull() ?: return emptyList()
        return near.takeWhile { it.distanceM <= nearest.distanceM + SNAP_TOLERANCE_M }
            .map { Access(index, it.edge, it.offsetM, it.distanceM) }
    }

    private companion object {
        const val PIECE_M = 1000.0
        const val MAX_SNAP_M = 200.0
        const val SNAP_TOLERANCE_M = 5.0
    }
}
