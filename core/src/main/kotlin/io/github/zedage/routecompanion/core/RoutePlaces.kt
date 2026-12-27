package io.github.zedage.routecompanion.core

import java.io.File

/** The result for a track: all places on the way, the parts without a known road, and the [regions] it runs through. */
class RoutePlaces(val track: Track, val places: List<ReachablePlace>, val gaps: List<Gap>, val regions: List<File>) {
    companion object {
        const val MAX_DETOUR_M = 20_000.0

        /** [regions] are the folders of all known regions. A detour may lead into a region that the track does not touch. */
        fun compute(regions: List<File>, track: Track): RoutePlaces {
            val graph = RegionPackage.readRoads(regions.map { File(it, RegionPackage.ROADS) }, track, MAX_DETOUR_M)
            val places = regions.flatMap { RegionPackage.readPlaces(File(it, RegionPackage.PLACES), track, MAX_DETOUR_M) }
            val matched = MapMatcher(graph).match(track)
            return RoutePlaces(
                track, DetourSearch(graph, MAX_DETOUR_M).run(matched, distinctPlaces(places)), matched.gaps,
                regions.filter { RegionPackage.covers(File(it, RegionPackage.ROADS), track) },
            )
        }
    }
}
