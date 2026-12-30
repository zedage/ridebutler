package io.github.zedage.ridebutler.core

import io.github.zedage.ridebutler.core.OpeningHours.Days
import io.github.zedage.ridebutler.core.OpeningHours.Span
import io.github.zedage.ridebutler.core.OpeningHours.State
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class OpeningHoursTest {
    private fun at(text: String, day: Int, time: String) = assertNotNull(OpeningHours.parse(text), text).at(day, minute(time))
    private fun minute(time: String) = time.split(':').let { (h, m) -> h.toInt() * 60 + m.toInt() }
    private fun open(until: String) = State.Open(minute(until))
    private fun closed(day: Int, time: String) = State.Closed(day, minute(time))

    @Test
    fun `lunch and dinner with a break`() {
        val text = "Mo-Fr 11:00-14:00, 17:00-22:00; Sa,Su off"
        assertEquals(open("14:00"), at(text, 0, "11:00"))
        assertEquals(closed(0, "17:00"), at(text, 0, "14:00"))
        assertEquals(closed(1, "11:00"), at(text, 0, "22:30"))
        assertEquals(closed(0, "11:00"), at(text, 4, "23:00"))
        assertEquals(listOf(Days(0, 4, listOf(Span(660, 840), Span(1020, 1320))), Days(5, 6, emptyList())), OpeningHours.parse(text)?.days())
    }

    @Test
    fun `goes on after midnight, also from Sunday to Monday`() {
        val text = "Mo-Su 18:00-02:00"
        assertEquals(open("02:00"), at(text, 6, "23:00"))
        assertEquals(open("02:00"), at(text, 0, "01:59"))
        assertEquals(closed(0, "18:00"), at(text, 0, "02:00"))
        // The night belongs to the day before
        assertEquals(open("02:00"), at("Mo-Su 18:00-02:00; Mo off", 0, "01:00"))
        assertEquals(closed(1, "18:00"), at("Mo-Su 18:00-02:00; Mo off", 0, "19:00"))
        assertEquals(open("01:00"), at("Fr 20:00-25:00", 5, "00:30"))
    }

    @Test
    fun `always open`() {
        for (text in listOf("24/7", "Mo-Su 00:00-24:00", "00:00-24:00", "24/7; PH off")) assertEquals(State.Open(null), at(text, 3, "03:00"), text)
        assertEquals(State.Open(null), at("Mo-Fr 00:00-24:00", 0, "12:00"))
        assertEquals(open("00:00"), at("Mo-Fr 00:00-24:00", 4, "12:00"))
    }

    @Test
    fun `a later part replaces, a comma adds`() {
        assertEquals(closed(3, "10:00"), at("Mo-Su 10:00-22:00; We 10:00-12:00", 2, "13:00"))
        assertEquals(open("00:00"), at("Tu-Fr 11:00-14:00, Tu-Sa 17:00-24:00", 1, "18:00"))
        assertEquals(open("14:00"), at("Tu-Fr 11:00-14:00, Tu-Sa 17:00-24:00", 1, "12:00"))
        assertEquals(open("14:00"), at("Tu-Sa 12:00-14:00; Mo off, Tu-Su 17:30-23:00", 1, "13:00"))
        assertEquals(closed(5, "17:00"), at("Tu-Fr 11:00-14:00, Tu-Sa 17:00-24:00", 5, "12:00"))
    }

    @Test
    fun `closed on a day behind a comma`() = assertEquals(closed(3, "10:00"), at("Mo-Su 10:00-18:00, We off", 2, "12:00"))

    @Test
    fun `days in other forms`() {
        assertEquals(open("12:00"), at("Sa-Mo 10:00-12:00", 6, "11:00"))
        assertEquals(open("12:00"), at("Mo, We, Fr: 8:00 - 12:00", 2, "08:00"))
        assertEquals(open("12:00"), at("Mo-Fr,PH 08:00–12:00", 2, "08:00"))
        assertEquals(closed(2, "08:00"), at("We 08:00-12:00; PH 10:00-11:00", 3, "10:30"))
    }

    @Test
    fun `an end that nobody knows`() {
        assertEquals(State.Open(null), at("Mo-Su 17:00+", 0, "18:00"))
        assertEquals(State.Unknown, at("Mo-Su 17:00+", 0, "22:00"))
        assertEquals(State.Unknown, at("Mo-Su 17:00+", 1, "02:00"))
        assertEquals(closed(1, "17:00"), at("Mo-Su 17:00+", 1, "09:00"))
        assertEquals(open("22:00"), at("Mo-Su 17:00-22:00+", 0, "21:00"))
        assertEquals(State.Unknown, at("Mo-Su 17:00-22:00+", 0, "22:30"))
    }

    @Test
    fun `everything else is unknown and not guessed`() {
        val texts = listOf(
            "", "Dec-Feb We-Su 09:00-17:00", "Mo-Su sunrise-sunset", "SH off", "Mo-Fr 10:00-12:00; SH off", "Mo-Fr", "10:00", "Mo[1] 10:00-12:00",
            "\"by appointment\"", "Mo-Fr 10:00-12:00 \"call\"", "week 1-10 Mo 10:00-12:00", "Mo-Fr 10:00-12:00 || 13:00-14:00", "Mo-Fr 10:70-12:00",
            "PH off", "Mo-Fr 10-12", "Mo-Fr 10:00-12:00,", "Mo-", "-", "Mo-Fr 10:00-35:00", "Mo-Fr 11:00-14:00; Mo-Fr 17:00-22:00", "Mo-Fr 11:00-14:00; 17:00-22:00",
        )
        for (text in texts) assertNull(OpeningHours.parse(text), text)
    }

    @Test
    fun `closed for good`() = assertEquals(State.Closed(null, null), at("Mo-Su off", 0, "12:00"))
}
