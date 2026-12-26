package com.hrips.browser

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.dp

/** Float next to the opening control, without covering the address. Scroll within a safe area. */
@Composable
internal fun AdaptiveMenu(
    wide: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    FloatingWindow(onDismiss) {
        val gap = if (maxHeight < 300.dp) 0.dp else if (wide) 54.dp else HripsLayout.BarHeight + HripsLayout.BarGap
        val alignment = if (wide) Alignment.TopEnd else Alignment.BottomEnd
        FloatingPlate(
            Modifier.align(alignment)
                .padding(top = if (wide) gap else 0.dp, bottom = if (wide) 0.dp else gap)
                .width(324.dp)
                .panelEntrance(TransformOrigin(0.90f, if (wide) 0f else 1f)),
        ) {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp), content = content)
        }
    }
}
