package io.github.zedage.ridebutler.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

const val EARTH_RADIUS_M = 6_371_008.8
const val METERS_PER_DEGREE = EARTH_RADIUS_M * PI / 180

/** Coordinates are stored as integers of 1e-7 degrees, like in OpenStreetMap (about 1 cm). */
const val E7 = 1e7

data class LatLon(val lat: Double, val lon: Double)

fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val rad = PI / 180
    val a = sin((lat2 - lat1) * rad / 2)
    val b = sin((lon2 - lon1) * rad / 2)
    return 2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(a * a + cos(lat1 * rad) * cos(lat2 * rad) * b * b)))
}

fun distanceM(a: LatLon, b: LatLon) = distanceM(a.lat, a.lon, b.lat, b.lon)

/** Direction from [a] to [b] in degrees, 0 is north and 90 is east. */
fun bearing(a: LatLon, b: LatLon) = (atan2((b.lon - a.lon) * cos(a.lat * PI / 180), b.lat - a.lat) * 180 / PI + 360) % 360

/** Angle between two lines in degrees, 0 to 90. It does not matter which way they are ridden. */
fun lineAngle(a: Double, b: Double) = (a - b).mod(180.0).let { min(it, 180 - it) }

/** Nearest point on a polyline: air distance to it and its position measured along the line. */
class Projection(val distanceM: Double, val offsetM: Double)

/** Projects a point onto the shape points [start, end) of a line. Flat maths, fine for lines of a few kilometres. */
fun project(lat: Double, lon: Double, lats: IntArray, lons: IntArray, start: Int, end: Int): Projection {
    val kx = METERS_PER_DEGREE * cos(lat * PI / 180)
    var best = Double.MAX_VALUE
    var bestOffset = 0.0
    var along = 0.0
    var ax = (lons[start] / E7 - lon) * kx
    var ay = (lats[start] / E7 - lat) * METERS_PER_DEGREE
    if (end - start == 1) return Projection(hypot(ax, ay), 0.0)
    for (i in start + 1 until end) {
        val bx = (lons[i] / E7 - lon) * kx
        val by = (lats[i] / E7 - lat) * METERS_PER_DEGREE
        val dx = bx - ax
        val dy = by - ay
        val len = hypot(dx, dy)
        val t = if (len == 0.0) 0.0 else (-(ax * dx + ay * dy) / (len * len)).coerceIn(0.0, 1.0)
        val d = hypot(ax + t * dx, ay + t * dy)
        if (d < best) {
            best = d
            bestOffset = along + t * len
        }
        along += len
        ax = bx
        ay = by
    }
    return Projection(best, bestOffset)
}
