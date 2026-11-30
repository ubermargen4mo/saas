package com.hrips.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

// Leave a distinct tonal step for the cards and controls inside menus.
internal fun menuBackdrop(cs: ColorScheme) = cs.surfaceContainerLow

/** The surrounding browser UI follows the app theme, not the active website. */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
internal fun HripsSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        shape = HripsShapes.XL,
        containerColor = menuBackdrop(cs),
        contentColor = cs.onSurface,
        scrimColor = cs.scrim.copy(alpha = 0.40f),
        content = content,
    )
}

@Composable
internal fun HripsDropdown(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = HripsShapes.L,
        containerColor = menuBackdrop(cs),
        border = BorderStroke(0.5.dp, cs.outlineVariant),
        shadowElevation = 8.dp,
        content = content,
    )
}
