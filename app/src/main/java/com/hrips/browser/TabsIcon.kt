package com.hrips.browser

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Высота цифр Roboto Flex в долях кегля. */
private const val DIGIT_HEIGHT = 0.711f

internal fun tabsLabel(count: Int): String = if (count > 99) "99+" else count.coerceAtLeast(0).toString()

/** Кегль числа в долях значка: чем длиннее число, тем мельче, чтобы не касалось рамки. */
internal fun tabsLabelScale(label: String): Float = when (label.length) {
    1 -> 0.48f
    2 -> 0.41f
    else -> 0.27f
}

/**
 * Квадрат с числом открытых вкладок. Кегль считается от размера значка, а не от системного масштаба шрифта,
 * и число стоит по центру самих цифр, а не строки.
 */
@Composable
internal fun TabsIcon(count: Int, description: String?, modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = LocalContentColor.current) {
    val label = tabsLabel(count)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val family = MaterialTheme.typography.labelLarge.fontFamily
    val text = remember(label, size, density, family, measurer) {
        val em = with(density) { (size * tabsLabelScale(label)).toSp() }
        measurer.measure(
            label,
            androidx.compose.ui.text.TextStyle(fontFamily = family, fontSize = em, fontWeight = FontWeight.Bold, letterSpacing = 0.sp),
            softWrap = false, maxLines = 1,
        )
    }
    Icon(
        HripsIcons.Tabs, description,
        modifier.size(size).drawWithContent {
            drawContent()
            val digits = text.layoutInput.style.fontSize.toPx() * DIGIT_HEIGHT
            drawText(text, tint, Offset((this.size.width - text.size.width) / 2f, (this.size.height + digits) / 2f - text.firstBaseline))
        },
        tint = tint,
    )
}
