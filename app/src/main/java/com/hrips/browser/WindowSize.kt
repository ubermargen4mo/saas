package com.hrips.browser

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo

/** Размер контейнера в dp, а не дисплея: может меняться без перезапуска Activity. */
@Composable
fun isWideWindow(): Boolean {
    val window = LocalWindowInfo.current.containerDpSize
    return window.width.value >= 600f && window.height.value >= 480f
}
