package io.github.zedage.ridebutler.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.Properties
import java.util.zip.ZipInputStream

/** Imported map data of one country or area. [date] is the day of the map, [placesDate] of the places. Format: specs/data-package.md */
class Region(val dir: File, val id: String, val name: String, val date: String, val placesDate: String) {
    val map get() = File(dir, MAP)
    val bytes get() = dir.listFiles().orEmpty().sumOf { it.length() }

    companion object {
        const val MAP = "map.pmtiles"
        const val INFO = "region.properties"
        val FILES = setOf(MAP, INFO, RegionPackage.ROADS, RegionPackage.PLACES)

        /** Also in new files, but regions of earlier versions do not have it. */
        const val SPEEDS = RegionPackage.SPEEDS

        /** Null if this is not a region this version can read. */
        fun read(dir: File): Region? {
            val file = File(dir, INFO)
            if (!file.isFile) return null
            val info = properties(file)
            val id = info.getProperty("id", "")
            if (info.getProperty("format") != "2" || !id.matches(Regex("[a-z0-9-]+"))) return null
            return Region(dir, id, info.getProperty("name", id), info.getProperty("date", ""), info.placesDate())
        }

        internal fun properties(file: File) = Properties().apply { file.reader().use(::load) }

        /** Files from before version 0.12 have one day for everything. */
        internal fun Properties.placesDate(): String = getProperty(PLACES_DATE) ?: getProperty("date", "")

        internal const val PLACES_DATE = "places"
    }
}

class NotARegionException : Exception()

/** An update of the places without the map it belongs to. */
class NotTheSameRegionException : Exception()

class RegionStore(private val filesDir: File) {
    private val dir = File(filesDir, "regions")

    /** Only complete regions, sorted by name. */
    fun load(): List<Region> {
        // The single region of the first versions cannot be combined with others
        File(filesDir, "region").deleteRecursively()
        return dir.listFiles().orEmpty().sortedByDescending { it.name }
            .filter { d -> Region.FILES.all { File(d, it).isFile } }
            .mapNotNull(Region::read).distinctBy { it.id }.sortedBy { it.name }
    }

    fun delete(region: Region) {
        // The name goes first: a region deleted halfway must not be used any more
        File(region.dir, Region.INFO).delete()
        region.dir.deleteRecursively()
    }

    /** Copies the file next to the old data and replaces it only when complete. [progress] gets the copied bytes. */
    fun import(input: InputStream, progress: (Long) -> Unit) {
        val part = File(filesDir, "region.part").apply { deleteRecursively(); mkdirs() }
        try {
            var copied = 0L
            var mapParts = 0
            val buffer = ByteArray(1 shl 18)
            ZipInputStream(input.buffered(1 shl 18)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    // Only known names: a path in the file cannot write anywhere else. The map comes in pieces.
                    val isMap = entry.name == "${Region.MAP}.%02d".format(Locale.ROOT, mapParts)
                    // A map in one piece is from an older version: stop now and not after copying all of it
                    if (isMap) mapParts++ else if (entry.name !in Region.FILES - Region.MAP + Region.SPEEDS) throw NotARegionException()
                    FileOutputStream(File(part, if (isMap) Region.MAP else entry.name), isMap).use { out ->
                        while (true) {
                            val n = zip.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            copied += n
                            progress(copied)
                        }
                    }
                }
            }
            val region = Region.read(part) ?: throw NotARegionException()
            val old = load().find { it.id == region.id }
            when (part.list().orEmpty().toSet()) {
                UPDATE -> {
                    val target = old?.dir ?: throw NotTheSameRegionException()
                    keepMapDate(File(target, Region.INFO), File(part, Region.INFO))
                    for (name in listOf(RegionPackage.PLACES, Region.INFO)) move(File(part, name), File(target, name))
                }
                SPEEDS -> {
                    // The date stays the one of the map and the roads
                    val target = old?.dir ?: throw NotTheSameRegionException()
                    move(File(part, Region.SPEEDS), File(target, Region.SPEEDS))
                }
                Region.FILES, Region.FILES + Region.SPEEDS -> {
                    dir.mkdirs()
                    // A new folder every time: MapLibre remembers what it read from a path
                    move(part, File(dir, "${region.id}.${System.currentTimeMillis()}"))
                    old?.let(::delete)
                }
                else -> throw NotARegionException()
            }
        } finally {
            part.deleteRecursively()
        }
    }

    /** New places do not make the map newer. */
    private fun keepMapDate(old: File, new: File) {
        val info = Region.properties(old)
        info.setProperty(Region.PLACES_DATE, with(Region) { Region.properties(new).placesDate() })
        new.writer().use { info.store(it, null) }
    }

    private fun move(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("Cannot move ${from.name}")
    }

    private companion object {
        /** A small file with only the places, for a region that is already here. */
        val UPDATE = setOf(Region.INFO, RegionPackage.PLACES)

        /** A small file with the speed limits, for a region that is already here. */
        val SPEEDS = setOf(Region.INFO, Region.SPEEDS)
    }
}
