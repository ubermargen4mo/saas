package com.hrips.browser

import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset

/*
 * Анимируемые размеры читаются при раскладке, а не при сборке экрана: на каждом кадре меняется только размер,
 * содержимое не пересобирается.
 */

/** Как [androidx.compose.foundation.layout.width], но значение читается при раскладке. */
internal fun Modifier.widthOf(width: () -> Dp): Modifier = layout { measurable, constraints ->
    val w = constraints.constrainWidth(width().roundToPx().coerceAtLeast(0))
    val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
    layout(w, placeable.height) { placeable.placeRelative(0, 0) }
}

/** Одинаковый отступ слева и справа, значение читается при раскладке. */
internal fun Modifier.sidePaddingOf(pad: () -> Dp): Modifier = layout { measurable, constraints ->
    val px = pad().roundToPx().coerceAtLeast(0)
    val placeable = measurable.measure(constraints.offset(horizontal = -2 * px))
    layout(constraints.constrainWidth(placeable.width + 2 * px), placeable.height) { placeable.placeRelative(px, 0) }
}

/** Содержимое остаётся на месте и сохраняет состояние, но не рисуется, пока [hidden]. */
internal fun Modifier.skipDrawWhen(hidden: DrawScope.() -> Boolean): Modifier =
    drawWithContent { if (!hidden()) drawContent() }

/** Заливка, цвет которой читается только при рисовании. Форму задаёт clip перед ней. */
internal fun Modifier.fillOf(color: () -> Color): Modifier = drawBehind { drawRect(color()) }

/** Обводка, цвет которой читается только при рисовании: её анимация не пересобирает содержимое. */
internal fun Modifier.ringOf(width: Dp, shape: Shape, color: () -> Color): Modifier = drawWithCache {
    val w = width.toPx()
    val inner = Size((size.width - w).coerceAtLeast(0f), (size.height - w).coerceAtLeast(0f))
    val outline = shape.createOutline(inner, layoutDirection, this)
    val stroke = Stroke(w)
    onDrawWithContent {
        drawContent()
        val c = color()
        if (c.alpha > 0f) translate(w / 2f, w / 2f) { drawOutline(outline, c, style = stroke) }
    }
}
