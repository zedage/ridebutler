package io.github.zedage.routecompanion.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GpxTest {
    private fun read(body: String) = Gpx.read("<gpx xmlns=\"http://www.topografix.com/GPX/1/1\">$body</gpx>".byteInputStream())
    private fun reason(xml: String) = assertFailsWith<GpxException> { Gpx.read(xml.byteInputStream()) }.reason

    @Test
    fun `reads tracks with their names and joins segments`() {
        val tracks = read(
            """<metadata><name>file</name></metadata>
            <trk><name>Day 1</name><trkseg><trkpt lat="40" lon="-30"><name>x</name></trkpt><trkpt lat="40.01" lon="-30"/></trkseg>
            <trkseg><trkpt lat="40.02" lon="-30"/></trkseg></trk>
            <trk><trkseg><trkpt lat="40" lon="-30"/><trkpt lat="41" lon="-30"/></trkseg></trk>""",
        )
        assertEquals(listOf("Day 1", null), tracks.map { it.name })
        assertEquals(3, tracks[0].points.size)
        assertEquals(2224.0, tracks[0].lengthM, 1.0)
    }

    @Test
    fun `reads the shape points of Garmin routes`() {
        val tracks = read(
            """<rte><name>R</name><rtept lat="40" lon="-30"><extensions>
            <gpxx:RoutePointExtension xmlns:gpxx="http://www.garmin.com/xmlschemas/GpxExtensions/v3">
            <gpxx:rpt lat="40.002" lon="-30"/><gpxx:rpt lat="40.004" lon="-30"/></gpxx:RoutePointExtension></extensions></rtept>
            <rtept lat="40.006" lon="-30"/></rte>""",
        )
        assertEquals(4, tracks.single().points.size)
        assertEquals("R", tracks.single().name)
    }

    @Test
    fun `refuses what cannot be measured`() {
        val start = "<gpx xmlns=\"http://www.topografix.com/GPX/1/1\">"
        assertEquals(
            GpxException.Reason.ROUTE_WITHOUT_SHAPE,
            reason("$start<rte><rtept lat=\"40\" lon=\"-30\"/><rtept lat=\"41\" lon=\"-30\"/></rte></gpx>"),
        )
        assertEquals(GpxException.Reason.EMPTY, reason("$start</gpx>"))
        assertEquals(GpxException.Reason.UNREADABLE, reason("<html/>"))
        assertEquals(GpxException.Reason.UNREADABLE, reason("not xml"))
        assertEquals(GpxException.Reason.UNREADABLE, reason("<!DOCTYPE gpx [<!ENTITY a \"b\">]>$start</gpx>"))
    }
}
