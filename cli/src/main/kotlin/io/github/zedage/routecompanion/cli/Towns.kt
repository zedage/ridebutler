package io.github.zedage.routecompanion.cli

import io.github.zedage.routecompanion.core.distanceM
import kotlin.math.floor

/** Finds the nearest town or village, for places without an address. */
class Towns {
    private class Town(val name: String, val lat: Double, val lon: Double)

    private val cells = HashMap<Pair<Int, Int>, MutableList<Town>>()

    private fun cell(degrees: Double) = floor(degrees * 10).toInt()

    fun add(name: String, lat: Double, lon: Double) {
        cells.getOrPut(cell(lat) to cell(lon)) { ArrayList() }.add(Town(name, lat, lon))
    }

    /** Null if there is none in this cell of 0.1 degrees and the ones around it: at least 5 km in all directions. */
    fun nearest(lat: Double, lon: Double): String? = (-1..1).flatMap { y -> (-1..1).flatMap { x -> cells[cell(lat) + y to cell(lon) + x].orEmpty() } }
        .minByOrNull { distanceM(lat, lon, it.lat, it.lon) }?.name
}
