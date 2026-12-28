package io.github.zedage.ridebutler.core

import java.io.File
import java.security.MessageDigest

/** A file to load. Large packages come in several. */
data class Part(val file: String, val bytes: Long, val sha256: String) {
    /** False if anything was lost or changed on the way. */
    fun matches(copy: File): Boolean {
        if (copy.length() != bytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        copy.inputStream().use { input ->
            val buffer = ByteArray(1 shl 18)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == sha256
    }
}

/** What can be loaded for a region: [parts] one after the other are a file for [RegionStore.import]. */
data class Offer(val id: String, val name: String, val date: String, val parts: List<Part>) {
    val bytes get() = parts.sumOf { it.bytes }
}

/** The index of all files that can be loaded, by the id of the region. Format: specs/data-package.md */
class Catalog(val maps: Map<String, Offer>, val places: Map<String, Offer>) {
    /** A newer map of a region on this phone. */
    fun newMap(region: Region): Offer? = maps[region.id]?.takeIf { it.date > region.date }

    /** Newer places of a region on this phone. */
    fun newPlaces(region: Region): Offer? = places[region.id]?.takeIf { it.date > region.placesDate }

    companion object {
        private const val HEAD = "ridebutler-index\t1"
        private val ID = Regex("[a-z0-9-]+")
        private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}")

        // No folders: the name becomes a file on this phone
        private val FILE = Regex("[a-z0-9-]+(\\.[a-z0-9]+)+")
        private val SHA = Regex("[0-9a-f]{64}")

        /** Null if this is not an index this version can read, such as the page of a hotel network that asks for a login. */
        fun parse(text: String): Catalog? {
            val lines = text.lines()
            if (lines.first() != HEAD) return null
            val rows = lines.drop(1).filter { it.isNotEmpty() }.map { it.split('\t') }
            if (rows.any { !isValid(it) }) return null
            return Catalog(offers(rows, "maps"), offers(rows, "places"))
        }

        private fun isValid(row: List<String>) = row.size >= 7 && ID.matches(row[1]) && row[2].isNotBlank() && DATE.matches(row[3]) &&
            FILE.matches(row[4]) && (row[5].toLongOrNull() ?: 0) > 0 && SHA.matches(row[6])

        private fun offers(rows: List<List<String>>, kind: String) = rows.filter { it[0] == kind }.groupBy { it[1] }.mapValues { (id, parts) ->
            Offer(id, parts[0][2], parts[0][3], parts.map { Part(it[4], it[5].toLong(), it[6]) })
        }
    }
}

/** Compares versions such as 0.12.0 and 1.0. */
fun isNewer(version: String, than: String): Boolean {
    val a = version.split('.').map { it.toIntOrNull() ?: 0 }
    val b = than.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(a.size, b.size)) {
        val difference = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
        if (difference != 0) return difference > 0
    }
    return false
}
