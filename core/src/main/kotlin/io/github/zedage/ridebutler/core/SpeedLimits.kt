package io.github.zedage.ridebutler.core

import java.io.File

/**
 * The speed limit where the rider is. All roads near are compared, also those without a known limit: otherwise the limit of the
 * road beside would be shown there.
 */
class SpeedLimits(private val edges: List<RoadEdge>, private val center: LatLon) {
    private val graph = RoadGraph(edges)

    /** False when it is time to load the roads further on. */
    fun covers(at: LatLon) = distanceM(center, at) < RADIUS_M - SPARE_M

    /** In km/h, null if not known or not clear. [last] is the limit shown until now, which stays while two roads are equally near. */
    fun at(at: LatLon, bearing: Double, last: Int?): Int? {
        val candidates = graph.near(at.lat, at.lon, MAX_BESIDE_M).mapNotNull { p ->
            val line = graph.shape(p.edge, maxOf(0.0, p.offsetM - 5), minOf(graph.lengthM[p.edge].toDouble(), p.offsetM + 5))
            if (line.size < 2) return@mapNotNull null
            val direction = bearing(line.first(), line.last())
            if (lineAngle(direction, bearing) > MAX_ANGLE) return@mapNotNull null
            val isForward = (bearing - direction).mod(360.0).let { it < 90 || it > 270 }
            if (!graph.allows(p.edge, isForward)) return@mapNotNull null
            p.distanceM to edges[p.edge].limit.let { if (isForward) it.forward else it.backward }
        }
        val nearest = candidates.minOfOrNull { it.first } ?: return null
        val limits = candidates.filter { it.first <= nearest + SAME_M }.map { it.second }.distinct()
        return when {
            limits.size == 1 -> limits[0]
            last != null && last in limits -> last
            else -> 0
        }.takeIf { it > 0 }
    }

    companion object {
        private const val RADIUS_M = 3_000.0
        private const val SPARE_M = 1_000.0
        private const val MAX_BESIDE_M = 25.0
        private const val MAX_ANGLE = 35.0

        /** GPS cannot tell which of two roads so near to each other it is. */
        private const val SAME_M = 6.0

        fun load(regions: List<File>, at: LatLon) = SpeedLimits(RegionPackage.readLimits(regions, at, RADIUS_M), at)
    }
}
