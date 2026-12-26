package com.hrips.browser

/** Размер содержимого JSON-строки для android.util.JsonWriter (кавычки учитываются в метаданных). */
internal fun escapedSize(value: String): Long {
    var bytes = 0L
    var i = 0
    while (i < value.length) {
        val c = value[i++]
        bytes += when {
            c == '"' || c == '\\' || c == '\b' || c == '\u000C' || c == '\n' || c == '\r' || c == '\t' -> 2L
            c < ' ' || c == '\u2028' || c == '\u2029' -> 6L
            c.code < 128 -> 1L
            c.code < 2048 -> 2L
            c.isHighSurrogate() && i < value.length && value[i].isLowSurrogate() -> { i++; 4L }
            else -> 3L
        }
    }
    return bytes
}

/** Сначала все ссылки и заголовки, затем состояние текущей страницы и максимум остальных страниц. */
internal fun fitTabStates(list: List<TabSnap>, selected: Int, maxBytes: Long): List<String?> {
    val states = list.mapTo(ArrayList()) { it.state }
    // Обычный случай: даже худшее экранирование укладывается. Не сканируем мегабайты Gecko при каждом сохранении.
    val overhead = 128L + list.size * 64L
    val units = list.sumOf { it.url.length.toLong() + minOf(it.title.length, 200) + it.id.length + (it.state?.length ?: 0) }
    if (overhead + 6L * units <= maxBytes) return states
    val budget = maxBytes - overhead - list.sumOf { escapedSize(it.url) + escapedSize(it.title.take(200)) + escapedSize(it.id) }
    val sizes = LongArray(list.size) { states[it]?.let(::escapedSize) ?: 0L }
    var total = sizes.sum()
    if (total <= budget) return states
    if (selected in sizes.indices && sizes[selected] > budget) {
        total -= sizes[selected]
        sizes[selected] = 0
        states[selected] = null
    }
    for (i in sizes.indices.sortedByDescending { sizes[it] }) {
        if (total <= budget) break
        if (i == selected || sizes[i] == 0L) continue
        total -= sizes[i]
        states[i] = null
    }
    return states
}
