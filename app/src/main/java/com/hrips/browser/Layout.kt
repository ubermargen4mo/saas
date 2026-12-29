package com.hrips.browser

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object HripsLayout {
    const val PhoneBarWideFrom = 360

    val PhoneBarInset = 4.dp
    val PhoneBarGap = 8.dp

    /** Одна высота у строки адреса телефона: в покое, в открытом поиске и в поиске по странице. На планшете [HeaderBar]. */
    val BarHeight = 48.dp
    val BarSideMargin = 16.dp
    /** Тот же кегль, что в открытом поиске: текст не меняет размер при нажатии на строку. */
    val BarTextSp = 16
    val BarCompactHeight = 25.dp
    val BarCompactPadding = 15.dp
    val BarCompactTextSp = 10
    val BarGap = 8.dp
    val BarMargin = 12.dp

    val FindGap = 12.dp
    val FindMaxWidth = 560.dp

    /** Кнопки внутри строки высотой [bar] (выбор поисковика, «Найти»): поле вокруг них одинаковое со всех сторон. */
    fun chip(bar: Dp): Dp = (bar - if (bar < 40.dp) 8.dp else 12.dp).coerceAtMost(44.dp)

    fun chipInset(bar: Dp): Dp = (bar - chip(bar)) / 2

    val PageMaxWidth = 720.dp
    val PageGutter = 16.dp

    fun phoneBarButton(screenWidthDp: Int): Dp = if (screenWidthDp >= PhoneBarWideFrom) 48.dp else 40.dp

    fun phoneBarHeight(button: Dp): Dp = button + PhoneBarInset * 2

    fun phoneIslandSpace(button: Dp): Dp = phoneBarHeight(button) + PhoneBarGap
}

object HripsShapes {
    val IconFrame = RoundedCornerShape(6.dp)
    val S = RoundedCornerShape(16.dp)
    val M = RoundedCornerShape(20.dp)
    val ML = RoundedCornerShape(24.dp)
    val L = RoundedCornerShape(28.dp)
    val XL = RoundedCornerShape(32.dp)

    fun segment(index: Int, count: Int): RoundedCornerShape {
        val top = if (index == 0) 28.dp else 8.dp
        val bottom = if (index == count - 1) 28.dp else 8.dp
        return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    }
}

object HripsSpace {
    val S = 8.dp
    val L = 16.dp
    val XL = 24.dp
}

@Composable
internal fun Shape.asCorners(): Corners {
    val d = LocalDensity.current
    val r = this as? CornerBasedShape ?: return Corners.all(28.dp)
    return with(d) {
        Corners(
            r.topStart.toPx(Size.Zero, d).toDp(),
            r.topEnd.toPx(Size.Zero, d).toDp(),
            r.bottomEnd.toPx(Size.Zero, d).toDp(),
            r.bottomStart.toPx(Size.Zero, d).toDp(),
        )
    }
}
