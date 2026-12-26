package com.hrips.browser

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.roundToInt

/** Один цикл кадров на бегунок. Спит, пока бегунок стоит, и не начинается заново на каждое движение пальца. */
@Composable
private fun rememberThumb(selected: Float): ThumbMotion {
    val thumb = remember { ThumbMotion(selected) }
    val home by rememberUpdatedState(selected)
    LaunchedEffect(thumb) {
        while (true) {
            snapshotFlow { thumb.awake(thumb.goal(home)) }.first { it }
            val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
            var last = withFrameNanos { it }
            while (thumb.awake(thumb.goal(home))) withFrameNanos { now ->
                val dt = ((now - last) / 1e9f).coerceIn(0f, 0.064f)
                last = now
                // Анимации выключены в системе: бегунок сразу на месте.
                if (scale <= 0f) thumb.jump(thumb.goal(home)) else thumb.step(dt / scale, thumb.goal(home))
            }
        }
    }
    LaunchedEffect(selected) { thumb.drop = Float.NaN }
    LaunchedEffect(thumb.drop) {
        if (!thumb.drop.isNaN()) {
            delay(600)
            thumb.drop = Float.NaN
        }
    }
    return thumb
}

/**
 * Взять бегунок, потянуть и отпустить. Вертикальная прокрутка страницы и обычное нажатие остаются как были:
 * жест забирает касание только после горизонтального сдвига.
 */
private suspend fun PointerInputScope.dragThumb(
    thumb: ThumbMotion,
    count: Int,
    selected: () -> Int,
    at: (Float) -> Float,
    onTick: () -> Unit,
    onDrop: (Int) -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val from = selected()
    val start = at(down.position.x)
    val own = nearestSlot(start, count) == from
    // Взяли сам бегунок: он не прыгает под палец, а сохраняет расстояние до него.
    val grip = if (own) from - start else 0f
    thumb.held = own
    try {
        val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
        if (slop != null) {
            var over = from
            fun move(x: Float) {
                val raw = at(x) + grip
                thumb.finger = rubberBand(raw, (count - 1).toFloat(), 0.5f)
                val slot = nearestSlot(raw, count)
                if (slot != over) {
                    over = slot
                    onTick()
                }
            }
            thumb.held = true
            move(slop.position.x)
            val finished = horizontalDrag(slop.id) { change ->
                move(change.position.x)
                change.consume()
            }
            if (finished && over != from) {
                thumb.drop = over.toFloat()
                onDrop(over)
            }
        }
    } finally {
        thumb.finger = Float.NaN
        thumb.held = false
    }
}

private fun DrawScope.capsule(color: Color, cx: Float, cy: Float, w: Float, h: Float) =
    drawRoundRect(color, Offset(cx - w / 2f, cy - h / 2f), Size(w, h), CornerRadius(minOf(w, h) / 2f))

/** Поднятый бегунок: больше, с тенью, полупрозрачный и с бликом по краю, в полёте чуть вытянут. */
private fun DrawScope.drawThumb(color: Color, cx: Float, cy: Float, w: Float, h: Float, lift: Float, speed: Float, grow: Float) {
    val up = lift.coerceIn(0f, 1.3f)
    val pull = (abs(speed) * 0.012f).coerceAtMost(0.14f)
    val tw = (w + grow * lift) * (1f + pull)
    val th = (h + grow * lift) * (1f - pull * 0.5f)
    if (up > 0.01f) capsule(Color.Black.copy(alpha = (0.14f * up).coerceAtMost(0.2f)), cx, cy + 1.5.dp.toPx() * up, tw + 1.dp.toPx(), th + 1.dp.toPx())
    capsule(color.copy(alpha = color.alpha * (1f - 0.18f * up).coerceIn(0f, 1f)), cx, cy, tw, th)
    if (up > 0.01f) {
        val line = 1.dp.toPx()
        drawRoundRect(
            Color.White.copy(alpha = (0.35f * up).coerceAtMost(0.45f)),
            Offset(cx - tw / 2f + line / 2f, cy - th / 2f + line / 2f), Size(tw - line, th - line),
            CornerRadius((minOf(tw, th) - line) / 2f), style = Stroke(line),
        )
    }
}

/**
 * Сегменты равной ширины с одним бегунком. Нажатие выбирает, бегунок можно взять и перетащить, выбор меняется
 * при отпускании. [label] получает близость бегунка (0..1): читайте её только при рисовании.
 */
