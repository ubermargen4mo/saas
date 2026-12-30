package com.hrips.browser

import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryDaysTest {
    private val zone = ZoneId.of("Europe/Brussels")
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun sections(today: Long, vararg days: Long) =
        daySections(days.map { VisitDay(it, 1) }, today, Locale.forLanguageTag("ru"), zone).map { it.title to it.days.map(VisitDay::start) }

    @Test fun nearDaysStandApartAndTheRestGoByMonth() {
        val today = day(2026, 12, 30)
        assertEquals(
            listOf(
                null to listOf(today, day(2026, 12, 29)),
                "Декабрь" to listOf(day(2026, 12, 28), day(2026, 12, 1)),
                "Ноябрь" to listOf(day(2026, 11, 30)),
                "Декабрь 2025" to listOf(day(2025, 12, 31)),
            ),
            sections(today, today, day(2026, 12, 29), day(2026, 12, 28), day(2026, 12, 1), day(2026, 11, 30), day(2025, 12, 31)),
        )
    }

    /** После перевода часов вчерашний день на 23 или 25 часов раньше, но это всё равно вчера. */
    @Test fun yesterdaySurvivesClockChange() {
        val spring = day(2026, 3, 30)
        assertEquals(listOf(null to listOf(day(2026, 3, 29)), "Март" to listOf(day(2026, 3, 28))), sections(spring, day(2026, 3, 29), day(2026, 3, 28)))
        val autumn = day(2026, 10, 26)
        assertEquals(listOf(null to listOf(day(2026, 10, 25)), "Октябрь" to listOf(day(2026, 10, 24))), sections(autumn, day(2026, 10, 25), day(2026, 10, 24)))
    }

    @Test fun yearIsWrittenOnlyWhenItDiffers() {
        assertEquals(listOf(null to listOf(day(2026, 12, 31)), "Декабрь 2026" to listOf(day(2026, 12, 30))), sections(day(2027, 1, 1), day(2026, 12, 31), day(2026, 12, 30)))
    }
}
