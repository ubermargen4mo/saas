package com.hrips.browser

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Сколько палец проходит после открытия меню, прежде чем начнёт выбирать: 10 pt, как в iOS. */
private val SlideStart = 10.dp

/** Строка меню, на которую можно навести палец, не отрывая его. */
internal class MenuRow {
    var pick: () -> Unit = {}
    var enabled = true
    var at: LayoutCoordinates? = null
    var hot by mutableStateOf(false)

    /** Меню лежит в своём окне, поэтому место сравнивается в координатах экрана. */
    fun holds(screen: Offset): Boolean {
        val c = at?.takeIf { it.isAttached } ?: return false
        val p = c.screenToLocal(screen)
        return p.x >= 0f && p.y >= 0f && p.x < c.size.width && p.y < c.size.height
    }
}

internal class MenuRows {
    private val rows = ArrayList<MenuRow>()
    private var hot: MenuRow? = null

    fun add(row: MenuRow) { rows.add(row) }

    fun remove(row: MenuRow) {
        rows.remove(row)
        if (hot === row) clear()
    }

    fun move(screen: Offset, onRow: () -> Unit) = select(rows.firstOrNull { it.enabled && it.holds(screen) }, onRow)

    fun select(next: MenuRow?, onRow: () -> Unit) {
        if (next === hot) return
        hot?.hot = false
        next?.hot = true
        hot = next
        if (next != null) onRow()
    }

    /** Палец отпустили: строка под ним, если она есть. */
    fun take(): MenuRow? = hot.also { clear() }

    fun clear() {
        hot?.hot = false
        hot = null
    }
}

/** Меню, открытое удержанием кнопки, пока палец ещё на ней. */
internal class HoldSlide {
    var menu: MenuRows? = null
}

internal val LocalMenuRows = compositionLocalOf<MenuRows?> { null }
internal val LocalHoldSlide = staticCompositionLocalOf { HoldSlide() }

/** Сообщает кнопке, что её меню открыто и готово принимать палец. */
@Composable
internal fun MenuReady(rows: MenuRows, visible: Boolean) {
    val slide = LocalHoldSlide.current
    DisposableEffect(slide, rows, visible) {
        if (visible) slide.menu = rows
        onDispose { if (slide.menu === rows) slide.menu = null }
    }
}

/** Вне меню ничего не делает. Подсветка читается только при рисовании. */
@Composable
internal fun Modifier.menuRow(enabled: Boolean = true, corner: Dp = 0.dp, onPick: () -> Unit): Modifier {
    val rows = LocalMenuRows.current ?: return this
    val row = remember { MenuRow() }
    val ink = LocalContentColor.current
    SideEffect {
        row.pick = onPick
        row.enabled = enabled
    }
    DisposableEffect(rows, row) {
        rows.add(row)
        onDispose { rows.remove(row) }
    }
    return onPlaced { row.at = it }.drawBehind {
        if (row.hot) drawRoundRect(ink, cornerRadius = CornerRadius(corner.toPx()), alpha = 0.10f)
    }
}

/** Уже открытое меню: нажать на одну строку, провести до другой и отпустить. Длинное меню вместо этого прокручивается. */
@Composable
internal fun Modifier.menuSlide(scrolls: () -> Boolean): Modifier {
    val rows = LocalMenuRows.current ?: return this
    val haptic = LocalHapticFeedback.current
    val long by rememberUpdatedState(scrolls)
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onPlaced { place[0] = it }.pointerInput(rows) {
        val start = SlideStart.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (long()) return@awaitEachGesture
            var sliding = false
            try {
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    if (!sliding && (c.position - down.position).getDistance() > start) sliding = true
                    if (sliding) c.consume()
                    if (!c.pressed) {
                        if (sliding) rows.take()?.pick?.invoke()
                        break
                    }
                    val at = place[0]?.takeIf { it.isAttached }
                    if (sliding && at != null) rows.move(at.localToScreen(c.position)) { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                }
            } finally {
                rows.clear()
            }
        }
    }
}

/**
 * Кнопка, у которой меню открывается удержанием: палец можно сразу вести по меню и отпустить на нужной строке.
 * Пока меню не открылось, касание не трогаем: нажатия и свайпы работают как раньше.
 */
@Composable
internal fun Modifier.holdSlide(): Modifier {
    val slide = LocalHoldSlide.current
    val haptic = LocalHapticFeedback.current
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onPlaced { place[0] = it }.pointerInput(slide) {
        val start = SlideStart.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (slide.menu != null) return@awaitEachGesture
            var rows: MenuRows? = null
            var from = down.position
            var sliding = false
            try {
                while (true) {
                    val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    val menu = rows ?: slide.menu?.also {
                        rows = it
                        from = c.position
                    }
                    if (menu == null) {
                        if (!c.pressed) break
                        continue
                    }
                    // Меню открыто: жест больше не свайп адреса и не нажатие.
                    c.consume()
                    if (!sliding && (c.position - from).getDistance() > start) sliding = true
                    if (!c.pressed) {
                        if (sliding && slide.menu === menu) menu.take()?.pick?.invoke()
                        break
                    }
                    val at = place[0]?.takeIf { it.isAttached }
                    if (sliding && at != null) menu.move(at.localToScreen(c.position)) { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
                }
            } finally {
                rows?.clear()
            }
        }
    }
}
