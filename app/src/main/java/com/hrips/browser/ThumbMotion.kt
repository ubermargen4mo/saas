package com.hrips.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Жёсткость пружины Compose для периода (response) из SwiftUI, в секундах. */
internal fun stiffnessOf(response: Float): Float = (2.0 * PI / response).let { (it * it).toFloat() }

/** Во сколько раз растёт нажатая кнопка: прибавка в пикселях, поэтому широкая растёт меньше маленькой. */
internal fun swellScale(press: Float, width: Float, height: Float, grow: Float): Float {
    val side = maxOf(width, height)
    return if (side <= 0f) 1f else 1f + press * min(grow / side, MAX_SWELL)
}

private const val MAX_SWELL = 0.14f

/** Сопротивление за краем, как у прокрутки iOS: x·c·d / (d + c·x), c = 0,55. */
internal fun rubberBand(value: Float, max: Float, room: Float): Float {
    fun give(over: Float) = over * 0.55f * room / (room + 0.55f * over)
    return when {
        value < 0f -> -give(-value)
        value > max -> max + give(value - max)
        else -> value
    }
}

/**
 * Бегунок сегментов и ползунка. Место и скорость живут в одной пружине: палец, отпускание и
 * нажатие только меняют цель, поэтому движение не обрывается. В покое кадры не запрашиваются.
 */
internal class ThumbMotion(start: Float) {
    var pos by mutableFloatStateOf(start)
        private set
    var lift by mutableFloatStateOf(0f)
        private set
    var held by mutableStateOf(false)

    /** Место под пальцем, NaN пока его не ведут. */
    var finger by mutableFloatStateOf(Float.NaN)

    /** Куда бегунок отпустили: держит его там, пока выбор не дойдёт до хозяина. */
    var drop by mutableFloatStateOf(Float.NaN)

    var speed = 0f
        private set
    private var liftSpeed = 0f

    fun goal(selected: Float): Float = when {
        !finger.isNaN() -> finger
        !drop.isNaN() -> drop
        else -> selected
    }

    private fun liftGoal(goal: Float) = when {
        held -> 1f
        abs(goal - pos) > 0.3f -> 0.55f
        else -> 0f
    }

    fun awake(goal: Float): Boolean =
        abs(goal - pos) > REST || abs(speed) > REST_SPEED || abs(liftGoal(goal) - lift) > 0.005f || abs(liftSpeed) > 0.05f

    fun step(dt: Float, goal: Float) {
        val dragging = !finger.isNaN()
        spring(pos, speed, goal, dt, if (dragging) 0.13f else 0.36f, if (dragging) 0.86f else 0.8f) { x, v -> pos = x; speed = v }
        spring(lift, liftSpeed, liftGoal(goal), dt, 0.26f, 0.72f) { x, v -> lift = x; liftSpeed = v }
        if (!awake(goal)) jump(goal)
    }

    fun jump(goal: Float) {
        pos = goal
        speed = 0f
        lift = liftGoal(goal)
        liftSpeed = 0f
    }

    private inline fun spring(x: Float, v: Float, to: Float, dt: Float, response: Float, damping: Float, set: (Float, Float) -> Unit) {
        // Точное решение, а не шаги по силе: одинаково на 60 и 120 Гц и не разлетается после пропущенных кадров.
        val w = (2.0 * PI / response).toFloat()
        val wd = w * sqrt(1f - damping * damping)
        val d = x - to
        val e = exp(-damping * w * dt)
        val c = cos(wd * dt)
        val s = sin(wd * dt)
        set(
            to + e * (d * c + (v + damping * w * d) / wd * s),
            e * (v * c - (damping * w * v + w * w * d) / wd * s),
        )
    }

    private companion object {
        const val REST = 0.0008f
        const val REST_SPEED = 0.01f
    }
}

/** Сегмент под бегунком. */
internal fun nearestSlot(pos: Float, count: Int): Int = pos.roundToInt().coerceIn(0, (count - 1).coerceAtLeast(0))
