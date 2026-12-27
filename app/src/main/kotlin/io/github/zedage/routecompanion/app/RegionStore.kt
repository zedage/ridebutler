package io.github.zedage.routecompanion.app

import io.github.zedage.routecompanion.core.RegionPackage
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Properties
import java.util.zip.ZipInputStream

/** The imported map data. Format: specs/data-package.md */
class Region(val dir: File, val name: String, val date: String) {
    val map get() = File(dir, MAP)

    companion object {
        const val MAP = "map.pmtiles"
        const val INFO = "region.properties"
        val FILES = setOf(MAP, INFO, RegionPackage.ROADS, RegionPackage.PLACES)
    }
}

class NotARegionException : Exception()

/** An update of the places without the map it belongs to. */
class NotTheSameRegionException : Exception()

class RegionStore(private val filesDir: File) {
    private val dir = File(filesDir, "region")

    fun load(): Region? {
        if (Region.FILES.any { !File(dir, it).isFile }) return null
        val info = Properties().apply { File(dir, Region.INFO).reader().use(::load) }
        if (info.getProperty("format") != "1") return null
        return Region(dir, info.getProperty("name", ""), info.getProperty("date", ""))
    }

    /** Copies the file next to the old data and replaces it only when complete. [progress] gets the copied bytes. */
    fun import(input: InputStream, progress: (Long) -> Unit): Region {
        val part = File(filesDir, "region.part").apply { deleteRecursively(); mkdirs() }
        try {
            var copied = 0L
            val buffer = ByteArray(1 shl 18)
            ZipInputStream(input.buffered(1 shl 18)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    // Only known names: a path in the file cannot write anywhere else
                    if (entry.name !in Region.FILES) throw NotARegionException()
                    File(part, entry.name).outputStream().use { out ->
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
            val got = part.list().orEmpty().toSet()
            if (got == UPDATE) return updatePlaces(part)
            if (got != Region.FILES) throw NotARegionException()
            dir.deleteRecursively()
            if (!part.renameTo(dir)) throw IOException("Cannot move the region")
            return load() ?: throw NotARegionException()
        } finally {
            part.deleteRecursively()
        }
    }

    /** A small file with only the places, for the region that is already here. */
    private fun updatePlaces(part: File): Region {
        val info = Properties().apply { File(part, Region.INFO).reader().use(::load) }
        val current = load()
        if (current == null || info.getProperty("name") != current.name) throw NotTheSameRegionException()
        for (name in listOf(RegionPackage.PLACES, Region.INFO)) {
            if (!File(part, name).renameTo(File(dir, name))) throw IOException("Cannot move $name")
        }
        return load() ?: throw NotARegionException()
    }

    private companion object {
        val UPDATE = setOf(Region.INFO, RegionPackage.PLACES)
    }
}
