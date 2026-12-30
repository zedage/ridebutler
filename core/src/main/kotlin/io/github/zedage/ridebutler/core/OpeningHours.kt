package io.github.zedage.ridebutler.core

/**
 * Opening hours of a normal week, read from the tag of OpenStreetMap. Days count from 0 (Monday), times in minutes from midnight.
 *
 * Only what is certain: [parse] gives null for everything else, such as seasons, sunset, school holidays or comments. Public holidays are
 * left out, because the phone does not know them.
 */
class OpeningHours private constructor(private val week: List<List<Span>>) {
    /** Open from [from] to [to], which is above [DAY] after midnight. With [isOpenEnd] it may be longer, without a [to] nobody knows the end. */
    data class Span(val from: Int, val to: Int?, val isOpenEnd: Boolean = false)

    /** The same hours on all days from [first] to [last]. No [spans]: closed. */
    data class Days(val first: Int, val last: Int, val spans: List<Span>)

    sealed interface State {
        /** Null: always open, or longer than a day. */
        data class Open(val until: Int?) : State

        /** Opens on [day] at [minute]. Null: not in a normal week. */
        data class Closed(val day: Int?, val minute: Int?) : State

        /** After the end that nobody knows. */
        data object Unknown : State
    }

    val isAlways get() = week.all { spans -> spans.any { it.from == 0 && it.to == DAY } }

    fun days(): List<Days> {
        val result = ArrayList<Days>()
        for (day in 0..6) {
            val last = result.lastOrNull()
            if (last != null && last.spans == week[day]) result[result.lastIndex] = last.copy(last = day) else result.add(Days(day, day, week[day]))
        }
        return result
    }

    fun at(day: Int, minute: Int): State {
        if (isAlways) return State.Open(null)
        val now = WEEK + day * DAY + minute
        // The week before and after too: Sunday goes on into Monday
        val spans = (-1..1).flatMap { w -> week.flatMapIndexed { d, list -> list.map { (WEEK * (w + 1) + d * DAY) to it } } }
        var end = spans.filter { (start, s) -> s.to != null && now >= start + s.from && now < start + s.to }.maxOfOrNull { (start, s) -> start + s.to!! }
        if (end != null) {
            while (true) end = spans.filter { (start, s) -> s.to != null && start + s.from <= end!! && start + s.to > end!! }.maxOfOrNull { (start, s) -> start + s.to!! } ?: break
            return State.Open(if (end!! - now > DAY) null else end!! % DAY)
        }
        for ((start, s) in spans) {
            if (!s.isOpenEnd) continue
            val from = start + s.from
            if (s.to == null && now >= from && now < from + SURELY_OPEN) return State.Open(null)
            if (now >= start + (s.to ?: s.from) && now < start + DAY + LATEST) return State.Unknown
        }
        val next = spans.map { (start, s) -> start + s.from }.filter { it > now }.minOrNull() ?: return State.Closed(null, null)
        return State.Closed(next / DAY % 7, next % DAY)
    }

    /** Reads one part between two semicolons. Several groups of days in it add up. */
    private class Reader(private val tokens: List<String>) {
        private var at = 0
        private val next get() = tokens.getOrNull(at)

        /** Hours without days, such as the second part of "Mo-Fr 11:00-14:00; 17:00-22:00". */
        val isWithoutDays = tokens.first().first().isDigit()

        /** Days with their hours, null if unknown. An empty list of days: only holidays. */
        fun read(): List<Pair<Set<Int>, List<Span>>>? {
            if (tokens == listOf(ALWAYS)) return listOf(ALL to listOf(Span(0, DAY)))
            val result = ArrayList<Pair<Set<Int>, List<Span>>>()
            do {
                val days = days() ?: return null
                val hours = hours() ?: return null
                result.add(days to hours)
            } while (skip(","))
            return result.takeIf { at == tokens.size }
        }

        private fun skip(token: String) = (next == token).also { if (it) at++ }

        private fun days(): Set<Int>? {
            if (next !in NAMES && next != HOLIDAY) return ALL
            val days = HashSet<Int>()
            do {
                if (skip(HOLIDAY)) continue
                val from = NAMES.indexOf(next).also { at++ }
                if (from < 0) return null
                if (!skip("-")) {
                    days.add(from)
                    continue
                }
                val to = NAMES.indexOf(next).also { at++ }
                if (to < 0) return null
                var day = from
                while (day != to) days.add(day).also { day = (day + 1) % 7 }
                days.add(to)
            } while (skip(","))
            skip(":")
            return days
        }

        private fun hours(): List<Span>? {
            if (skip("off") || skip("closed")) return emptyList()
            val spans = ArrayList<Span>()
            do {
                val from = time()?.takeIf { it < DAY } ?: return null
                if (skip("+")) {
                    spans.add(Span(from, null, true))
                    continue
                }
                if (!skip("-")) return null
                val to = time() ?: return null
                spans.add(Span(from, if (to <= from) to + DAY else to, skip("+")))
                // A comma before a day belongs to the next group
            } while (next == "," && tokens.getOrNull(at + 1)?.first()?.isDigit() == true && skip(","))
            skip("open")
            return spans.sortedBy { it.from }
        }

        private fun time(): Int? {
            val (hour, minute) = next?.split(':')?.takeIf { it.size == 2 }?.map { it.toIntOrNull() ?: return null } ?: return null
            at++
            return (hour * 60 + minute).takeIf { minute < 60 && it <= DAY + LATEST }
        }
    }

    companion object {
        const val DAY = 24 * 60
        private const val WEEK = 7 * DAY

        /** Without a known end: so long after the beginning it is open for sure, and in the night at this time closed. */
        private const val SURELY_OPEN = 2 * 60
        private const val LATEST = 5 * 60

        private const val ALWAYS = "24/7"
        private const val HOLIDAY = "PH"
        private val NAMES = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
        private val ALL = (0..6).toSet()
        private val TOKEN = Regex("\\s*(24/7|PH|Mo|Tu|We|Th|Fr|Sa|Su|\\d{1,2}:\\d{2}|off|closed|open|[-,+:])\\s*")

        fun parse(text: String): OpeningHours? {
            val week = MutableList(7) { emptyList<Span>() }
            var isEmpty = true
            val earlier = HashSet<Set<Int>>()
            for (part in text.replace('–', '-').split(';')) {
                if (part.isBlank()) continue
                val reader = Reader(tokens(part) ?: return null)
                // Behind other days nobody knows which days are meant
                if (reader.isWithoutDays && !isEmpty) return null
                val groups = reader.read() ?: return null
                for ((i, group) in groups.withIndex()) {
                    val (days, hours) = group
                    // Behind a semicolon it replaces, behind a comma it adds. The same days twice: many mean both, nobody knows.
                    val adds = i > 0 && hours.isNotEmpty()
                    if (days.isNotEmpty() && hours.isNotEmpty() && !earlier.add(days) && !adds) return null
                    for (day in days) {
                        week[day] = if (adds) (week[day] + hours).sortedBy { it.from } else hours
                        isEmpty = false
                    }
                }
            }
            return if (isEmpty) null else OpeningHours(week)
        }

        private fun tokens(part: String): List<String>? {
            val tokens = ArrayList<String>()
            var at = 0
            while (at < part.length) {
                val token = TOKEN.matchAt(part, at) ?: return null
                tokens.add(token.groupValues[1])
                at = token.range.last + 1
            }
            return tokens
        }
    }
}
