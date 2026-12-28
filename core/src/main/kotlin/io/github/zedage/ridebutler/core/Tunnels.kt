package io.github.zedage.ridebutler.core

import java.io.IOException
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.tan

/** A part of a track inside a tunnel, in route metres. */
class Tunnel(val fromM: Double, val toM: Double)

/**
 * Finds the tunnels of a track in the map tiles, because the road files do not know them. [tile] gives an unpacked vector
 * tile of zoom, x and y, such as [MapTiles.tile].
 */
class Tunnels(private val tile: (Int, Int, Int) -> ByteArray?) {
    /** Straight pieces of road in one tile. Positions in tile widths of the whole world. */
    private class Roads(val lines: List<Line>)

    private class Line(val isTunnel: Boolean, val xs: DoubleArray, val ys: DoubleArray)

    private val known = HashMap<Pair<Int, Int>, Roads>()

    /** The tunnels between two route metres, in order. One that goes on after [toM] ends there. */
    fun along(track: Track, fromM: Double, toM: Double): List<Tunnel> {
        val end = minOf(toM, track.lengthM)
        val result = ArrayList<Tunnel>()
        var start = -1.0
        var last = 0.0
        fun close() {
            if (start >= 0 && last - start >= MIN_LENGTH_M) result.add(Tunnel(start, last))
            start = -1.0
        }
        var m = maxOf(0.0, fromM)
        while (m <= end) {
            if (isTunnel(track.at(m), track.direction(m))) {
                if (start < 0) start = m
                last = m
            } else if (start >= 0 && m - last > MAX_GAP_M) {
                close()
            }
            m += STEP_M
        }
        close()
        return result
    }

    /** The nearest road in this direction is in a tunnel. Roads across, above or below, do not count. */
    private fun isTunnel(at: LatLon, direction: Double): Boolean {
        val x = (at.lon + 180) / 360 * TILES
        val y = (1 - ln(tan(at.lat * PI / 180) + 1 / cos(at.lat * PI / 180)) / PI) / 2 * TILES
        val metres = 2 * PI * EARTH_RADIUS_M * cos(at.lat * PI / 180) / TILES
        val key = floor(x).toInt() to floor(y).toInt()
        val roads = known.getOrPut(key) { Roads(tile(ZOOM, key.first, key.second)?.let { read(it, key.first, key.second) }.orEmpty()) }
        var tunnel = MAX_BESIDE_M
        var open = Double.MAX_VALUE
        for (line in roads.lines) for (i in 1 until line.xs.size) {
            val ax = (line.xs[i - 1] - x) * metres
            val ay = (line.ys[i - 1] - y) * metres
            val dx = (line.xs[i] - line.xs[i - 1]) * metres
            val dy = (line.ys[i] - line.ys[i - 1]) * metres
            val length = hypot(dx, dy)
            if (length == 0.0) continue
            val t = (-(ax * dx + ay * dy) / (length * length)).coerceIn(0.0, 1.0)
            val distance = hypot(ax + t * dx, ay + t * dy)
            if (distance > MAX_BESIDE_M) continue
            // y of the tiles points south
            if (lineAngle(Math.toDegrees(atan2(dx, -dy)), direction) > MAX_ANGLE) continue
            if (line.isTunnel) tunnel = minOf(tunnel, distance) else open = minOf(open, distance)
        }
        return tunnel < MAX_BESIDE_M && tunnel <= open
    }

    /** The roads for cars in a tile. https://github.com/mapbox/vector-tile-spec/tree/master/2.1 */
    private fun read(bytes: ByteArray, tileX: Int, tileY: Int): List<Line> = try {
        val result = ArrayList<Line>()
        Message(bytes).forEach { field, _, layer -> if (field == 3 && layer != null) readLayer(layer, tileX, tileY, result) }
        result
    } catch (e: IndexOutOfBoundsException) {
        throw IOException("Damaged map tile", e)
    }

