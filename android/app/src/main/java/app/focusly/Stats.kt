package app.focusly

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Pure functions so they are easy to unit test. */
object Stats {
    private fun dayOf(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    fun minutesOn(sessions: List<StudySession>, day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Int =
        sessions.filter { dayOf(it.startedAt, zone) == day }.sumOf { it.seconds } / 60

    fun lastDays(
        sessions: List<StudySession>,
        n: Int,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Pair<LocalDate, Int>> =
        (n - 1 downTo 0).map { today.minusDays(it.toLong()) }.map { it to minutesOn(sessions, it, zone) }

    fun bySubject(sessions: List<StudySession>): List<Pair<String, Int>> =
        sessions.groupBy { it.subject }
            .map { (k, v) -> k to v.sumOf { it.seconds } / 60 }
            .sortedByDescending { it.second }

    /** Consecutive days with at least one minute studied. Today may still be empty without breaking the streak. */
    fun streak(
        sessions: List<StudySession>,
        today: LocalDate = LocalDate.now(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Int {
        val days = sessions.filter { it.seconds >= 60 }.map { dayOf(it.startedAt, zone) }.toSet()
        var d = if (today in days) today else today.minusDays(1)
        var n = 0
        while (d in days) {
            n++
            d = d.minusDays(1)
        }
        return n
    }
}

fun formatClock(totalSec: Int): String = "%02d:%02d".format(totalSec / 60, totalSec % 60)

fun formatMinutes(min: Int): String = if (min >= 60) "${min / 60}h ${min % 60}m" else "${min}m"
