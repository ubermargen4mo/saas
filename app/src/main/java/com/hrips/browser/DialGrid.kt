package com.hrips.browser

/** Размер значков ярлыков на главной. */
const val DIAL_SMALL = 0
const val DIAL_MEDIUM = 1
const val DIAL_LARGE = 2

/** Столбцы «по ширине окна» — только для планшета. */
const val DIAL_AUTO = 0
const val DIAL_PHONE_DEFAULT_COLS = 5

/** Что можно выбрать в настройках. */
internal val DIAL_PHONE_COLS = listOf(4, 5, 6)
internal val DIAL_TABLET_COLS = listOf(DIAL_AUTO, 5, 6, 7, 8)

internal fun dialColsOrDefault(cols: Int, tablet: Boolean): Int = when {
    tablet -> if (cols in DIAL_TABLET_COLS) cols else DIAL_AUTO
    else -> if (cols in DIAL_PHONE_COLS) cols else DIAL_PHONE_DEFAULT_COLS
}

/**
 * Раскладка ярлыков: [cols] в ряд, сторона значка [tileDp], [compact] — ячейка узкая, подпись мельче.
 * [rowGapDp] — расстояние между рядами, у мелких значков меньше.
 */
internal data class DialGrid(val cols: Int, val tileDp: Float, val compact: Boolean, val rowGapDp: Float)

private const val GAP = 8f
/** Поля ячейки вокруг значка (padding 4 dp с двух сторон). */
private const val CELL_PAD = 8f
private val PHONE_TILES = floatArrayOf(44f, 52f, 60f)
private val TABLET_TILES = floatArrayOf(60f, 72f, 84f)

/**
 * [innerDp] — ширина сетки без боковых полей. Выбранное число столбцов не превышается, но и не
 * втискивается силой: если окно слишком узкое, столбцов становится меньше, а значок не меньше 36 dp.
 */
internal fun dialGrid(innerDp: Float, wide: Boolean, cols: Int, size: Int): DialGrid {
    val inner = innerDp.coerceAtLeast(1f)
    fun fit(minCell: Float) = ((inner + GAP) / (minCell + GAP)).toInt().coerceAtLeast(1)
    val wanted = if (wide) {
        val c = dialColsOrDefault(cols, tablet = true)
        if (c == DIAL_AUTO) fit(96f) else c
    } else {
        dialColsOrDefault(cols, tablet = false)
    }
    val n = minOf(wanted, fit(if (wide) 64f else 52f)).coerceAtLeast(1)
    val cell = (inner - GAP * (n - 1)) / n
    val base = (if (wide) TABLET_TILES else PHONE_TILES)[size.coerceIn(DIAL_SMALL, DIAL_LARGE)]
    val tile = minOf(base, cell - CELL_PAD).coerceAtLeast(36f)
    return DialGrid(n, tile, compact = cell < 64f, rowGapDp = (tile * 0.24f).coerceIn(10f, 16f))
}
