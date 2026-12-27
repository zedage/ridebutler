package io.github.zedage.routecompanion.core

import java.io.File

/** The result for a track: all places on the way, and the parts of the track without a known road. */
class RoutePlaces(val track: Track, val places: List<ReachablePlace>, val gaps: List<Gap>) {
    companion object {
        const val MAX_DETOUR_M = 20_000.0

        fun compute(region: File, track: Track): RoutePlaces {
            val graph = RegionPackage.readRoads(File(region, RegionPackage.ROADS), track, MAX_DETOUR_M)
            val places = RegionPackage.readPlaces(File(region, RegionPackage.PLACES), track, MAX_DETOUR_M)
            val matched = MapMatcher(graph).match(track)
            return RoutePlaces(track, DetourSearch(graph, MAX_DETOUR_M).run(matched, places), matched.gaps)
        }
    }
}
