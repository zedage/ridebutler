package io.github.zedage.ridebutler.core

/** In the order of the buttons. At the same distance the first one is on top. */
enum class Category { FUEL, FOOD, SHOP, SLEEP }

/**
 * A place from OpenStreetMap. [kind] is the value of the OSM tag, for example "restaurant". [town] is the nearest one.
 * [cuisine] are up to three values of the OSM tag, for example "italian;pizza". [stars] from 1 to 5.
 */
data class Place(
    val category: Category,
    val kind: String,
    val lat: Double,
    val lon: Double,
    val name: String?,
    val openingHours: String?,
    val phone: String?,
    val town: String? = null,
    val cuisine: String? = null,
    val stars: Int? = null,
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

/** The places whose best exit is at most [aheadM] ahead, the next one first, all [categories] together. */
fun upcoming(
    places: List<ReachablePlace>, categories: Set<Category>, positionM: Double, corridorM: Double, aheadM: Double = Double.POSITIVE_INFINITY,
): List<UpcomingPlace> =
    places.filter { it.place.category in categories }
        .mapNotNull { p -> p.nextExit(positionM, corridorM)?.let { UpcomingPlace(p.place, it.routeM - positionM, it.detourM, p.backM) } }
        .filter { it.aheadM <= aheadM }
        .sortedWith(compareBy({ it.aheadM }, { it.detourM }, { it.place.category }))

private const val SAME_PLACE_M = 60.0

/**
 * Some places are mapped twice, as a point and as an area, and two regions both have the places at their border.
 * Same name within 60 m is the same place, without a name only the same point. Keeps the entry with more details.
 */
fun distinctPlaces(places: List<Place>): List<Place> {
    val result = ArrayList<Place>()
    val seen = HashMap<Pair<Category, String?>, MutableList<Place>>()
    for (p in places.sortedByDescending { listOfNotNull(it.openingHours, it.phone, it.town, it.cuisine, it.stars).size }) {
        val same = seen.getOrPut(p.category to p.name) { ArrayList() }
        if (same.any { near(it, p, if (p.name != null) SAME_PLACE_M else 1.0) }) continue
        same.add(p)
        result.add(p)
    }
    return result
}

/** The cheap comparison first: a large country has thousands of places without a name. */
private fun near(a: Place, b: Place, metres: Double) =
    kotlin.math.abs(a.lat - b.lat) < 0.001 && distanceM(a.lat, a.lon, b.lat, b.lon) < metres
