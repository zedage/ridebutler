package io.github.zedage.ridebutler.core

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CatalogTest {
    private val sha = "0123456789abcdef".repeat(4)
    private val head = "ridebutler-index\t1\n"
    private fun row(kind: String, id: String, date: String, file: String = "$id-$date.zip") = "$kind\t$id\tTestland\t$date\t$file\t10\t$sha\tFUEL=1\n"
    private fun region(id: String, map: String, places: String) = Region(File(id), id, "Testland", map, places)

    @Test
    fun `parts stay in their order`() {
        val c = assertNotNull(Catalog.parse(head + row("maps", "a", "2026-01-01", "a.zip.00") + row("maps", "a", "2026-01-01", "a.zip.01")))
        assertEquals(listOf("a.zip.00", "a.zip.01"), c.maps.getValue("a").parts.map { it.file })
        assertEquals(20, c.maps.getValue("a").bytes)
    }

    @Test
    fun `only what is newer is offered, map and places apart`() {
        val c = assertNotNull(Catalog.parse(head + row("maps", "a", "2026-02-01") + row("places", "a", "2026-03-01")))
        val old = region("a", "2026-01-01", "2026-03-01")
        assertNotNull(c.newMap(old))
        assertNull(c.newPlaces(old))
        val newer = region("a", "2026-04-01", "2026-02-28")
        assertNull(c.newMap(newer))
        assertNotNull(c.newPlaces(newer))
        assertNull(c.newMap(region("own", "2020-01-01", "2020-01-01")))
    }

    @Test
    fun `anything else than an index is refused as a whole`() {
        val good = row("maps", "a", "2026-01-01")
        assertNull(Catalog.parse(""))
        assertNull(Catalog.parse("<html>Please log in</html>"))
        assertNull(Catalog.parse("ridebutler-index\t2\n$good"))
        assertNull(Catalog.parse(head + good + "maps\tb\tCut off"))
        assertNull(Catalog.parse(head + row("maps", "a", "2026-01-01", "../a.zip")))
        assertNull(Catalog.parse(head + row("maps", "a", "2026-01-01", "a/b.zip")))
    }

    @Test
    fun `kinds of later versions are ignored`() {
        assertEquals(setOf("a"), assertNotNull(Catalog.parse(head + row("maps", "a", "2026-01-01") + row("weather", "b", "2026-01-01"))).maps.keys)
    }

    @Test
    fun `a changed or cut file does not match`() {
        val file = Files.createTempFile("part", "").toFile()
        try {
            file.writeText("abc")
            val part = Part("a.zip", 3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
            assertTrue(part.matches(file))
            file.writeText("abd")
            assertFalse(part.matches(file))
            file.writeText("ab")
            assertFalse(part.matches(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `versions are compared as numbers`() {
        assertTrue(isNewer("0.12.0", "0.9.1"))
        assertTrue(isNewer("1.0", "0.12.0"))
        assertFalse(isNewer("0.12.0", "0.12.0"))
        assertFalse(isNewer("1.0", "1.0.0"))
        assertFalse(isNewer("0.11.0", "0.12.0"))
    }
}
