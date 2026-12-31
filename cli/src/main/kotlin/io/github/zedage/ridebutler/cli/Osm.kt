package io.github.zedage.ridebutler.cli

import io.github.zedage.ridebutler.core.Category
import io.github.zedage.ridebutler.core.Limit
import io.github.zedage.ridebutler.core.RoadEdge

/** Rules that turn OpenStreetMap tags into roads and places. Described in specs/data-package.md. */
object Osm {
    private val ROADS = setOf(
        "motorway", "motorway_link", "trunk", "trunk_link", "primary", "primary_link", "secondary", "secondary_link",
        "tertiary", "tertiary_link", "unclassified", "residential", "living_street", "service", "road",
    )
    private val ONLY_IF_ALLOWED = setOf("track", "pedestrian")
    private val ALLOWED = setOf("yes", "permissive", "designated", "destination", "customers", "official", "public")
    private val ALWAYS_BLOCKING = setOf("bollard", "block", "jersey_barrier", "debris", "log", "wall", "fence", "guard_rail", "chain")

    /** The most specific tag decides: motorcycle, then motor_vehicle, vehicle, access. Null if none is set. */
    private fun access(tags: Map<String, String>): Boolean? =
        listOf("motorcycle", "motor_vehicle", "vehicle", "access").firstNotNullOfOrNull { tags[it] }
            ?.let { value -> value.split(';').any { it.trim() in ALLOWED } }

    /** Flags of [RoadEdge], or 0 if a motorcycle may not use the way. */
    fun roadFlags(tags: Map<String, String>): Int {
        val highway = tags["highway"] ?: return 0
        if (tags["area"] == "yes") return 0
        val access = access(tags)
        if (highway in ONLY_IF_ALLOWED) {
            if (access != true || tags["motorcycle"] == null && tags["motor_vehicle"] == null) return 0
        } else if (highway !in ROADS || access == false) {
            return 0
        }
        val oneway = if (tags["oneway:motorcycle"] == "no") "no" else tags["oneway"]
        val directions = when {
            oneway == "-1" || oneway == "reverse" -> RoadEdge.BACKWARD
            oneway in setOf("yes", "true", "1") -> RoadEdge.FORWARD
            oneway == null && (highway == "motorway" || tags["junction"] in setOf("roundabout", "circular")) -> RoadEdge.FORWARD
            else -> RoadEdge.FORWARD or RoadEdge.BACKWARD
        }
        val motorway = highway == "motorway" || highway == "motorway_link"
        return directions or if (motorway) RoadEdge.NO_ACCESS else 0
    }

    /** Speed limits by the kind of road, where the tag names only that. Not for France: 80 or 90 outside of towns, by department. */
    private val RURAL = mapOf("CH" to 80, "LI" to 80, "AT" to 100, "DE" to 100, "IT" to 90, "CZ" to 90, "SK" to 90)
    private val MOTORWAY = mapOf("CH" to 120, "AT" to 130, "FR" to 130, "IT" to 130, "CZ" to 130, "SK" to 130)
    private val URBAN = RURAL.keys + "FR"

    /** The limits in km/h. Unknown if the signs change, such as over motorways: a wrong limit is worse than none. */
    fun speedLimit(tags: Map<String, String>): Limit {
        if ((tags["maxspeed:variable"] ?: "no") != "no") return Limit.UNKNOWN
        fun limit(direction: String) = listOf("maxspeed:motorcycle:$direction", "maxspeed:motorcycle", "maxspeed:$direction", "maxspeed")
            .firstNotNullOfOrNull { tags[it] }?.let(::kmh) ?: 0
        return Limit(limit("forward"), limit("backward"))
    }

    /** 0 if it is no clear number, such as "signals", "none" or "50;80". */
    private fun kmh(value: String): Int {
        value.toIntOrNull()?.let { return if (it in 5..140) it else 0 }
        val country = value.substringBefore(':').uppercase()
        val kind = value.substringAfter(':', "")
        return when {
            country !in URBAN -> 0
            kind == "urban" -> 50
            kind == "rural" -> RURAL[country] ?: 0
            kind == "motorway" -> MOTORWAY[country] ?: 0
            else -> Regex("(zone:?)?([2-6]0)").matchEntire(kind)?.groupValues?.get(2)?.toInt() ?: 0
        }
    }

    /** True if a barrier on a node stops a motorcycle. An untagged gate counts as open. */
    fun blocks(tags: Map<String, String>): Boolean {
        val barrier = tags["barrier"] ?: return false
        return when (access(tags)) {
            true -> false
            false -> true
            null -> barrier in ALWAYS_BLOCKING
        }
    }

    /** Categories of a place with the OSM value, for example FOOD to "restaurant". */
    fun categories(tags: Map<String, String>): List<Pair<Category, String>> {
        val amenity = tags["amenity"]
        val tourism = tags["tourism"]
        val result = ArrayList<Pair<Category, String>>()
        if (amenity == "fuel" && isPublicFuel(tags)) result.add(Category.FUEL to amenity)
        if (tags["access"] in setOf("private", "no")) return result
        if (amenity in setOf("restaurant", "fast_food", "cafe")) result.add(Category.FOOD to amenity!!)
        if (tourism in setOf("hotel", "guest_house", "motel", "hostel", "camp_site", "alpine_hut")) result.add(Category.SLEEP to tourism!!)
        if (tags["shop"] in setOf("supermarket", "convenience", "bakery")) result.add(Category.SHOP to tags.getValue("shop"))
        return result
    }

    /** The first three kinds of kitchen in one spelling, for example "italian;pizza". */
    fun cuisine(tags: Map<String, String>): String? = tags["cuisine"]?.split(';', ',')
        ?.map { it.trim().lowercase().replace(Regex("[ -]+"), "_") }?.filter { it.matches(Regex("[a-z_]+")) }?.distinct()?.take(3)
        ?.joinToString(";")?.ifEmpty { null }

    /** "3S" (superior) counts as 3. Anything else than 1 to 5 is no class of a hotel. */
    fun stars(tags: Map<String, String>): Int? = Regex("([1-5])[sS]?").matchEntire(tags["stars"]?.trim() ?: "")?.groupValues?.get(1)?.toInt()

    private fun isPublicFuel(tags: Map<String, String>): Boolean {
        if (tags["access"] in setOf("private", "no", "permit") || tags["motorcycle"] == "no" || tags["hgv"] == "only") return false
        if (tags["boat"] == "yes" && tags["motor_vehicle"] == null) return false
        // Only gas, hydrogen or AdBlue: nothing for a motorcycle. Many stations have no fuel tags, they stay.
        val fuels = tags.filter { it.key.startsWith("fuel:") && it.value == "yes" }.keys
        val petrol = fuels.any { f -> listOf("octane", "e5", "e10", "gasoline", "petrol", "e85", "1_25", "1_50").any { it in f } }
        val other = setOf("fuel:lpg", "fuel:cng", "fuel:lng", "fuel:h2", "fuel:h35", "fuel:h70", "fuel:adblue", "fuel:HGV_diesel", "fuel:biogas")
        return petrol || fuels.isEmpty() || !other.containsAll(fuels)
    }
}
