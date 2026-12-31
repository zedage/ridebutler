package io.github.zedage.ridebutler.cli

import io.github.zedage.ridebutler.core.Category
import io.github.zedage.ridebutler.core.RoadEdge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RegionBuilderTest {
    private fun flags(vararg tags: Pair<String, String>) = Osm.roadFlags(mapOf(*tags))
    private fun categories(vararg tags: Pair<String, String>) = Osm.categories(mapOf(*tags)).map { it.first }
    private val both = RoadEdge.FORWARD or RoadEdge.BACKWARD

    @Test
    fun `roads and access`() {
        assertEquals(both, flags("highway" to "residential"))
        assertEquals(0, flags("highway" to "footway"))
        assertEquals(0, flags("highway" to "service", "access" to "private"))
        assertEquals(both, flags("highway" to "service", "access" to "private", "motor_vehicle" to "yes"))
        assertEquals(0, flags("highway" to "tertiary", "motorcycle" to "no"))
        assertEquals(0, flags("highway" to "unclassified", "motor_vehicle" to "agricultural;forestry"))
        assertEquals(0, flags("highway" to "track"))
        assertEquals(both, flags("highway" to "track", "motor_vehicle" to "yes"))
    }

    @Test
    fun `one way streets`() {
        assertEquals(RoadEdge.FORWARD, flags("highway" to "primary", "oneway" to "yes"))
        assertEquals(RoadEdge.BACKWARD, flags("highway" to "primary", "oneway" to "-1"))
        assertEquals(RoadEdge.FORWARD, flags("highway" to "primary", "junction" to "roundabout"))
        assertEquals(RoadEdge.FORWARD or RoadEdge.NO_ACCESS, flags("highway" to "motorway"))
        assertEquals(both, flags("highway" to "residential", "oneway" to "yes", "oneway:motorcycle" to "no"))
    }

    @Test
    fun `speed limits`() {
        fun limit(vararg tags: Pair<String, String>) = Osm.speedLimit(mapOf(*tags)).let { it.forward to it.backward }
        assertEquals(80 to 80, limit("maxspeed" to "80"))
        assertEquals(60 to 80, limit("maxspeed" to "80", "maxspeed:forward" to "60"))
        assertEquals(70 to 70, limit("maxspeed" to "100", "maxspeed:motorcycle" to "70"))
        assertEquals(listOf(80, 50, 120, 30, 30), listOf("CH:rural", "FR:urban", "CH:motorway", "CH:zone30", "DE:zone:30").map { limit("maxspeed" to it).first })
        for (unclear in listOf("signals", "none", "walk", "50;80", "FR:rural", "DE:motorway", "XX:urban", "500", "")) assertEquals(0 to 0, limit("maxspeed" to unclear), unclear)
        assertEquals(0 to 0, limit("maxspeed" to "120", "maxspeed:variable" to "peak_traffic"))
        assertEquals(0 to 0, limit())
        val b = RegionBuilder()
        b.add("w1 Thighway=primary,maxspeed=60 Nn1x8y47,n2x8.01y47")
        assertEquals(60, b.edges().single().limit.forward)
    }

    @Test
    fun `places a motorcycle can use`() {
        assertEquals(listOf(Category.FUEL), categories("amenity" to "fuel"))
        assertEquals(listOf(Category.FUEL), categories("amenity" to "fuel", "fuel:lpg" to "yes", "fuel:octane_95" to "yes"))
        assertTrue(categories("amenity" to "fuel", "fuel:cng" to "yes").isEmpty())
        assertTrue(categories("amenity" to "fuel", "access" to "private").isEmpty())
        assertEquals(listOf(Category.FUEL, Category.SHOP), categories("amenity" to "fuel", "shop" to "convenience"))
        assertTrue(categories("shop" to "clothes").isEmpty())
        assertEquals(listOf(Category.FOOD, Category.SLEEP), categories("amenity" to "restaurant", "tourism" to "hotel"))
    }

    @Test
    fun `kitchens and stars in one form`() {
        fun cuisine(value: String) = Osm.cuisine(mapOf("cuisine" to value))
        assertEquals("italian;pizza", cuisine("Italian; pizza;italian"))
        assertEquals("steak_house;ice_cream;burger", cuisine("Steak House,ice-cream,burger,pasta"))
        assertEquals(null, cuisine(";"))
        assertEquals(null, Osm.cuisine(mapOf()))
        assertEquals(listOf(3, 4, null, null, null, null), listOf("3", "4S", "0", "6", "3.5", "****").map { Osm.stars(mapOf("stars" to it)) })
    }

    @Test
    fun `ways are cut at junctions and at barriers`() {
        val b = RegionBuilder()
        b.add("n3 Tbarrier=bollard x8.02 y47")
        b.add("w1 Thighway=residential Nn1x8y47,n2x8.01y47,n3x8.02y47,n4x8.03y47,n5x8.04y47")
        b.add("w2 Thighway=residential Nn2x8.01y47,n6x8.01y47.01")
        val edges = b.edges()
        // 1-2, 2-3, 3-5, 2-6: nothing connects through the bollard
        assertEquals(4, edges.size)
        assertEquals(edges[0].to, edges[1].from)
        assertTrue(edges[1].to != edges[2].from)
        assertEquals(3, edges[2].lats.size)
    }

    @Test
    fun `junctions keep the number of OpenStreetMap`() {
        val b = RegionBuilder()
        b.add("n3 Tbarrier=bollard x8.02 y47")
        b.add("w1 Thighway=residential Nn13000000001x8y47,n2x8.01y47,n3x8.02y47,n4x8.03y47")
        val edges = b.edges()
        assertEquals(13_000_000_001 to 4L, edges.first().from to edges.last().to)
        assertTrue(edges[0].to < 0 && edges[1].from < 0 && edges[0].to != edges[1].from)
    }

    @Test
    fun `small networks without connection are dropped`() {
        val b = RegionBuilder()
        b.add("w1 Thighway=residential Nn1x8y47,n2x8.5y47")
        b.add("w2 Thighway=service Nn7x8y47.001,n8x8.001y47.001")
        assertEquals(1, b.removeIslands(b.edges()).size)
    }

    @Test
    fun `place mapped twice is listed once`() {
        val b = RegionBuilder()
        b.add("n1 Tamenity=fuel,name=Alpha x8 y47")
        b.add("n2 Tamenity=fuel,name=Alpha,opening_hours=24/7 x8.0003 y47")
        b.add("n3 Tamenity=fuel,name=Alpha x8.01 y47")
        b.add("n4 Tamenity=fuel,name=Beta x8 y47")
        assertEquals(listOf("24/7", null, null), b.uniquePlaces().map { it.openingHours }.sortedBy { it == null })
    }

    @Test
    fun `nearest town within reach`() {
        val towns = Towns()
        towns.add("Alphaville", 47.0, 8.0)
        towns.add("Betatown", 47.0, 8.09)
        assertEquals("Alphaville", towns.nearest(47.0, 8.03))
        assertEquals("Betatown", towns.nearest(47.0, 8.11)) // in the cell next to it
        assertEquals(null, towns.nearest(48.0, 8.0))
    }

    @Test
    fun `reads the text format of osmium`() {
        val o = Opl.parse("n12 Tname=Caf%e9%%20%du%2c%Lac,amenity=cafe x8.5 y47.1234567")
        assertEquals(mapOf("name" to "Café du,Lac", "amenity" to "cafe"), o.tags)
        assertEquals(471234567 to 85000000, o.lat to o.lon)
        assertEquals(1, Opl.parse("w1 Thighway=road Nn1x8y47,n2xy").nodes!!.ids.size)
        assertEquals(listOf(5L to "outer"), Opl.parse("r1 Ttype=multipolygon Mw5@outer,n6@").members)
    }
}
