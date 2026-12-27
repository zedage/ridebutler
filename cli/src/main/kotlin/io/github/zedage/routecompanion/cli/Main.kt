package io.github.zedage.routecompanion.cli

import io.github.zedage.routecompanion.core.Category
import io.github.zedage.routecompanion.core.Gpx
import io.github.zedage.routecompanion.core.RoutePlaces
import io.github.zedage.routecompanion.core.upcoming
import java.io.File
import java.util.Locale
import kotlin.system.exitProcess

private const val USAGE = """Usage:
  routecompanion build OUT_DIR < region.opl
  routecompanion list --region DIR --gpx FILE [--category fuel|food|sleep] [--corridor KM] [--from KM] [--track N]"""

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
    val region = File(options["region"] ?: usage())
    val category = Category.valueOf((options["category"] ?: "fuel").uppercase(Locale.ROOT))
    val corridor = (options["corridor"] ?: "5").toDouble()
    val from = (options["from"] ?: "0").toDouble()
    val tracks = File(options["gpx"] ?: usage()).inputStream().use(Gpx::read)
    tracks.forEachIndexed { i, t -> println("Track ${i + 1}: ${t.name ?: "-"}, ${km(t.lengthM)} km, ${t.points.size} points") }
    val track = tracks[(options["track"] ?: "1").toInt() - 1]

    val started = System.nanoTime()
    val result = RoutePlaces.compute(region, track)
    println("Computed in ${(System.nanoTime() - started) / 1_000_000} ms")
    for (g in result.gaps) println("No known road from km ${km(g.fromM)} to km ${km(g.toM)}")

    println("\n${category.name} from km ${km(from * 1000)}, corridor $corridor km on the road\n")
    println("%8s %8s %8s %8s  %s".format("route km", "ahead", "detour", "back", "place"))
    for (p in upcoming(result.places, category, from * 1000, corridor * 1000)) {
        val back = p.backM?.let(::km) ?: "?"
        val place = p.place
        val map = "https://www.openstreetmap.org/?mlat=${place.lat}&mlon=${place.lon}#map=17/${place.lat}/${place.lon}"
        println("%8s %8s %8s %8s  %s  %s".format(km(from * 1000 + p.aheadM), km(p.aheadM), "+" + km(p.detourM), back, place.name ?: place.kind, map))
    }
}

private fun km(m: Double) = String.format(Locale.ROOT, "%.1f", m / 1000)