@Composable
internal fun Segments(
    count: Int,
    selected: Int,
    onSelect: (Int) -> Unit,
    track: Color,
    thumbColor: () -> Color,
    modifier: Modifier = Modifier,
    inset: Dp = 3.dp,
    grow: Dp = 9.dp,
    role: Role = Role.RadioButton,
    label: @Composable BoxScope.(index: Int, near: () -> Float) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val thumb = rememberThumb(selected.toFloat())
    val now by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val tick = { haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    Box(
        modifier.pointerInput(count, thumb) {
            val pad = inset.toPx()
            dragThumb(
                thumb, count, { now },
                at = { x -> (x - pad) / ((size.width - 2 * pad) / count).coerceAtLeast(1f) - 0.5f },
                onTick = tick, onDrop = { select(it) },
            )
        },
    ) {
        // Свой слой: пока бегунок едет, страница вокруг и подписи не записываются заново.
        Spacer(
            Modifier.matchParentSize().graphicsLayer().drawBehind {
                val pad = inset.toPx()
                val slot = (size.width - 2 * pad) / count
                if (track.alpha > 0f) drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2f))
                drawThumb(
                    thumbColor(), pad + (thumb.pos + 0.5f) * slot, size.height / 2f, slot, size.height - 2 * pad,
                    thumb.lift, thumb.speed, grow.toPx(),
                )
            },
        )
        Row(Modifier.fillMaxSize().padding(horizontal = inset)) {
            repeat(count) { i ->
                Box(
                    Modifier.weight(1f).fillMaxHeight().selectable(
                        selected = i == selected, interactionSource = remember { MutableInteractionSource() }, indication = null, role = role,
                        onClick = {
                            if (i != now) {
                                tick()
                                select(i)
                            }
                        },
                    ),
                    contentAlignment = Alignment.Center,
                ) { label(i) { (1f - abs(thumb.pos - i)).coerceIn(0f, 1f) } }
            }
        }
    }
}

/** Ползунок: бегунок берётся в любом месте дорожки и растёт под пальцем, нажатие ставит его на место касания. */
@Composable
internal fun PandaSlider(
    value: Int,
    max: Int,
    label: String,
    state: String,
    onChange: (Int) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val thumb = rememberThumb(value / max.toFloat())
    val now by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val finish by rememberUpdatedState(onFinish)
    val rest = cs.onSurface.copy(alpha = 0.16f)
    val knob = if (cs.surface.luminance() < 0.5f) cs.onSurface else Color.White
    Box(
        modifier.fillMaxWidth().height(48.dp)
            .semantics {
                contentDescription = label
                stateDescription = state
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 0f..max.toFloat())
                setProgress { v ->
                    val next = v.roundToInt().coerceIn(0, max)
                    if (next != now) {
                        change(next)
                        finish()
                    }
                    true
                }
            }
            .pointerInput(max, thumb) {
                val half = SliderThumb.toPx() / 2f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val span = (size.width - 2 * half).coerceAtLeast(1f)
                    val from = now / max.toFloat()
                    fun put(f: Float) {
                        val next = (f.coerceIn(0f, 1f) * max).roundToInt()
                        if (next != now) change(next)
                    }
                    thumb.held = true
                    try {
                        var upAt = Float.NaN
                        val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() }
                        if (slop != null) {
                            fun move(x: Float) {
                                val f = from + (x - down.position.x) / span
                                thumb.finger = f.coerceIn(0f, 1f)
                                put(f)
                            }
                            move(slop.position.x)
                            horizontalDrag(slop.id) { c ->
                                move(c.position.x)
                                c.consume()
                            }
                            finish()
                        } else {
                            // Отпустили на месте. Если касание забрала прокрутка, значение не трогаем.
                            val last = currentEvent.changes.firstOrNull { it.id == down.id }
                            if (last != null && !last.pressed && !last.isConsumed) upAt = last.position.x
                        }
                        if (!upAt.isNaN()) {
                            put((upAt - half) / span)
                            finish()
                        }
                    } finally {
                        thumb.finger = Float.NaN
                        thumb.held = false
                    }
                }
            }
            .graphicsLayer()
            .drawBehind {
                val half = SliderThumb.toPx() / 2f
                val line = 6.dp.toPx()
                val y = size.height / 2f
                val x = half + thumb.pos.coerceIn(0f, 1f) * (size.width - 2 * half)
                drawRoundRect(rest, Offset(0f, y - line / 2f), Size(size.width, line), CornerRadius(line / 2f))
                drawRoundRect(cs.primary, Offset(0f, y - line / 2f), Size(x, line), CornerRadius(line / 2f))
                capsule(Color.Black.copy(alpha = 0.16f), x, y + 1.dp.toPx(), 2 * half + 1.dp.toPx(), 25.dp.toPx())
                drawThumb(knob, x, y, 2 * half, 24.dp.toPx(), thumb.lift, thumb.speed, 9.dp.toPx())
            },
    )
}

private val SliderThumb = 38.dp
