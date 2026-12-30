package com.hrips.browser

import java.util.Calendar
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class DayGroupsTest {
    private val saved = TimeZone.getDefault()

    @Before fun zone() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Brussels"))
    @After fun restore() = TimeZone.setDefault(saved)

    /** Прежний способ: отдельный календарь на каждую запись. */
    private fun reference(times: List<Long>): List<Pair<Long, List<Long>>> {
        val out = ArrayList<Pair<Long, MutableList<Long>>>()
        for (t in times) {
            val day = daySpan(t).start
            if (out.lastOrNull()?.first == day) out.last().second.add(t) else out.add(day to mutableListOf(t))
        }
        return out
    }

    @Test fun `groups match the per-entry calendar across clock changes`() {
        val end = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 25, 12, 0) }.timeInMillis
        val times = List(20_000) { end - it * 1_620_000L }
        assertEquals(reference(times), groupByDay(times) { it })
    }

    @Test fun `a day with a clock change keeps its real length`() {
        val spring = Calendar.getInstance().apply { clear(); set(2026, Calendar.MARCH, 29, 12, 0) }.timeInMillis
        val autumn = Calendar.getInstance().apply { clear(); set(2026, Calendar.OCTOBER, 25, 12, 0) }.timeInMillis
        assertEquals(23 * 3_600_000L, daySpan(spring).let { it.end - it.start })
        assertEquals(25 * 3_600_000L, daySpan(autumn).let { it.end - it.start })
    }

    /** Долгая загрузка начата раньше, а закончена позже: день не должен повториться, иначе ключи списка совпадут. */
    @Test fun `downloads are grouped by the day they finished`() {
        fun at(day: Int, hour: Int) = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, day, hour, 0) }.timeInMillis
        val times = listOf(at(30, 9), at(29, 12), 0L, at(30, 11), at(29, 20))
        assertEquals(
            listOf(at(30, 0) to listOf(at(30, 11), at(30, 9)), at(29, 0) to listOf(at(29, 20), at(29, 12)), null to listOf(0L)),
            downloadDays(times) { it },
        )
        assertEquals(emptyList<Pair<Long?, List<Long>>>(), downloadDays(emptyList<Long>()) { it })
    }

    @Test fun `empty history has no groups`() {
        assertEquals(emptyList<Pair<Long, List<Long>>>(), groupByDay(emptyList<Long>()) { it })
    }
}
