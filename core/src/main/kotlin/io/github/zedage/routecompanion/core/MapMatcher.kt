package io.github.zedage.routecompanion.core

import kotlin.math.abs

/** The track passes a junction at this distance from its start. */
class NodeVisit(val node: Int, val routeM: Double)

/** The track follows an edge between two positions on it (from > to when ridden backward). */
class EdgeRide(val edge: Int, val fromOffsetM: Double, val toOffsetM: Double, val fromRouteM: Double, val toRouteM: Double)

/** A part of the track without a matching road. */
class Gap(val fromM: Double, val toM: Double)

class MatchedRoute(val visits: List<NodeVisit>, val rides: List<EdgeRide>, val gaps: List<Gap>) {
    /** For a part of a route: route metres from the start of the whole one. */
    fun shifted(byM: Double) = if (byM == 0.0) this else MatchedRoute(
        visits.map { NodeVisit(it.node, it.routeM + byM) },
        rides.map { EdgeRide(it.edge, it.fromOffsetM, it.toOffsetM, it.fromRouteM + byM, it.toRouteM + byM) },
        gaps.map { Gap(it.fromM + byM, it.toM + byM) },
    )
}

/**
 * Finds the roads a track follows (hidden Markov model, Viterbi). A point alone is ambiguous below a bridge or beside a
 * motorway. The sequence is not: the ride from point to point on the road must be about as long as on the track.
 */
class MapMatcher(private val graph: RoadGraph) {
    /** Position on an edge in riding direction. [posM] counts from where the ride enters the edge. */
    private class State(val edge: Int, val forward: Boolean, val posM: Double, val emission: Double)

    private class Step(val obs: Int, val states: List<State>, val costs: DoubleArray, val back: IntArray)

    private val dist = FloatArray(graph.nodeCount) { Float.MAX_VALUE }
    private val via = IntArray(graph.nodeCount)
    private val touched = ArrayList<Int>()
    private val queue = NodeQueue()

    fun match(track: Track): MatchedRoute {
        val obs = thin(track)
        val visits = ArrayList<NodeVisit>()
        val rides = ArrayList<EdgeRide>()
        val gaps = ArrayList<Gap>()
        var chain = ArrayList<Step>()
        var matchedTo = 0.0

        fun finish() {
            if (chain.size >= 2) {
                val start = track.distances[chain.first().obs]
                if (start - matchedTo > MIN_GAP_M) gaps.add(Gap(matchedTo, start))
                emit(track, chain, visits, rides)
                matchedTo = track.distances[chain.last().obs]
            }
            chain = ArrayList()
        }

        var failures = 0
        var i = 0
        var firstFailure = 0
        while (i < obs.size) {
            val states = candidates(track.points[obs[i]])
            val last = chain.lastOrNull()
            if (last == null) {
                if (states.isNotEmpty()) chain.add(Step(obs[i], states, DoubleArray(states.size) { states[it].emission }, IntArray(states.size)))
                i++
                continue
            }
            val step = if (states.isEmpty()) null else advance(track, last, obs[i], states)
            if (step != null) {
                chain.add(step)
                failures = 0
                i++
                continue
            }
            if (failures++ == 0) firstFailure = i
            val away = track.distances[obs[i]] - track.distances[last.obs]
            if (failures > MAX_SKIPPED && away > MAX_JUMP_M || i == obs.size - 1) {
                // No connected road: start again with the first point that did not fit
                finish()
                failures = 0
                i = firstFailure + if (i == firstFailure) 1 else 0
                if (i <= firstFailure && candidates(track.points[obs[i]]).isEmpty()) i++
            } else {
                i++
            }
        }
        finish()
        if (track.lengthM - matchedTo > MIN_GAP_M) gaps.add(Gap(matchedTo, track.lengthM))
        return MatchedRoute(visits, rides, gaps)
    }

    /** Indexes of track points at least [MIN_SPACING_M] apart. Nothing is interpolated: a chord is not on the road. */
    private fun thin(track: Track): IntArray {
        val result = ArrayList<Int>()
        var last = -MIN_SPACING_M
        for (i in track.points.indices) {
            if (track.distances[i] - last >= MIN_SPACING_M || i == track.points.size - 1) {
                result.add(i)
                last = track.distances[i]
            }
        }
        return result.toIntArray()
    }

    private fun candidates(p: LatLon): List<State> {
        val result = ArrayList<State>()
        for (c in graph.near(p.lat, p.lon, SEARCH_RADIUS_M).take(MAX_EDGES)) {
            val z = c.distanceM / SIGMA_M
            val emission = z * z / 2
            if (graph.allows(c.edge, true)) result.add(State(c.edge, true, c.offsetM, emission))
            if (graph.allows(c.edge, false)) result.add(State(c.edge, false, graph.lengthM[c.edge] - c.offsetM, emission))
        }
        return result
    }

    private fun advance(track: Track, last: Step, obs: Int, states: List<State>): Step? {
        val trackM = track.distances[obs] - track.distances[last.obs]
        val costs = DoubleArray(states.size) { Double.MAX_VALUE }
        val back = IntArray(states.size) { -1 }
        val limit = trackM * 1.5 + 200
        for ((a, sa) in last.states.withIndex()) {
            if (last.costs[a] == Double.MAX_VALUE) continue
            search(endNode(sa), limit)
            for ((b, sb) in states.withIndex()) {
                var roadM = direct(sa, sb)
                var penalty = 0.0
                val node = dist[startNode(sb)]
                if (node != Float.MAX_VALUE) {
                    val around = graph.lengthM[sa.edge] - sa.posM + node + sb.posM
                    if (around < roadM) roadM = around
                }
                if (sa.edge == sb.edge && sa.forward != sb.forward) {
                    // Turned round, on the road or at the next junction. Rare, so noise must not look like it.
                    val turned = abs(sa.posM - (graph.lengthM[sa.edge] - sb.posM))
                    if (turned + TURN_PENALTY_M < roadM) roadM = turned
                    penalty = TURN_PENALTY_M / BETA_M
                }
                if (roadM > limit) continue
                val cost = last.costs[a] + abs(roadM - trackM) / BETA_M + penalty + sb.emission
                if (cost < costs[b]) {
                    costs[b] = cost
                    back[b] = a
                }
            }
        }
        return if (back.all { it < 0 }) null else Step(obs, states, costs, back)
    }

