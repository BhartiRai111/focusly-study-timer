package app.focusly

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class StatsTest {
    private val utc = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 17)

    private fun session(day: LocalDate, seconds: Int, subject: String = "Maths") = StudySession(
        subject = subject,
        startedAt = day.atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli(),
        seconds = seconds,
        completed = true,
    )

    @Test fun streakCountsConsecutiveDaysAndSkipsEmptyToday() {
        val s = listOf(session(today.minusDays(1), 600), session(today.minusDays(2), 600), session(today.minusDays(4), 600))
        assertEquals(2, Stats.streak(s, today, utc))
    }

    @Test fun streakIgnoresSessionsUnderOneMinute() {
        assertEquals(0, Stats.streak(listOf(session(today, 30)), today, utc))
    }

    @Test fun lastDaysHasNEntriesEndingToday() {
        val d = Stats.lastDays(listOf(session(today, 1800)), 7, today, utc)
        assertEquals(7, d.size)
        assertEquals(today to 30, d.last())
    }

    @Test fun bySubjectSortsDescending() {
        val s = listOf(session(today, 600, "A"), session(today, 1200, "B"))
        assertEquals(listOf("B" to 20, "A" to 10), Stats.bySubject(s))
    }
}
