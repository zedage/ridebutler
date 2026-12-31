package io.github.zedage.ridebutler.core

import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SectionTest {
    /** A long road with a side road every 5 km. */
    private fun ladder(kilometres: Int) = Net().apply {
        val stops = (0..kilometres step 5).map { "r$it" }
        for (k in 0..kilometres step 5) node("r$k", k * 1000, 0).node("s$k", k * 1000, 2000)
        road(*stops.toTypedArray())
        for (k in 0..kilometres step 5) road("r$k", "s$k")
    }

    private fun <T> Net.withRegion(places: List<Place>, block: (File) -> T): T {
        val dir = kotlin.io.path.createTempDirectory("region").toFile()
        try {
            RegionPackage.writeRoads(File(dir, RegionPackage.ROADS), edges())
            RegionPackage.writePlaces(File(dir, RegionPackage.PLACES), places)
            return block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    /** The list from a section is the one from the whole route, cut off at the look ahead. */
    private fun assertSame(dir: File, track: Track, positionM: Double, aheadM: Double, corridorM: Double): List<UpcomingPlace> {
        val whole = upcoming(RoutePlaces.compute(listOf(dir), track).places, setOf(Category.FUEL), positionM, corridorM, aheadM)
        val section = RoutePlaces.compute(listOf(dir), track, Section.ahead(track, positionM, aheadM, corridorM))
        assertTrue(assertNotNull(section.reachM(positionM, corridorM)) >= aheadM)
        val part = upcoming(section.places, setOf(Category.FUEL), positionM, corridorM, aheadM)
        assertEquals(whole.map { it.place }, part.map { it.place })
        for ((a, b) in whole.zip(part)) assertTrue(abs(a.aheadM - b.aheadM) < 1 && abs(a.detourM - b.detourM) < 1, "${a.aheadM} ${b.aheadM}")
        return part
    }

    @Test
    fun `section in the middle gives the same list as the whole route`() {
        val net = ladder(150)
        val places = (0..150 step 5).map { net.fuel("f$it", it * 1000, 1900) }
        net.withRegion(places) { dir ->
            val track = net.track("r0", "r150")
            val list = assertSame(dir, track, 42_000.0, 30_000.0, 5_000.0)
            assertEquals(listOf("f45", "f50", "f55", "f60", "f65", "f70"), list.map { it.place.name })
            assertEquals(3_000.0, list.first().aheadM, 60.0)
            assertSame(dir, track, 0.0, 30_000.0, 20_000.0)
            assertSame(dir, track, 130_000.0, 30_000.0, 5_000.0)
        }
    }

    @Test
    fun `better exit just after the look ahead counts`() {
        // From "x" 18 km, from "y" 35 km further on only 2 km
        val net = ladder(150).node("f", 65_000, 2500).node("w", 40_000, 9000)
            .node("x", 30_000, 0).road("r30", "w", "f").road("f", "s65")
        net.withRegion(listOf(net.fuel("f", 65_000, 2500))) { dir ->
            val track = net.track("r0", "r150")
            for (corridor in listOf(5_000.0, 20_000.0)) for (at in listOf(0.0, 10_000.0, 29_000.0)) for (ahead in listOf(20_000.0, 32_000.0, 60_000.0)) {
                assertSame(dir, track, at, ahead, corridor)
            }
        }
    }

    @Test
    fun `place passed long ago does not come back`() {
        // The only road there leaves at km 40 and the rider is 9 km further on
        val net = ladder(150)
        net.withRegion(listOf(net.fuel("f", 40_000, 1900))) { dir ->
            val track = net.track("r0", "r150")
            for (at in 41_000..60_000 step 3_000) assertEquals(emptyList(), assertSame(dir, track, at.toDouble(), 30_000.0, 20_000.0))
        }
    }

    @Test
    fun `out and back on the same road and round trip`() {
        val net = ladder(60).node("n0", 0, 9000).node("n60", 60_000, 9000).road("s60", "n60", "n0", "s0")
        net.withRegion(listOf(net.fuel("f", 20_000, 1900), net.fuel("g", 30_000, 9010))) { dir ->
            val back = net.track("r0", "r60", "r0")
            val round = net.track("r0", "r60", "s60", "n60", "n0", "s0", "r0", "r60")
            for (track in listOf(back, round)) for (at in 0..110 step 10) assertSame(dir, track, at * 1000.0, 25_000.0, 5_000.0)
            assertEquals(20_000.0, assertSame(dir, back, 80_000.0, 25_000.0, 5_000.0).single().aheadM, 60.0)
        }
    }

    @Test
    fun `reach says what is known`() {
        val net = ladder(150)
        net.withRegion(emptyList()) { dir ->
            val track = net.track("r0", "r150")
            val part = RoutePlaces.compute(listOf(dir), track, Section.ahead(track, 40_000.0, 40_000.0, 5_000.0))
            assertEquals(50_000.0, part.reachM(40_000.0, 5_000.0)!!, 1.0)
            assertEquals(40_000.0, part.reachM(50_000.0, 5_000.0)!!, 1.0)
            assertNull(part.reachM(40_000.0, 20_000.0), "a larger corridor needs more behind")
            assertNull(part.reachM(10_000.0, 5_000.0), "before the section")
            assertNull(part.reachM(95_000.0, 5_000.0), "behind the section")
            val end = RoutePlaces.compute(listOf(dir), track, Section.ahead(track, 120_000.0, 40_000.0, 5_000.0))
            assertEquals(Double.POSITIVE_INFINITY, end.reachM(149_000.0, 20_000.0))
            val whole = Section.ahead(track, 40_000.0, 1e9, 5_000.0)
            assertEquals(0.0 to track.lengthM, whole.fromM to whole.toM)
        }
    }

    @Test
    fun `unknown parts are counted once`() {
        val track = ladder(10).track("r0", "r10")
        val result = RoutePlaces(track, emptyList(), listOf(Gap(1000.0, 3000.0)), listOf(Gap(2000.0, 4000.0), Gap(6000.0, 7000.0)), Section(0.0, 5000.0))
        assertEquals(4000.0, result.unknownM)
    }
}
