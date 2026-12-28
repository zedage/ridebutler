package io.github.zedage.routecompanion.cli

import io.github.zedage.routecompanion.core.Category
import io.github.zedage.routecompanion.core.Detour
import io.github.zedage.routecompanion.core.Gpx
import io.github.zedage.routecompanion.core.ReachablePlace
import io.github.zedage.routecompanion.core.RoutePlaces
import io.github.zedage.routecompanion.core.Section
import io.github.zedage.routecompanion.core.Track
import io.github.zedage.routecompanion.core.UpcomingPlace
import io.github.zedage.routecompanion.core.upcoming
import java.io.File
import java.util.Locale
import kotlin.system.exitProcess

private const val USAGE = """Usage:
  routecompanion build OUT_DIR < region.opl
  routecompanion list --region DIR[,DIR...] --gpx FILE [--category fuel|food|sleep] [--corridor KM] [--from KM] [--ahead KM] [--track N] [--csv FILE] [--ways FILE]"""

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "build" -> {
            val builder = RegionBuilder()
            System.`in`.bufferedReader().forEachLine(builder::add)
            builder.write(File(args.getOrNull(1) ?: usage()))
        }
        "list" -> list(args.drop(1).chunked(2).associate { it[0].removePrefix("--") to (it.getOrNull(1) ?: usage()) })
        else -> usage()
    }
}

private fun usage(): Nothing {
    System.err.println(USAGE)
    exitProcess(2)
}

private fun list(options: Map<String, String>) {
    val regions = (options["region"] ?: usage()).split(',').map(::File)
    val category = Category.valueOf((options["category"] ?: "fuel").uppercase(Locale.ROOT))
    val corridor = (options["corridor"] ?: "5").toDouble()
    val from = (options["from"] ?: "0").toDouble()
    val tracks = File(options["gpx"] ?: usage()).inputStream().use(Gpx::read)
    tracks.forEachIndexed { i, t -> println("Track ${i + 1}: ${t.name ?: "-"}, ${km(t.lengthM)} km, ${t.points.size} points") }
    val track = tracks[(options["track"] ?: "1").toInt() - 1]

    val started = System.nanoTime()
    val ahead = options["ahead"]?.let { it.toDouble() * 1000 } ?: Double.POSITIVE_INFINITY
    val result = RoutePlaces.compute(regions, track, Section.ahead(track, from * 1000, ahead, corridor * 1000))
    println("Computed in ${(System.nanoTime() - started) / 1_000_000} ms")
    for (g in result.missing) println("No region from km ${km(g.fromM)} to km ${km(g.toM)}")
    for (g in result.gaps) println("No known road from km ${km(g.fromM)} to km ${km(g.toM)}")

    println("\n${category.name} from km ${km(from * 1000)}, corridor $corridor km on the road\n")
    println("%8s %8s %8s %8s  %s".format("route km", "ahead", "detour", "back", "place"))
    val list = upcoming(result.places, category, from * 1000, corridor * 1000, ahead)
    options["csv"]?.let { file ->
        File(file).writeText(list.joinToString("\n", "route_m,detour_m,back_m,lat,lon,name\n", "\n") { p ->
            val name = (p.place.name ?: p.place.kind).replace('"', '\'')
            "${(from * 1000 + p.aheadM).toInt()},${p.detourM.toInt()},${p.backM?.toInt() ?: ""},${p.place.lat},${p.place.lon},\"$name\""
        })
    }
    options["ways"]?.let { writeWays(File(it), regions, track, result.places, list, from * 1000) }
    for (p in list) {
        val back = p.backM?.let(::km) ?: "?"
        val place = p.place
        val at = "%.5f,%.5f".format(Locale.ROOT, place.lat, place.lon).split(',')
        val map = "https://www.openstreetmap.org/?mlat=${at[0]}&mlon=${at[1]}#map=17/${at[0]}/${at[1]}"
        println("%8s %8s %8s %8s  %s  %s".format(km(from * 1000 + p.aheadM), km(p.aheadM), "+" + km(p.detourM), back, place.name ?: place.kind, map))
    }
}

/** The detour to each place and back, as tracks in a GPX file with the lengths in their names. */
private fun writeWays(file: File, regions: List<File>, track: Track, places: List<ReachablePlace>, list: List<UpcomingPlace>, fromM: Double) {
    val byPlace = places.associateBy { it.place }
    file.bufferedWriter().use { out ->
        out.write("<gpx version=\"1.1\" creator=\"routecompanion\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        for (p in list) {
            val leaveM = fromM + p.aheadM
            val d = Detour.plan(regions, track, byPlace.getValue(p.place).place, leaveM, p.detourM)
            val text = "leave ${leaveM.toInt()} detour ${p.detourM.toInt()} there ${d?.let { (it.there.lengthM + it.snapM).toInt() }} " +
                "back ${d?.back?.lengthM?.toInt()} rejoin ${d?.rejoinM?.toInt()}"
            for (way in listOf(d?.there, d?.back)) {
                out.write("<trk><name>$text</name><trkseg>")
                for (q in way?.points.orEmpty()) out.write("<trkpt lat=\"${q.lat}\" lon=\"${q.lon}\"/>")
                out.write("</trkseg></trk>\n")
            }
        }
        out.write("</gpx>\n")
    }
}

private fun km(m: Double) = String.format(Locale.ROOT, "%.1f", m / 1000)
