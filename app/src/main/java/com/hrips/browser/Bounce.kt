package com.hrips.browser

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sign

/** Обратная к [rubberBand] с max = 0: сколько прошёл палец, если список сдвинут на [shown]. */
internal fun unBand(shown: Float, room: Float): Float {
    if (room <= 0f) return shown
    val y = abs(shown).coerceAtMost(room * 0.98f)
    return sign(shown) * y * room / (0.55f * (room - y))
}

/** Насколько список вытянут за край. [shown] читается только при рисовании. */
internal class BouncePull {
    var shown by mutableFloatStateOf(0f)
        private set
    private var raw = 0f
    var room = 0f

    /** Палец пошёл обратно: сначала убираем вытянутое, остаток достаётся списку. Возвращает потраченное. */
    fun relax(delta: Float): Float {
        if (raw == 0f || delta == 0f || sign(delta) == sign(raw)) return 0f
        val take = if (abs(delta) >= abs(raw)) -raw else delta
        raw += take
        show()
        return take
    }

    fun stretch(delta: Float) {
        raw += delta
        show()
    }

    fun put(x: Float) {
        shown = x
        raw = unBand(x, room)
    }

    private fun show() {
        shown = if (room <= 0f) 0f else rubberBand(raw, 0f, room)
    }
}

/**
 * Край списка как в iOS: содержимое идёт за пальцем с сопротивлением и возвращается без качания.
 * Сдвиг только рисуется, раскладка и строки списка не пересчитываются.
 */
internal class BounceEffect : OverscrollEffect {
    private val pull = BouncePull()
    private var sideways = false
    private var back: Job? = null

    override val isInProgress: Boolean get() = pull.shown != 0f

    private fun Offset.main() = if (sideways) x else y
    private fun along(v: Float) = if (sideways) Offset(v, 0f) else Offset(0f, v)

    override fun applyToScroll(delta: Offset, source: NestedScrollSource, performScroll: (Offset) -> Offset): Offset {
        if (source != NestedScrollSource.UserInput) return performScroll(delta)
        if (delta.x != 0f || delta.y != 0f) sideways = abs(delta.x) > abs(delta.y)
        back?.cancel()
        val used = along(pull.relax(delta.main()))
        val rest = delta - used
        val scrolled = performScroll(rest)
        val left = (rest - scrolled).main()
        if (abs(left) > 0.5f) pull.stretch(left)
        return used + scrolled
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        if (pull.shown != 0f) {
            coroutineScope {
                // Шапка страницы доезжает до своего места одновременно с возвратом списка.
                launch { performFling(Velocity.Zero) }
                release(if (sideways) velocity.x else velocity.y)
            }
            return
        }
        val left = velocity - performFling(velocity)
        sideways = abs(left.x) > abs(left.y)
        val v = if (sideways) left.x else left.y
        if (abs(v) > MIN_HIT) release(v)
    }

    private suspend fun release(velocity: Float) = coroutineScope {
        back?.cancel()
        val from = pull.shown
        val side = if (from != 0f) sign(from) else sign(velocity)
        // Удар о край с разгона уводит список не дальше 12 % его высоты.
        val top = pull.room * 0.12f * OMEGA * E
        back = launch {
            animate(
                initialValue = from, targetValue = 0f, initialVelocity = velocity.coerceIn(-top, top),
                animationSpec = spring(dampingRatio = 1f, stiffness = stiffnessOf(RESPONSE), visibilityThreshold = 0.5f),
            ) { x, _ -> pull.put(if (x * side <= 0f) 0f else x) }
        }
    }

    override val node: DelegatableNode = object : Modifier.Node(), DrawModifierNode {
        override fun ContentDrawScope.draw() {
            pull.room = if (sideways) size.width else size.height
            val s = pull.shown
            if (s == 0f) drawContent()
            else translate(left = if (sideways) s else 0f, top = if (sideways) 0f else s) { this@draw.drawContent() }
        }
    }

    private companion object {
        const val RESPONSE = 0.5f
        const val OMEGA = (2.0 * PI / RESPONSE).toFloat()
        const val E = 2.7182817f
        const val MIN_HIT = 60f
    }
}

/** Один на всё приложение: подставляется в теме вместо растяжения Android. */
internal data object BounceFactory : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = BounceEffect()
}

/** От 0 до 1, пока прокручены первые 24 dp. Дальше значение постоянное и прокрутка ничего не перерисовывает. */
@Composable
internal fun rememberTopFade(list: LazyListState): State<Float> {
    val span = with(LocalDensity.current) { 24.dp.toPx() }
    return remember(list, span) {
        derivedStateOf { if (list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / span).coerceIn(0f, 1f) }
    }
}

@Composable
internal fun rememberTopFade(scroll: ScrollState): State<Float> {
    val span = with(LocalDensity.current) { 24.dp.toPx() }
    return remember(scroll, span) { derivedStateOf { (scroll.value / span).coerceIn(0f, 1f) } }
}

/** Строки уходят под шапку мягко, а не обрезаются по линии. */
internal fun Modifier.topFade(color: Color, amount: State<Float>): Modifier = drawWithCache {
    val h = 22.dp.toPx()
    val shade = Brush.verticalGradient(listOf(color, color.copy(alpha = 0f)), endY = h)
    onDrawWithContent {
        drawContent()
        val a = amount.value
        if (a > 0f) drawRect(shade, size = Size(size.width, h), alpha = a)
    }
}

/** Нажатие на заголовок страницы: список и большая шапка возвращаются в начало, как по строке состояния в iOS. */
@OptIn(ExperimentalMaterial3Api::class)
internal suspend fun toTop(bar: TopAppBarState, scroll: suspend () -> Unit) = coroutineScope {
    launch {
        animate(bar.heightOffset, 0f, animationSpec = PandaMotion.defaultSpatialSpec<Float>()) { v, _ -> bar.heightOffset = v }
        bar.contentOffset = 0f
    }
    scroll()
}

/** Из глубины длинного списка сначала прыжок поближе: сотни строк по дороге не собираются. */
internal suspend fun LazyListState.glideToTop() {
    if (firstVisibleItemIndex > 24) scrollToItem(24)
    animateScrollToItem(0)
}
