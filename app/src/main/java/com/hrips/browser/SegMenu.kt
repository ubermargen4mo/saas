package com.hrips.browser

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

internal class MenuEntry(
    val icon: ImageVector,
    val label: String,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    val submenu: Boolean = false,
    val checked: Boolean = false,
    val onClick: () -> Unit,
)

internal object SegMenuSpec {
    val Width = 296.dp
    val GroupGap = 10.dp
    val ShadowPad = 14.dp
    val AnchorGap = 10.dp
    val ScreenMargin = 12.dp
}

/**
 * Every anchored menu: an optional header and row of tiles, then each group as its own rounded island.
 * Dangerous commands get an island of their own, tinted.
 */
@Composable
internal fun SegMenuColumn(
    groups: List<List<MenuEntry>>,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    quick: List<MenuEntry> = emptyList(),
    onQuickDone: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    FloatingPlate(modifier) {
        Column(
            Modifier.menuSlide { scroll.maxValue > 0 }.width(SegMenuSpec.Width).heightIn(max = 520.dp).verticalScroll(scroll).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (header != null) {
                Box(Modifier.padding(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 2.dp)) { header() }
            }
            if (quick.isNotEmpty()) QuickTiles(quick, onQuickDone)
            groups.filter { it.isNotEmpty() }.forEach { group ->
                val danger = group.all { it.danger }
                Column(
                    Modifier.fillMaxWidth().clip(IslandShape)
                        .background(if (danger) destructiveInk(cs).copy(alpha = 0.09f) else menuTint(cs)),
                ) {
                    group.forEach { item ->
                        ActionLine(
                            item.icon, item.label, enabled = item.enabled, danger = item.danger,
                            checked = item.checked, submenu = item.submenu, onClick = item.onClick,
                        )
                    }
                }
            }
        }
    }
}

private class PlateMenuPosition(
    private val margin: Int,
    private val pad: Int,
    private val place: (anchor: IntRect, w: Int, h: Int, clampY: (Int) -> Int) -> IntOffset,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val w = popupContentSize.width - pad * 2
        val h = popupContentSize.height - pad * 2
        val maxX = (windowSize.width - w - margin).coerceAtLeast(margin)
        val maxY = (windowSize.height - h - margin).coerceAtLeast(margin)
        val p = place(anchorBounds, w, h) { it.coerceIn(margin, maxY) }
        return IntOffset(p.x.coerceIn(margin, maxX) - pad, p.y - pad)
    }
}

@Composable
private fun rememberPlatePosition(
    gap: Dp,
    key: Any?,
    place: (anchor: IntRect, w: Int, h: Int, gap: Int, margin: Int, clampY: (Int) -> Int) -> IntOffset,
): PopupPositionProvider {
    val density = LocalDensity.current
    return remember(density, key) {
        with(density) {
            val g = gap.roundToPx()
            val margin = SegMenuSpec.ScreenMargin.roundToPx()
            PlateMenuPosition(margin, SegMenuSpec.ShadowPad.roundToPx()) { a, w, h, clampY -> place(a, w, h, g, margin, clampY) }
        }
    }
}

@Composable
internal fun rememberAnchorMenuPosition(): PopupPositionProvider =
    rememberPlatePosition(SegMenuSpec.AnchorGap, null) { a, w, h, gap, margin, clampY ->
        val above = a.top - gap - h
        IntOffset(a.center.x - w / 2, if (above >= margin) above else clampY(a.bottom + gap))
    }

@Composable
internal fun rememberBelowStartMenuPosition(): PopupPositionProvider =
    rememberPlatePosition(8.dp, null) { a, _, _, gap, _, clampY -> IntOffset(a.left, clampY(a.bottom + gap)) }

@Composable
internal fun rememberHoldMenuPosition(card: Rect): PopupPositionProvider =
    rememberPlatePosition(12.dp, card) { _, w, _, gap, _, clampY ->
        IntOffset(card.center.x.roundToInt() - w / 2, clampY(card.top.roundToInt() + gap))
    }

@Composable
internal fun SegMenuPopup(
    visible: Boolean,
    onDismiss: () -> Unit,
    position: PopupPositionProvider,
    origin: TransformOrigin,
    content: @Composable () -> Unit,
) {
    val progress = remember { Animatable(0f) }
    var mounted by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            mounted = true
            progress.animateTo(1f, HripsMotion.menuOpen())
        } else if (mounted) {
            progress.animateTo(0f, HripsMotion.menuClose())
            mounted = false
        }
    }
    if (!mounted) return
    val rows = remember { MenuRows() }
    MenuReady(rows, visible)
    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            Modifier.padding(SegMenuSpec.ShadowPad).graphicsLayer {
                val p = progress.value
                transformOrigin = origin
                val sc = HripsMotion.MenuFrom + (1f - HripsMotion.MenuFrom) * p
                scaleX = sc
                scaleY = sc
                alpha = (p * 1.8f).coerceIn(0f, 1f)
            },
        ) { CompositionLocalProvider(LocalMenuRows provides rows, content = content) }
    }
}

internal fun Store.groupName(id: String): String =
    if (id.isEmpty()) personalName else tabGroups.firstOrNull { it.id == id }?.name ?: personalName

internal fun groupPickerEntries(
    store: Store,
    current: String,
    onBack: () -> Unit,
    onPick: (String) -> Unit,
    onNew: () -> Unit,
): List<List<MenuEntry>> {
    val rows = buildList {
        add(MenuEntry(groupIcon(store.personalIcon), store.personalName, checked = current.isEmpty(), onClick = { onPick("") }))
        store.tabGroups.forEach { g ->
            add(MenuEntry(groupIcon(g.icon), g.name, checked = g.id == current, onClick = { onPick(g.id) }))
        }
    }
    return listOf(
        listOf(MenuEntry(HripsIcons.ChevronBack, "Назад", onClick = onBack)),
        rows,
        listOf(MenuEntry(HripsIcons.Add, "Новая группа", onClick = onNew)),
    )
}
