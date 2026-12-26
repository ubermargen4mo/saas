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

    val BarHeight = 42.dp
    val BarSideMargin = 26.dp
    val BarTextSp = 14
    val BarCompactHeight = 25.dp
    val BarCompactPadding = 15.dp
    val BarCompactTextSp = 10
    val BarGap = 8.dp
    val BarMargin = 12.dp

    val FindPill = 38.dp
    val FindCircle = FindPill
    val FindGap = 12.dp
    val FindTextSp = 14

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
