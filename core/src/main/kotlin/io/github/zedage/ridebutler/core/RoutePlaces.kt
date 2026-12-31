package io.github.zedage.ridebutler.core

import io.github.zedage.ridebutler.core.ReachablePlace.Companion.DETOUR_WEIGHT
import java.io.File

/** A part of the route between two route metres. */
class Section(val fromM: Double, val toM: Double) {
    companion object {
        /** The roads at both ends are matched less reliably. */
        private const val END_M = 1_000.0

        /** The position can jump back a little. */
        private const val SPARE_M = 1_000.0

        /**
         * What has to be calculated to show [aheadM] metres from [positionM] on, with some reserve for riding on. An exit
         * within [corridorM] can only be beaten by one that is at most [DETOUR_WEIGHT] times the corridor further on. And a
         * passed place is recognised by an earlier exit, see [behind].
         */
        fun ahead(track: Track, positionM: Double, aheadM: Double, corridorM: Double): Section {
            val toM = positionM + aheadM * 1.25 + DETOUR_WEIGHT * corridorM + END_M
            val isWhole = aheadM >= track.lengthM
            return Section(if (isWhole) 0.0 else maxOf(0.0, positionM - behind(corridorM) - SPARE_M), if (isWhole) track.lengthM else minOf(track.lengthM, toM))
        }

        /** So far back can be the exit that shows that a later one within the corridor is only turning round. */
        internal fun behind(corridorM: Double) = corridorM / DetourSearch.TURNING_BACK + END_M

        internal fun reach(endM: Double, positionM: Double, corridorM: Double) = endM - END_M - DETOUR_WEIGHT * corridorM - positionM
    }
}

/**
 * The result for a [section] of a track: all places on the way, and the [gaps] without a known road. All route metres count
 * from the start of the [track]. [missing] are the parts of the whole track that no region has.
 * [isWithoutShops]: see [RegionPackage.isWithoutShops].
 */
class RoutePlaces(
    val track: Track, val places: List<ReachablePlace>, val gaps: List<Gap>, val missing: List<Gap>, val section: Section,
    val isWithoutShops: Boolean = false,
) {
    /** All known parts of the track without a road, each metre counted once. */
    val unknownM: Double = run {
        var sum = 0.0
        var end = 0.0
        for (g in (gaps + missing).sortedBy { it.fromM }) {
            sum += maxOf(0.0, g.toM - maxOf(end, g.fromM))
            end = maxOf(end, g.toM)
        }
        sum
    }

    /**
     * How far ahead of the position the places are completely known, infinite up to the end of the route. Null if nothing is
     * known there: this must not look like "no fuel ahead".
     */
    fun reachM(positionM: Double, corridorM: Double): Double? = when {
        section.fromM > 0 && positionM < section.fromM + Section.behind(corridorM) -> null
        section.toM >= track.lengthM -> Double.POSITIVE_INFINITY
        else -> Section.reach(section.toM, positionM, corridorM).takeIf { it > 0 }
    }

    companion object {
        /** A region that the track only passes further away must not look as if something were missing. */
        private const val NEAR_M = 1_000.0

        /** The largest corridor. */
        const val MAX_DETOUR_M = 20_000.0

        /**
         * [regions] are the folders of all known regions. A detour may lead into a region that the track does not touch.
         * Only the roads around the [section] are loaded.
         */
        fun compute(regions: List<File>, track: Track, section: Section = Section(0.0, track.lengthM)): RoutePlaces {
            val roads = regions.map { File(it, RegionPackage.ROADS) }
            val part = track.part(section.fromM, section.toM)
            val graph = RegionPackage.readRoads(roads, part.track, MAX_DETOUR_M)
            val places = regions.flatMap { RegionPackage.readPlaces(File(it, RegionPackage.PLACES), part.track, MAX_DETOUR_M) }
            val matched = MapMatcher(graph).match(part.track).shifted(part.startM)
            return RoutePlaces(
                track, DetourSearch(graph, MAX_DETOUR_M).run(matched, distinctPlaces(places)), matched.gaps,
                RegionPackage.missing(roads, track), section,
                regions.any { RegionPackage.isWithoutShops(File(it, RegionPackage.PLACES), part.track, NEAR_M) },
            )
        }
    }
}
