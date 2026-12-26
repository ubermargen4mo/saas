package com.hrips.browser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/** Ширина сетки в «эталонном» окне для превью: телефон 411 dp, планшет — сетка упирается в 880 dp. */
private const val PHONE_INNER = 411f - 32f
private const val TABLET_INNER = 880f - 32f

/**
 * «Ярлыки»: телефон или планшет и живое превью сетки. Настройки у телефона и планшета свои: на складном или
 * при смене окна главная сама берёт нужные.
 */
@Composable
internal fun DialPreviewCard(store: Store, shape: Shape, tablet: Boolean, onTablet: (Boolean) -> Unit) {
    val wideNow = isWideWindow()
    LookCard(shape, "Ярлыки", if (tablet == wideNow) "Настройки для этого устройства" else "Сохранится для другого размера окна") {
        TileSwitcher(
            options = listOf(false to "Телефон", true to "Планшет"),
            selected = tablet,
            onSelect = onTablet,
            description = { null },
            idleBg = lookIdle(),
        )
        DialGridMock(
            tablet,
            if (tablet) store.dialTabletCols else store.dialPhoneCols,
            if (tablet) store.dialTabletSize else store.dialPhoneSize,
        )
    }
}

@Composable
internal fun DialColsCard(store: Store, shape: Shape, tablet: Boolean) {
    val cols = if (tablet) store.dialTabletCols else store.dialPhoneCols
    LookCard(
        shape, "Ярлыков в ряд",
        if (cols == DIAL_AUTO) "Столько, сколько помещается по ширине окна" else "Если хватает ширины окна",
    ) {
        TileSwitcher(
            options = (if (tablet) DIAL_TABLET_COLS else DIAL_PHONE_COLS).map { it to if (it == DIAL_AUTO) "Авто" else "$it" },
            selected = cols,
            onSelect = { store.updateDialCols(tablet, it) },
            description = { null },
            idleBg = lookIdle(),
        )
    }
}

@Composable
internal fun DialSizeCard(store: Store, shape: Shape, tablet: Boolean) {
    LookCard(shape, "Размер значков") {
        TileSwitcher(
            options = listOf(DIAL_SMALL to "Мелкие", DIAL_MEDIUM to "Средние", DIAL_LARGE to "Крупные"),
            selected = if (tablet) store.dialTabletSize else store.dialPhoneSize,
            onSelect = { store.updateDialSize(tablet, it) },
            description = { null },
            idleBg = lookIdle(),
        )
    }
}

/** Кусок главной в масштабе: два ряда значков с подписями, посчитанные той же [dialGrid], что и сама главная. */
@Composable
private fun DialGridMock(tablet: Boolean, cols: Int, iconSize: Int) {
    val cs = MaterialTheme.colorScheme
    val inner = if (tablet) TABLET_INNER else PHONE_INNER
    val grid = dialGrid(inner, tablet, cols, iconSize)
    val tile by animateFloatAsState(grid.tileDp, label = "mockTile")
    val fills = listOf(cs.primaryContainer, cs.tertiaryContainer, cs.secondaryContainer, cs.primary, cs.tertiary)
    val label = cs.onSurfaceVariant.copy(alpha = 0.35f)
    val add = cs.onSurfaceVariant.copy(alpha = 0.18f)
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cs.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 18.dp)) {
            // Высота в эталонных dp: два ряда (значок + отступ + подпись) и промежуток между ними.
            val rowH = tile + 8f + 10f
            val totalH = rowH * 2 + grid.rowGapDp
            Canvas(Modifier.fillMaxWidth().height(if (tablet) 96.dp else 150.dp)) {
                val side = 16.dp.toPx()
                val k = minOf((size.width - 2 * side) / inner, size.height / totalH)
                val gridW = inner * k
                val x0 = (size.width - gridW) / 2f
                val y0 = (size.height - totalH * k) / 2f
                val n = grid.cols
                val cell = (inner - 8f * (n - 1)) / n
                for (row in 0 until 2) for (c in 0 until n) {
                    val i = row * n + c
                    val cx = x0 + (c * (cell + 8f) + cell / 2f) * k
                    val top = y0 + row * (rowH + grid.rowGapDp) * k
                    val t = tile * k
                    val last = row == 1 && c == n - 1
                    drawRoundRect(
                        color = if (last) add else fills[i % fills.size],
                        topLeft = Offset(cx - t / 2f, top),
                        size = Size(t, t),
                        cornerRadius = CornerRadius(t * 0.38f),
                    )
                    val lw = minOf(cell * 0.7f, tile * 1.1f) * k
                    drawRoundRect(
                        color = label,
                        topLeft = Offset(cx - lw / 2f, top + t + 8f * k),
                        size = Size(lw, 6f * k),
                        cornerRadius = CornerRadius(3f * k),
                    )
                }
            }
        }
    }
}
