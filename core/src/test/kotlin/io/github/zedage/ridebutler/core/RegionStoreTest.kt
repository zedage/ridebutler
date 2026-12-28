package io.github.zedage.ridebutler.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.SequenceInputStream
import java.nio.file.Files
import java.util.Collections
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RegionStoreTest {
    private val dir = Files.createTempDirectory("store").toFile()
    private val store = RegionStore(dir)

    @AfterTest
    fun clean() {
        dir.deleteRecursively()
    }

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, text) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
            }
        }
    }.toByteArray()

    private fun info(date: String, places: String? = null, id: String = "a") =
        "region.properties" to "format=2\nid=$id\nname=Testland\ndate=$date\n" + places?.let { "places=$it\n" }.orEmpty()

    private fun map(date: String, places: String? = null) =
        zip(info(date, places), "roads.bin" to "roads", "places.tsv" to "old", "speeds.bin" to "s", "map.pmtiles.00" to "ma", "map.pmtiles.01" to "p")

    private fun add(bytes: ByteArray) = store.import(ByteArrayInputStream(bytes)) {}

    @Test
    fun `a package in several parts is one package`() {
        val bytes = map("2026-01-01")
        val parts = bytes.toList().chunked(100).map { ByteArrayInputStream(it.toByteArray()) }
        store.import(SequenceInputStream(Collections.enumeration(parts))) {}
        val region = store.load().single()
        assertEquals("map", region.map.readText())
        assertEquals("2026-01-01", region.placesDate)
    }

    @Test
    fun `new places keep the day of the map`() {
        add(map("2026-01-01", "2026-01-02"))
        add(zip(info("2026-05-01", "2026-06-01"), "places.tsv" to "new"))
        val region = store.load().single()
        assertEquals("2026-01-01" to "2026-06-01", region.date to region.placesDate)
        assertEquals("new", File(region.dir, "places.tsv").readText())
        assertEquals("map", region.map.readText())
    }

    @Test
    fun `an older file with places has one day for everything`() {
        add(map("2026-01-01"))
        add(zip(info("2026-05-01"), "places.tsv" to "new"))
        assertEquals("2026-05-01", store.load().single().placesDate)
    }

    @Test
    fun `a file that is cut off changes nothing`() {
        add(map("2026-01-01"))
        val new = map("2026-02-01")
        assertFailsWith<IOException> { add(new.copyOf(new.size / 2)) }
        assertEquals("2026-01-01", store.load().single().date)
    }

    @Test
    fun `places without their map are refused`() {
        assertFailsWith<NotTheSameRegionException> { add(zip(info("2026-01-01"), "places.tsv" to "new")) }
    }
}