    private fun readLayer(layer: Message, tileX: Int, tileY: Int, result: MutableList<Line>) {
        var name = ""
        var extent = 4096.0
        val keys = ArrayList<String>()
        val texts = ArrayList<String?>()
        val flags = ArrayList<Boolean>()
        val features = ArrayList<Message>()
        layer.forEach { field, number, part ->
            when (field) {
                1 -> name = part!!.text()
                2 -> features.add(part!!)
                3 -> keys.add(part!!.text())
                4 -> {
                    var text: String? = null
                    var flag = false
                    part!!.forEach { type, value, content -> if (type == 1) text = content!!.text() else if (type == 7) flag = value != 0L }
                    texts.add(text)
                    flags.add(flag)
                }
                5 -> extent = number.toDouble()
            }
        }
        if (name != "roads") return
        val kind = keys.indexOf("kind")
        val tunnel = keys.indexOf("is_tunnel")
        for (feature in features) {
            var isRoad = false
            var isTunnel = false
            var geometry: Message? = null
            feature.forEach { field, _, part ->
                if (field == 2) {
                    val tags = part!!.numbers()
                    for (i in 0 until tags.size - 1 step 2) {
                        if (tags[i].toInt() == kind) isRoad = texts[tags[i + 1].toInt()] in KINDS
                        if (tags[i].toInt() == tunnel) isTunnel = flags[tags[i + 1].toInt()]
                    }
                } else if (field == 4) {
                    geometry = part
                }
            }
            if (isRoad) geometry?.numbers()?.let { readLines(it, isTunnel, extent, tileX, tileY, result) }
        }
    }

    private fun readLines(commands: LongArray, isTunnel: Boolean, extent: Double, tileX: Int, tileY: Int, result: MutableList<Line>) {
        var x = 0L
        var y = 0L
        val xs = ArrayList<Double>()
        val ys = ArrayList<Double>()
        fun close() {
            if (xs.size > 1) result.add(Line(isTunnel, xs.toDoubleArray(), ys.toDoubleArray()))
            xs.clear()
            ys.clear()
        }
        var i = 0
        while (i < commands.size) {
            val command = (commands[i] and 7).toInt()
            val count = (commands[i] shr 3).toInt()
            i++
            if (command != MOVE && command != LINE) continue
            repeat(count) {
                if (command == MOVE) close()
                x += unzigzag(commands[i++])
                y += unzigzag(commands[i++])
                xs.add(tileX + x / extent)
                ys.add(tileY + y / extent)
            }
        }
        close()
    }

    private fun unzigzag(v: Long) = (v ushr 1) xor -(v and 1)

    /** A part of a protobuf message. */
    private class Message(private val bytes: ByteArray, private var at: Int = 0, private val end: Int = bytes.size) {
        /** Gives number, value and content of each field. The content is null for plain numbers. */
        inline fun forEach(use: (Int, Long, Message?) -> Unit) {
            while (at < end) {
                val key = number().toInt()
                when (key and 7) {
                    0 -> use(key ushr 3, number(), null)
                    1 -> at += 8
                    2 -> {
                        val length = number().toInt()
                        if (length < 0 || length > end - at) throw IndexOutOfBoundsException()
                        use(key ushr 3, 0, Message(bytes, at, at + length))
                        at += length
                    }
                    5 -> at += 4
                    else -> throw IndexOutOfBoundsException()
                }
            }
        }

        fun numbers(): LongArray {
            val result = ArrayList<Long>()
            while (at < end) result.add(number())
            return result.toLongArray()
        }

        fun text() = String(bytes, at, end - at, Charsets.UTF_8)

        private fun number(): Long {
            var value = 0L
            var shift = 0
            while (true) {
                val b = bytes[at++].toInt()
                value = value or ((b and 127).toLong() shl shift)
                if (b >= 0) return value
                shift += 7
            }
        }
    }

    private companion object {
        /** The largest zoom of the map files: all roads are in it. */
        const val ZOOM = 14
        const val TILES = 1 shl ZOOM
        const val STEP_M = 10.0
        const val MAX_BESIDE_M = 30.0
        const val MAX_ANGLE = 30.0
        const val MIN_LENGTH_M = 30.0

        /** GPS needs some seconds after a tunnel: two of them with a short piece outside are one. */
        const val MAX_GAP_M = 150.0
        const val MOVE = 1
        const val LINE = 2
        val KINDS = setOf("highway", "major_road", "minor_road")
    }
}
