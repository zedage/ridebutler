package io.github.zedage.ridebutler.cli

import io.github.zedage.ridebutler.core.Category
import io.github.zedage.ridebutler.core.E7
import io.github.zedage.ridebutler.core.Limit
import io.github.zedage.ridebutler.core.Place
import io.github.zedage.ridebutler.core.RegionPackage
import io.github.zedage.ridebutler.core.RoadEdge
import io.github.zedage.ridebutler.core.distanceM
import io.github.zedage.ridebutler.core.distinctPlaces
import java.io.File

/** Builds the road network and the places of a region from OPL lines (nodes, then ways, then relations). */
class RegionBuilder {
    private class Way(val id: Long, val nodes: OplNodes, val flags: Int, val limit: Limit)

    private val ways = ArrayList<Way>()
    private val blocked = HashSet<Long>()
    private val places = ArrayList<Place>()
    private val towns = Towns()

    /** Centres of ways, for places mapped as a relation. */
    private val centres = HashMap<Long, Pair<Double, Double>>()

    fun add(line: String) {
        if (line.isEmpty()) return
        val o = Opl.parse(line)
        when (o.type) {
            'n' -> {
                if (Osm.blocks(o.tags)) blocked.add(o.id)
                addPlace(o.tags, o.lat / E7, o.lon / E7)
                if (o.tags["place"] in TOWNS) o.tags["name"]?.let { towns.add(it, o.lat / E7, o.lon / E7) }
            }
            'w' -> {
                val nodes = o.nodes ?: return
                if (nodes.ids.isEmpty()) return
                val flags = Osm.roadFlags(o.tags)
                if (flags != 0 && nodes.ids.size >= 2) ways.add(Way(o.id, nodes, flags, Osm.speedLimit(o.tags)))
                if (o.tags["highway"] == null) {
                    val lat = (nodes.lats.min() / E7 + nodes.lats.max() / E7) / 2
                    val lon = (nodes.lons.min() / E7 + nodes.lons.max() / E7) / 2
                    centres[o.id] = lat to lon
                    addPlace(o.tags, lat, lon)
                }
            }
            'r' -> {
                if (Osm.categories(o.tags).isEmpty()) return
                val outer = o.members.firstOrNull { it.second != "inner" && it.first in centres } ?: return
                val (lat, lon) = centres.getValue(outer.first)
                addPlace(o.tags, lat, lon)
            }
        }
    }

    private fun addPlace(tags: Map<String, String>, lat: Double, lon: Double) {
        for ((category, kind) in Osm.categories(tags)) {
            val name = tags["name"] ?: tags["brand"] ?: tags["operator"]
            val cuisine = if (category == Category.FOOD) Osm.cuisine(tags) else null
            val stars = if (category == Category.SLEEP) Osm.stars(tags) else null
            places.add(Place(category, kind, lat, lon, name, tags["opening_hours"], tags["phone"] ?: tags["contact:phone"], tags["addr:city"], cuisine, stars))
        }
    }

    fun write(dir: File) {
        dir.mkdirs()
        val edges = removeIslands(edges())
        RegionPackage.writeRoads(File(dir, RegionPackage.ROADS), edges)
        RegionPackage.writeSpeeds(File(dir, RegionPackage.SPEEDS), edges)
        val unique = uniquePlaces().map { if (it.town != null) it else it.copy(town = towns.nearest(it.lat, it.lon)) }
        RegionPackage.writePlaces(File(dir, RegionPackage.PLACES), unique)
        println("${edges.size} road pieces, ${unique.groupingBy { it.category }.eachCount()}")
    }

    fun uniquePlaces(): List<Place> = distinctPlaces(places).sortedWith(compareBy({ it.category }, { it.lat }, { it.lon }))

    /** Cuts the ways at junctions, so that the search only meets real decisions. */
    fun edges(): List<RoadEdge> {
        val all = LongArray(ways.sumOf { it.nodes.ids.size })
        var n = 0
        for (w in ways) for (id in w.nodes.ids) all[n++] = id
        all.sort()
        fun isShared(id: Long): Boolean {
            val i = all.binarySearch(id)
            return i > 0 && all[i - 1] == id || i + 1 < all.size && all[i + 1] == id
        }

        // Numbers of OpenStreetMap, so that regions fit together. A blocked node gets an own number for every way that ends
        // there, so nothing connects.
        fun number(way: Way, i: Int, isStart: Boolean): Long {
            val id = way.nodes.ids[i]
            return if (id in blocked) -(way.id * 8192 + i * 2 + if (isStart) 1 else 0) else id
        }

        val result = ArrayList<RoadEdge>()
        for (w in ways) {
            val nodes = w.nodes
            var start = 0
            var from = number(w, 0, true)
            for (i in 1 until nodes.ids.size) {
                val id = nodes.ids[i]
                if (i < nodes.ids.size - 1 && id !in blocked && !isShared(id)) continue
                val to = number(w, i, false)
                result.add(RoadEdge(from, to, w.flags, nodes.lats.copyOfRange(start, i + 1), nodes.lons.copyOfRange(start, i + 1), w.limit))
                start = i
                from = number(w, i, true)
            }
        }
        return result
    }

    /** Drops small networks without connection, such as fenced yards. A place would be bound to them and get lost. */
    fun removeIslands(edges: List<RoadEdge>): List<RoadEdge> {
        val nodes = LongArray(edges.size * 2) { if (it % 2 == 0) edges[it / 2].from else edges[it / 2].to }.apply { sort() }
        val parent = IntArray(nodes.size) { it }
        // Every number may stand there several times: always take the first
        fun indexOf(node: Long): Int {
            var lo = 0
            var hi = nodes.size
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (nodes[mid] < node) lo = mid + 1 else hi = mid
            }
            return lo
        }
        fun root(node: Long): Int {
            var r = indexOf(node)
            while (parent[r] != r) {
                parent[r] = parent[parent[r]]
                r = parent[r]
            }
            return r
        }
        for (e in edges) parent[root(e.from)] = root(e.to)
        val length = DoubleArray(parent.size)
        for (e in edges) length[root(e.from)] += (1 until e.lats.size)
            .sumOf { distanceM(e.lats[it - 1] / E7, e.lons[it - 1] / E7, e.lats[it] / E7, e.lons[it] / E7) }
        return edges.filter { length[root(it.from)] >= MIN_NETWORK_M }
    }

    private companion object {
        const val MIN_NETWORK_M = 10_000.0
        val TOWNS = setOf("city", "town", "village")
    }
}
