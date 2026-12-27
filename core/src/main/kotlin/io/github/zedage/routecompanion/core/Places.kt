package io.github.zedage.routecompanion.core

enum class Category { FUEL, FOOD, SLEEP }

/** A place from OpenStreetMap. [kind] is the value of the OSM tag, for example "restaurant". [town] is the nearest one. */
data class Place(
    val category: Category,
    val kind: String,
    val lat: Double,
    val lon: Double,
    val name: String?,
    val openingHours: String?,
    val phone: String?,
    val town: String? = null,
)

/** One way to leave the route towards a place. */
class Exit(val routeM: Double, val detourM: Double)

/** A place that can be reached from the route. [backM] is the way back to the route, null if there is none. */
class ReachablePlace(val place: Place, val exits: List<Exit>, val backM: Double?) {
    /**
     * The best place to leave the route from here on. A kilometre of detour counts [DETOUR_WEIGHT] times, so the next
     * pass wins over a slightly shorter detour hours later, and a short detour wins over leaving too early.
     */
    fun nextExit(positionM: Double, corridorM: Double): Exit? = exits
        .filter { it.routeM >= positionM && it.detourM <= corridorM }
        .minByOrNull { it.routeM + DETOUR_WEIGHT * it.detourM }

    companion object {
        const val DETOUR_WEIGHT = 3.0
    }
}

/** An entry of the list "Up next". */
class UpcomingPlace(val place: Place, val aheadM: Double, val detourM: Double, val backM: Double?)

fun upcoming(places: List<ReachablePlace>, category: Category, positionM: Double, corridorM: Double): List<UpcomingPlace> =
    places.filter { it.place.category == category }
        .mapNotNull { p -> p.nextExit(positionM, corridorM)?.let { UpcomingPlace(p.place, it.routeM - positionM, it.detourM, p.backM) } }
        .sortedWith(compareBy({ it.aheadM }, { it.detourM }))
