package com.hrips.browser

import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class RowEnd { CLOSED, OPEN, FULL }

/** Чем кончается свайп строки. [left]: насколько она сдвинута, [speed]: скорость влево, всё в пикселях. */
internal fun rowEnd(left: Float, speed: Float, width: Float, button: Float, full: Boolean): RowEnd = when {
    full && left >= width * FULL_AT -> RowEnd.FULL
    left <= 0f || left + speed * 0.12f < button * 0.5f -> RowEnd.CLOSED
    else -> RowEnd.OPEN
}

internal const val FULL_AT = 0.5f
private val ButtonWidth = 76.dp

/** Открыта может быть только одна строка на экране. */
internal class SwipeGroup {
    var open by mutableStateOf<Any?>(null)
}

internal val LocalSwipeGroup = staticCompositionLocalOf { SwipeGroup() }

private class RowSlide(private val scope: CoroutineScope) {
    /** Сдвиг строки, от 0 влево. */
    var x by mutableFloatStateOf(0f)
    var armed by mutableStateOf(false)
    val moved by derivedStateOf { x < 0f }
    private var run: Job? = null

    fun stop() { run?.cancel() }

    fun to(target: Float, velocity: Float = 0f, then: suspend () -> Unit = {}) {
        run?.cancel()
        run = scope.launch {
            animate(x, target, velocity, spring(dampingRatio = 0.86f, stiffness = stiffnessOf(0.34f), visibilityThreshold = 0.5f)) { v, _ -> x = v.coerceAtMost(0f) }
            then()
        }
    }
}

/**
 * Свайп строки влево, как в списках iOS: кнопка вытягивается следом. Короткий свайп оставляет её открытой,
 * протянутый за половину выполняет действие сразу ([full]). Всё движение читается при рисовании.
 */
@Composable
internal fun SwipeRow(
    label: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector = HripsIcons.Trash,
    color: Color = MaterialTheme.colorScheme.error,
    ink: Color = MaterialTheme.colorScheme.onError,
    full: Boolean = true,
    content: @Composable () -> Unit,
) {
    val group = LocalSwipeGroup.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val slide = remember(scope) { RowSlide(scope) }
    val act by rememberUpdatedState(onAction)
    LaunchedEffect(slide, group) {
        snapshotFlow { group.open }.collect { if (it !== slide && slide.x < 0f && !slide.armed) slide.to(0f) }
    }
    DisposableEffect(slide, group) { onDispose { if (group.open === slide) group.open = null } }
    fun run(width: Float) {
        slide.armed = true
        group.open = null
        slide.to(-width) {
            act()
            // Строка осталась в списке: возвращаем её на место.
            delay(1200)
            slide.armed = false
            slide.to(0f)
        }
    }
    Box(modifier) {
        if (slide.moved) {
            val lead = animateFloatAsState(if (slide.armed) 1f else 0f, HripsMotion.menuOpen(), label = "swipeLead")
            Box(
                Modifier.matchParentSize().drawBehind {
                    val w = -slide.x - 6.dp.toPx()
                    if (w > 0f) drawRoundRect(color, Offset(size.width - w, 0f), Size(w, size.height), CornerRadius(minOf(w, size.height, 56.dp.toPx()) / 2f))
                },
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(Modifier.width(ButtonWidth).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Icon(
                        icon, label,
                        Modifier.size(24.dp).graphicsLayer {
                            val w = (-slide.x - 6.dp.toPx()).coerceAtLeast(0f)
                            val half = ButtonWidth.toPx() / 2f
                            // Посередине кнопки, а когда действие взведено, у её левого края.
                            val middle = half - w / 2f
                            val edge = half - w + 32.dp.toPx()
                            translationX = middle + (minOf(edge, middle) - middle) * lead.value
                            val s = (w / 56.dp.toPx()).coerceIn(0f, 1f)
                            scaleX = 0.4f + 0.6f * s
                            scaleY = scaleX
                            alpha = s
                        },
                        tint = ink,
                    )
                }
            }
        }
        Box(
            Modifier
                // Жест стоит снаружи слоя: координаты пальца не едут вместе со строкой.
                .rowGesture(slide, group, full, onArm = { haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }, onFull = ::run)
                .graphicsLayer { translationX = slide.x },
            propagateMinConstraints = true,
        ) { content() }
    }
}

@Composable
private fun Modifier.rowGesture(slide: RowSlide, group: SwipeGroup, full: Boolean, onArm: () -> Unit, onFull: (Float) -> Unit): Modifier {
    val arm by rememberUpdatedState(onArm)
    val fire by rememberUpdatedState(onFull)
    return pointerInput(slide, group, full) {
        val button = ButtonWidth.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val opened = group.open === slide
            // Нажатие на открытую строку закрывает её, нажатие на кнопку выполняет действие.
            if (opened) down.consume()
            // Другая открытая строка закрывается от любого касания.
            else if (group.open != null) group.open = null
            val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { c, over -> if (opened || over < 0f) c.consume() }
            if (slop == null) {
                if (opened) {
                    val up = currentEvent.changes.firstOrNull { it.id == down.id }
                    if (up != null && !up.pressed && down.position.x > size.width - button) fire(size.width.toFloat())
                    else group.open = null
                }
                return@awaitEachGesture
            }
            slide.stop()
            slide.armed = false
            val tracker = VelocityTracker()
            val start = slide.x
            val anchor = slop.position.x
            fun move(px: Float) {
                slide.x = (start + px - anchor).coerceIn(-size.width.toFloat(), 0f)
                val over = full && -slide.x >= size.width * FULL_AT
                if (over != slide.armed) {
                    slide.armed = over
                    arm()
                }
            }
            val done = horizontalDrag(slop.id) { c ->
                tracker.addPointerInputChange(c)
                move(c.position.x)
                c.consume()
            }
            val speed = if (done) -tracker.calculateVelocity().x else 0f
            when (if (done) rowEnd(-slide.x, speed, size.width.toFloat(), button, full) else RowEnd.CLOSED) {
                RowEnd.FULL -> fire(size.width.toFloat())
                RowEnd.OPEN -> {
                    slide.armed = false
                    group.open = slide
                    slide.to(-button - 6.dp.toPx(), -speed)
                }
                RowEnd.CLOSED -> {
                    slide.armed = false
                    if (opened) group.open = null
                    slide.to(0f, -speed)
                }
            }
        }
    }
}
