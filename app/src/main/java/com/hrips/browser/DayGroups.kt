package com.hrips.browser

import java.util.Calendar

internal class DaySpan(val start: Long, val end: Long)

/** Границы суток через календарь: в дни перевода часов сутки длятся 23 или 25 часов. */
internal fun daySpan(time: Long): DaySpan = Calendar.getInstance().run {
    timeInMillis = time
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    val start = timeInMillis
    add(Calendar.DAY_OF_YEAR, 1)
    DaySpan(start, timeInMillis)
}

/** Соседние записи одного дня. Календарь нужен один раз на день, а не на каждую запись. */
internal fun <T> groupByDay(items: List<T>, time: (T) -> Long): List<Pair<Long, List<T>>> {
    val out = ArrayList<Pair<Long, MutableList<T>>>()
    var span: DaySpan? = null
    for (item in items) {
        val t = time(item)
        val current = span
        if (current != null && t >= current.start && t < current.end) {
            out.last().second.add(item)
        } else {
            val next = daySpan(t)
            span = next
            out.add(next.start to mutableListOf(item))
        }
    }
    return out
}
