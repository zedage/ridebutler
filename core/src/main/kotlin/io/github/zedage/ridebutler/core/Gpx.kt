package io.github.zedage.ridebutler.core

import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2

/** A line to ride, with the distance from its start for every point. */
class Track(val name: String?, val points: List<LatLon>) {
    val distances = DoubleArray(points.size).also {
        for (i in 1 until points.size) it[i] = it[i - 1] + distanceM(points[i - 1], points[i])
    }
    val lengthM: Double get() = distances.lastOrNull() ?: 0.0

    /** Number of the point before a route metre, never the last one. */
    private fun before(m: Double) = distances.binarySearch(m).let { if (it >= 0) it else -it - 2 }.coerceIn(0, maxOf(0, points.size - 2))

    /** The point at a route metre. */
    fun at(m: Double): LatLon {
        val i = before(m)
        val a = points[i]
        val b = points.getOrElse(i + 1) { a }
        val length = distances.getOrElse(i + 1) { 0.0 } - distances[i]
        val t = if (length > 0) ((m - distances[i]) / length).coerceIn(0.0, 1.0) else 0.0
        return LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)
    }

    /** Direction of travel at a route metre, in degrees. */
    fun direction(m: Double): Double = before(m).let { bearing(points[it], points.getOrElse(it + 1) { _ -> points[it] }) }

    /** The part that includes both route metres. */
    fun part(fromM: Double, toM: Double): TrackPart {
        val first = distances.indexOfLast { it <= fromM }.coerceAtLeast(0)
        val last = distances.indexOfFirst { it >= toM }.let { if (it < 0) points.lastIndex else it }
        return if (first == 0 && last == points.lastIndex) TrackPart(this, 0.0) else TrackPart(Track(name, points.subList(first, last + 1)), distances[first])
    }
}

/** A part of a track that starts at the route metre [startM]. */
class TrackPart(val track: Track, val startM: Double)

class GpxException(val reason: Reason, cause: Throwable? = null) : Exception(reason.name, cause) {
    enum class Reason {
        /** Not XML or not GPX. */
        UNREADABLE,

        /** No track and no route with at least two points. */
        EMPTY,

        /** Only a route with a few via points: the roads between them are unknown. */
        ROUTE_WITHOUT_SHAPE,
    }
}

object Gpx {
    /** A route whose points are further apart than this on average does not describe the roads. */
    private const val MAX_ROUTE_SPACING_M = 500.0

    /** Reads all tracks. Without tracks, reads routes, including the shape points Garmin stores as gpxx:rpt. */
    fun read(input: InputStream): List<Track> {
        val handler = Handler()
        try {
            val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
            val reader = factory.newSAXParser().xmlReader
            reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
            reader.contentHandler = handler
            reader.entityResolver = handler
            reader.errorHandler = handler
            reader.parse(InputSource(input))
        } catch (e: SAXException) {
            throw GpxException(GpxException.Reason.UNREADABLE, e)
        }
        if (!handler.isGpx) throw GpxException(GpxException.Reason.UNREADABLE)
        val tracks = handler.tracks.filter { it.points.size >= 2 && it.lengthM > 0 }
        if (tracks.isNotEmpty()) return tracks
        val routes = handler.routes.filter { it.points.size >= 2 && it.lengthM > 0 }
        if (routes.isEmpty()) throw GpxException(GpxException.Reason.EMPTY)
        val shaped = routes.filter { it.lengthM / (it.points.size - 1) <= MAX_ROUTE_SPACING_M }
        if (shaped.isEmpty()) throw GpxException(GpxException.Reason.ROUTE_WITHOUT_SHAPE)
        return shaped
    }

    private class Handler : DefaultHandler2() {
        val tracks = mutableListOf<Track>()
        val routes = mutableListOf<Track>()
        var isGpx = false
        private var points = mutableListOf<LatLon>()
        private var name: String? = null
        private val path = ArrayDeque<String>()
        private val text = StringBuilder()

        // A GPX file never needs a DTD. Refusing it blocks entity expansion and outside files.
        override fun startDTD(name: String?, publicId: String?, systemId: String?) = throw SAXException("DTD not allowed")

        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            if (path.isEmpty()) isGpx = localName == "gpx"
            path.addLast(localName)
            text.clear()
            when (localName) {
                "trk", "rte" -> {
                    points = mutableListOf()
                    name = null
                }
                "trkpt", "rtept", "rpt" -> {
                    val lat = attributes.getValue("lat")?.toDoubleOrNull()
                    val lon = attributes.getValue("lon")?.toDoubleOrNull()
                    if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                        val p = LatLon(lat, lon)
                        if (points.lastOrNull() != p) points.add(p)
                    }
                }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            text.appendRange(ch, start, start + length)
        }

        override fun endElement(uri: String, localName: String, qName: String) {
            path.removeLast()
            when (localName) {
                "name" -> if (path.lastOrNull() == "trk" || path.lastOrNull() == "rte") {
                    name = text.toString().trim().ifEmpty { null }
                }
                "trk" -> tracks.add(Track(name, points))
                "rte" -> routes.add(Track(name, points))
            }
            text.clear()
        }
    }
}
