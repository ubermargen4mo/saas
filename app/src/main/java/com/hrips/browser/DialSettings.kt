package com.hrips.browser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp

/** Ширина сетки в «эталонном» окне для превью: телефон 411 dp, планшет — сетка упирается в 880 dp. */
private const val PHONE_INNER = 411f - 32f
private const val TABLET_INNER = 880f - 32f

/**
 * «Ярлыки на главной»: переключатель телефон/планшет, живое превью сетки и два выбора — сколько ярлыков в
 * ряд и какого размера значки. Настройки у телефона и планшета свои: на складном или при смене окна
 * главная сама берёт нужные.
 */
@Composable
internal fun DialGridSection(store: Store) {
    val cs = MaterialTheme.colorScheme
    val wideNow = isWideWindow()
    // Сначала открываются настройки того устройства, на котором сейчас окно.
    var tablet by remember(wideNow) { mutableStateOf(wideNow) }
    val cols = if (tablet) store.dialTabletCols else store.dialPhoneCols
    val iconSize = if (tablet) store.dialTabletSize else store.dialPhoneSize

    SectionTitle("Ярлыки на главной")
    TileSwitcher(
        options = listOf(false to "Телефон", true to "Планшет"),
        selected = tablet,
        onSelect = { tablet = it },
        description = { if (it == wideNow) "Сейчас на этом устройстве" else "Сохранится для другого размера окна" },
    )
    Spacer(Modifier.height(12.dp))
    DialGridMock(tablet, cols, iconSize)

    Text(
        "В ряд",
        style = MaterialTheme.typography.labelLarge,
        color = cs.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
    )
    TileSwitcher(
        options = (if (tablet) DIAL_TABLET_COLS else DIAL_PHONE_COLS).map { it to if (it == DIAL_AUTO) "Авто" else "$it" },
        selected = cols,
        onSelect = { store.updateDialCols(tablet, it) },
        description = {
            if (it == DIAL_AUTO) "Столько, сколько помещается по ширине окна"
            else ruPlural(it, "ярлык", "ярлыка", "ярлыков") + " в ряд, если хватает ширины"
        },
        showCheck = false,
    )

    Text(
        "Размер значков",
        style = MaterialTheme.typography.labelLarge,
        color = cs.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
    )
    TileSwitcher(
        options = listOf(DIAL_SMALL to "Мелкие", DIAL_MEDIUM to "Средние", DIAL_LARGE to "Крупные"),
        selected = iconSize,
        onSelect = { store.updateDialSize(tablet, it) },
        description = { null },
    )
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
        shape = RoundedCornerShape(24.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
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
