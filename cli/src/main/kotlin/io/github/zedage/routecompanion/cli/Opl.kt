package io.github.zedage.routecompanion.cli

/** One line of the OPL text format of osmium (osmcode.org/opl-file-format). */
class OplObject(val type: Char, val id: Long, val tags: Map<String, String>, val lat: Int, val lon: Int, val nodes: OplNodes?, val members: List<Pair<Long, String>>)

/** Nodes of a way with coordinates in 1e-7 degrees. */
class OplNodes(val ids: LongArray, val lats: IntArray, val lons: IntArray)

object Opl {
    fun parse(line: String): OplObject {
        var tags = emptyMap<String, String>()
        var lat = 0
        var lon = 0
        var nodes: OplNodes? = null
        var members = emptyList<Pair<Long, String>>()
        val fields = line.split(' ')
        for (f in fields.drop(1)) {
            if (f.length < 2) continue
            val value = f.substring(1)
            when (f[0]) {
                'T' -> tags = value.split(',').associate { it.substringBefore('=').let(::unescape) to unescape(it.substringAfter('=')) }
                'x' -> lon = e7(value)
                'y' -> lat = e7(value)
                'N' -> nodes = nodes(value)
                'M' -> members = value.split(',').filter { it.startsWith("w") }
                    .map { it.substring(1).substringBefore('@').toLong() to unescape(it.substringAfter('@')) }
            }
        }
        return OplObject(line[0], fields[0].substring(1).toLong(), tags, lat, lon, nodes, members)
    }

    /** "n12x8.5y47.1,n13x...". Nodes without coordinates (outside the clipped area) are left out. */
    private fun nodes(value: String): OplNodes {
        val parts = value.split(',').filter { it.indexOf('x') in 1 until it.length - 1 && !it.endsWith("y") }
        val ids = LongArray(parts.size)
        val lats = IntArray(parts.size)
        val lons = IntArray(parts.size)
        parts.forEachIndexed { i, p ->
            val x = p.indexOf('x')
            val y = p.indexOf('y')
            ids[i] = p.substring(1, x).toLong()
            lons[i] = e7(p.substring(x + 1, y))
            lats[i] = e7(p.substring(y + 1))
        }
        return OplNodes(ids, lats, lons)
    }

    private fun e7(value: String) = Math.round(value.toDouble() * 1e7).toInt()

    /** Special characters are written as their hexadecimal code point between percent signs. */
    private fun unescape(s: String): String {
        if ('%' !in s) return s
        return Regex("%([0-9a-fA-F]+)%").replace(s) { m -> String(Character.toChars(m.groupValues[1].toInt(16))) }
    }
}