    /** Distance on the same edge without leaving it. A little backward is noise of the track. */
    private fun direct(a: State, b: State): Double {
        if (a.edge != b.edge || a.forward != b.forward) return Double.MAX_VALUE
        val d = b.posM - a.posM
        return if (d >= -NOISE_M) maxOf(0.0, d) else Double.MAX_VALUE
    }

    private fun startNode(s: State) = if (s.forward) graph.from[s.edge] else graph.to[s.edge]
    private fun endNode(s: State) = if (s.forward) graph.to[s.edge] else graph.from[s.edge]

    /** Fills [dist] and [via] with the ways from [source] up to [limitM]. */
    private fun search(source: Int, limitM: Double) {
        for (n in touched) dist[n] = Float.MAX_VALUE
        touched.clear()
        queue.clear()
        dist[source] = 0f
        via[source] = -1
        touched.add(source)
        queue.push(0.0, source)
        while (queue.pop()) {
            val n = queue.node
            if (queue.cost > dist[n]) continue
            for (k in graph.adjacentStart[n] until graph.adjacentStart[n + 1]) {
                val e = graph.adjacent[k]
                for (forward in DIRECTIONS) {
                    if ((if (forward) graph.from[e] else graph.to[e]) != n || !graph.allows(e, forward)) continue
                    val m = if (forward) graph.to[e] else graph.from[e]
                    val d = (queue.cost + graph.lengthM[e]).toFloat()
                    if (d > limitM || d >= dist[m]) continue
                    if (dist[m] == Float.MAX_VALUE) touched.add(m)
                    dist[m] = d
                    via[m] = if (forward) e else e.inv()
                    queue.push(d.toDouble(), m)
                }
            }
        }
    }

    /** Walks the cheapest chain and writes down junctions and edges with their distance on the track. */
    private fun emit(track: Track, chain: List<Step>, visits: MutableList<NodeVisit>, rides: MutableList<EdgeRide>) {
        val chosen = IntArray(chain.size)
        chosen[chain.size - 1] = chain.last().costs.indices.minBy { chain.last().costs[it] }
        for (i in chain.size - 1 downTo 1) chosen[i - 1] = chain[i].back[chosen[i]]
        for (i in 1 until chain.size) {
            val a = chain[i - 1].states[chosen[i - 1]]
            val b = chain[i].states[chosen[i]]
            val m0 = track.distances[chain[i - 1].obs]
            val m1 = track.distances[chain[i].obs]
            val lengthA = graph.lengthM[a.edge].toDouble()
            val lengthB = graph.lengthM[b.edge].toDouble()
            val direct = direct(a, b)
            search(endNode(a), (m1 - m0) * 1.5 + 200)
            val node = dist[startNode(b)]
            val around = if (node == Float.MAX_VALUE) Double.MAX_VALUE else lengthA - a.posM + node + b.posM
            val turned = if (a.edge == b.edge && a.forward != b.forward) abs(a.posM - (lengthB - b.posM)) else Double.MAX_VALUE
            if (direct <= around && direct != Double.MAX_VALUE || turned != Double.MAX_VALUE && turned + TURN_PENALTY_M < around) {
                rides.add(EdgeRide(a.edge, offset(a, a.posM), offset(b, b.posM), m0, m1))
                continue
            }
            val total = maxOf(around, 1e-6)
            fun at(m: Double) = m0 + (m1 - m0) * m / total
            var m = lengthA - a.posM
            rides.add(EdgeRide(a.edge, offset(a, a.posM), offset(a, lengthA), m0, at(m)))
            visits.add(NodeVisit(endNode(a), at(m)))
            val between = ArrayList<Int>()
            var n = startNode(b)
            while (via[n] != -1) {
                val v = via[n]
                between.add(v)
                n = if (v >= 0) graph.from[v] else graph.to[v.inv()]
            }
            for (v in between.asReversed()) {
                val e = if (v >= 0) v else v.inv()
                val len = graph.lengthM[e].toDouble()
                rides.add(EdgeRide(e, if (v >= 0) 0.0 else len, if (v >= 0) len else 0.0, at(m), at(m + len)))
                m += len
                visits.add(NodeVisit(if (v >= 0) graph.to[e] else graph.from[e], at(m)))
            }
            rides.add(EdgeRide(b.edge, offset(b, 0.0), offset(b, b.posM), at(m), m1))
        }
    }

    private fun offset(s: State, posM: Double) = if (s.forward) posM else graph.lengthM[s.edge] - posM

    private companion object {
        val DIRECTIONS = booleanArrayOf(true, false)
        const val MIN_SPACING_M = 25.0
        const val SEARCH_RADIUS_M = 40.0
        const val MAX_EDGES = 8
        const val SIGMA_M = 8.0
        const val BETA_M = 8.0
        const val NOISE_M = 15.0
        const val TURN_PENALTY_M = 80.0
        const val MAX_SKIPPED = 5
        const val MAX_JUMP_M = 400.0
        const val MIN_GAP_M = 200.0
    }
}
