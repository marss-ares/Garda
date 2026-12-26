package ro.garda

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class TermParseTest {
    private val zone = TimeZone.getTimeZone("Europe/Chisinau")
    private fun fmt(t: Long, z: TimeZone = zone) = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = z }.format(Date(t))
    // „acum” = 26 decembrie 2026, 15:00
    private val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).apply { timeZone = zone }.parse("2026-12-26 15:00")!!.time
    private fun ev(s: String) = TermParse.event(s, now, zone)

    @Test fun alarm() {
        val a = TermParse.alarm("7:30 Work shift")!!
        assertEquals(7, a.hour); assertEquals(30, a.minute); assertEquals("Work shift", a.label)
        assertEquals(6, TermParse.alarm("6")!!.hour)
        assertNull(TermParse.alarm("25:00"))
        assertNull(TermParse.alarm("7:75"))
        assertNull(TermParse.alarm(""))
    }

    @Test fun events() {
        assertEquals("2026-12-27 14:00", fmt(ev("tomorrow 14:00 Dentist")!!.start))
        assertEquals("Dentist", ev("tomorrow 14:00 Dentist")!!.title)
        val long = ev("today 18:30 2h Football with friends")!!
        assertEquals(2 * 3_600_000L, long.end - long.start)
        assertEquals("Football with friends", long.title)
        // fără dată: ora trecută = mâine
        assertEquals("2026-12-27 09:00", fmt(ev("9:00 Run")!!.start))
        assertEquals("2026-12-26 20:00", fmt(ev("20:00 Film")!!.start))
        // dată fără an, deja trecută = anul viitor
        assertEquals("2027-03-05 10:00", fmt(ev("5.03 10:00 Bank")!!.start))
        val day = ev("31.12 New Year party")!!
        assertTrue(day.allDay)
        assertEquals("2026-12-31 00:00", fmt(day.start, TimeZone.getTimeZone("UTC")))
        assertNull(ev("31.02 Nothing"))
        assertNull(ev("tomorrow 14:00"))
        assertNull(ev(""))
    }
}
