package ro.garda

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Citirea comenzilor terminalului pentru alarmă și calendar (fără Android, ca să poată fi testată). */
object TermParse {
    class Alarm(val hour: Int, val minute: Int, val label: String)
    class Event(val start: Long, val end: Long, val allDay: Boolean, val title: String)

    private val TIME = Regex("""(\d{1,2}):(\d{2})""")
    private val DATE = Regex("""(\d{1,2})\.(\d{1,2})(?:\.(\d{4}))?""")
    private val LENGTH = Regex("""(\d{1,3})(m|min|h)""")

    private fun time(s: String): Pair<Int, Int>? {
        val m = TIME.matchEntire(s) ?: return null
        val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
        return if (h < 24 && min < 60) h to min else null
    }

    /** „7:30 Serviciu” sau „7 Serviciu”. */
    fun alarm(args: String): Alarm? {
        val words = args.trim().split(Regex("\\s+"))
        val first = words.first()
        val t = time(first) ?: first.toIntOrNull()?.takeIf { it in 0..23 }?.let { it to 0 } ?: return null
        return Alarm(t.first, t.second, words.drop(1).joinToString(" "))
    }

    /**
     * „[today|tomorrow|zi.lună[.an]] [oră:min [durată]] Titlu”. Fără dată = azi (sau mâine, dacă ora a trecut);
     * fără oră = toată ziua.
     */
    fun event(args: String, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): Event? {
        val words = args.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        if (words.isEmpty()) return null
        val cal = Calendar.getInstance(zone).apply { timeInMillis = now }
        val today = cal.clone() as Calendar
        var dated = false
        val w = words.first().lowercase(Locale.ROOT)
        val date = DATE.matchEntire(w)
        when {
            w == "today" || w == "azi" -> dated = true
            w == "tomorrow" || w == "maine" || w == "mâine" -> { cal.add(Calendar.DAY_OF_MONTH, 1); dated = true }
            date != null -> {
                val day = date.groupValues[1].toInt(); val month = date.groupValues[2].toInt()
                val year = date.groupValues[3].toIntOrNull()
                if (month !in 1..12) return null
                cal.isLenient = false
                cal.set(Calendar.DAY_OF_MONTH, 1)
                if (year != null) cal.set(Calendar.YEAR, year)
                cal.set(Calendar.MONTH, month - 1)
                if (day !in 1..cal.getActualMaximum(Calendar.DAY_OF_MONTH)) return null
                cal.set(Calendar.DAY_OF_MONTH, day)
                cal.timeInMillis // validare
                cal.isLenient = true
                // fără an și deja trecută: anul viitor
                if (year == null && cal.before(today) && !sameDay(cal, today)) cal.add(Calendar.YEAR, 1)
                dated = true
            }
        }
        if (dated) words.removeAt(0)

        val t = words.firstOrNull()?.let { time(it) }
        var minutes = 60
        if (t != null) {
            words.removeAt(0)
            words.firstOrNull()?.let { LENGTH.matchEntire(it.lowercase(Locale.ROOT)) }?.let {
                minutes = it.groupValues[1].toInt() * if (it.groupValues[2] == "h") 60 else 1
                words.removeAt(0)
            }
        }
        val title = words.joinToString(" ")
        if (title.isEmpty()) return null

        if (t == null) {
            // evenimentele de o zi se salvează la miezul nopții UTC
            val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear(); set(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
            }
            return Event(utc.timeInMillis, utc.timeInMillis + 86_400_000L, true, title)
        }
        cal.set(Calendar.HOUR_OF_DAY, t.first); cal.set(Calendar.MINUTE, t.second)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        if (!dated && cal.timeInMillis < now) cal.add(Calendar.DAY_OF_MONTH, 1)
        return Event(cal.timeInMillis, cal.timeInMillis + minutes * 60_000L, false, title)
    }

    private fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}
