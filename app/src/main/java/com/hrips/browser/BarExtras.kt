package com.hrips.browser

import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlin.math.sign
import kotlin.math.exp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.Stable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.LinearEasing
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/** Страница из истории одной вкладки. [index] понимает движок. */
internal class PageStep(val index: Int, val url: String, val title: String)

/** Страницы позади или впереди текущей, ближайшая первой. [items]: адрес и заголовок по порядку движка. */
internal fun pageSteps(items: List<Pair<String, String>>, current: Int, forward: Boolean): List<PageStep> {
    if (current !in items.indices) return emptyList()
    val range = if (forward) current + 1..items.lastIndex else current - 1 downTo 0
    return range.mapNotNull { i ->
        val (url, title) = items[i]
        if (url.isBlank() || url == "about:blank") null else PageStep(i, url, title)
    }
}

/** Открытые вкладки, подходящие под набранное в строке адреса. Протокол не ищем: «ht» нашло бы всё подряд. */
internal fun <T> tabMatches(tabs: List<T>, query: String, title: (T) -> String, url: (T) -> String, limit: Int = 3): List<T> {
    val q = query.trim()
    if (q.length < 2) return emptyList()
    return tabs.asSequence().filter { matchesQuery(title(it), url(it).substringAfter("://"), q) }.take(limit).toList()
}

/**
 * Куда переключает отпущенный адрес: 1 следующая вкладка, -1 предыдущая, 0 адрес возвращается на место.
 * Хватает либо пути [side], либо короткого быстрого смахивания в ту же сторону.
 */
internal fun swipeTurn(dx: Float, velocity: Float, side: Float, fling: Float, canPrev: Boolean, canNext: Boolean): Int {
    val far = abs(dx) >= side
    val fast = abs(dx) >= side * 0.25f && abs(velocity) >= fling && (velocity > 0f) == (dx > 0f)
    // Палец ушёл далеко, но в конце резко повёл обратно: передумал.
    val regret = abs(velocity) >= fling && (velocity > 0f) != (dx > 0f)
    if (regret || !(far || fast)) return 0
    return if (dx < 0f) (if (canNext) 1 else 0) else (if (canPrev) -1 else 0)
}

/**
 * Смахивание адреса вбок. Пока палец на экране, двигается только сам адрес. Соседняя вкладка появляется после
 * отпускания: старый адрес уходит, новый приезжает с другой стороны. Читается только при рисовании.
 */
@Stable
internal class AddressSwipe(private val scope: CoroutineScope, density: Density) {
    private val side = with(density) { 72.dp.toPx() }
    private val travel = with(density) { 64.dp.toPx() }
    private val wall = with(density) { 14.dp.toPx() }
    private val fling = with(density) { 500.dp.toPx() }

    private var x by mutableFloatStateOf(0f)
    private var fade by mutableFloatStateOf(1f)
    private var job: Job? = null
    private var pending: (() -> Unit)? = null
    private var armed = false

    /** Адрес сменился из-за смахивания: он приезжает сам, обычный сдвиг текста не нужен. */
    var carrying = false
        private set

    /** Палец снова на адресе. Уже решённое переключение не теряется. */
    fun grab() {
        job?.cancel()
        flush()
        carrying = false
        armed = false
        x = 0f
        fade = 1f
    }

    /** true, когда путь только что стал достаточным для переключения. */
    fun drag(dx: Float, canPrev: Boolean, canNext: Boolean): Boolean {
        val open = if (dx < 0f) canNext else canPrev
        if (!open) {
            // Дальше вкладок нет: адрес упирается, а не едет за пальцем.
            x = sign(dx) * wall * (1f - exp(-abs(dx) / (wall * 4f)))
            fade = 1f
            armed = false
            return false
        }
        x = dx * 0.6f
        fade = 1f - 0.45f * (abs(dx) / side).coerceIn(0f, 1f)
        val was = armed
        armed = abs(dx) >= side
        return armed && !was
    }

    fun turn(dx: Float, velocity: Float, canPrev: Boolean, canNext: Boolean): Int =
        swipeTurn(dx, velocity, side, fling, canPrev, canNext)

    fun settle() {
        job?.cancel()
        flush()
        if (x == 0f && fade == 1f) return
        job = scope.launch {
            val from = x
            val dim = fade
            animate(0f, 1f, 0f, spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)) { v, _ ->
                x = from * (1f - v)
                fade = dim + (1f - dim) * v
            }
        }
    }

    fun go(dir: Int, switch: () -> Unit) {
        job?.cancel()
        flush()
        pending = switch
        job = scope.launch {
            val from = x
            val dim = fade
            animate(0f, 1f, 0f, tween(70, easing = LinearEasing)) { v, _ ->
                x = from + (-dir * travel - from) * v
                fade = dim * (1f - v)
            }
            x = dir * travel
            carrying = true
            flush()
            // Новый адрес собирается, пока его не видно.
            repeat(2) { withFrameNanos { } }
            animate(0f, 1f, 0f, spring(dampingRatio = 0.9f, stiffness = 600f)) { v, _ ->
                x = dir * travel * (1f - v)
                fade = (v * 1.5f).coerceIn(0f, 1f)
            }
            carrying = false
        }
    }

    private fun flush() {
        val run = pending
        pending = null
        run?.invoke()
    }

    fun GraphicsLayerScope.place() {
        translationX = x
        alpha = fade
        // Без отдельного буфера: значки и текст адреса друг друга не перекрывают.
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

@Composable
internal fun rememberAddressSwipe(): AddressSwipe {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    return remember(scope, density) { AddressSwipe(scope, density) }
}

private const val CLOSED_IN_MENU = 5

/** Удержание «+»: новая, приватная и недавно закрытые вкладки. */
@Composable
internal fun NewTabMenu(
    visible: Boolean,
    onDismiss: () -> Unit,
    browser: Browser,
    fromBottom: Boolean,
    showClosed: Boolean,
    onNew: (incognito: Boolean) -> Unit,
    onRestored: () -> Unit = {},
) {
    SegMenuPopup(
        visible = visible,
        onDismiss = onDismiss,
        position = rememberAnchorMenuPosition(),
        origin = TransformOrigin(0.9f, if (fromBottom) 1f else 0f),
    ) {
        val fresh = listOf(
            MenuEntry(HripsIcons.Add, "Новая вкладка", onClick = { onDismiss(); onNew(false) }),
            MenuEntry(HripsIcons.Mask, "Приватная вкладка", onClick = { onDismiss(); onNew(true) }),
        )
        val closed = if (!showClosed) emptyList() else browser.closedTabs.take(CLOSED_IN_MENU).map { c ->
            val name = c.title.ifBlank { plainHost(c.url) ?: c.url }
            MenuEntry(HripsIcons.Restore, "Вернуть: " + name.take(60), onClick = { onDismiss(); browser.reopen(c); onRestored() })
        }
        SegMenuColumn(listOf(fresh, closed))
    }
}

/**
 * Поиск на планшете: карточка раскрывается на месте адресной строки, страница под ней остаётся видна.
 * Нажатие мимо и «Назад» закрывают.
 */
@Composable
internal fun SearchDropdown(visible: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val origins = LocalOrigins.current
    val progress = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Rect?>(null) }
    var base by remember { mutableStateOf(Offset.Zero) }
    val window = LocalWindowInfo.current.containerSize
    LaunchedEffect(visible) {
        if (visible) {
            anchor = origins.resolve("search")
            shown = true
            progress.animateTo(1f, HripsMotion.menuOpen())
        } else if (shown) {
            progress.animateTo(0f, HripsMotion.menuClose())
            shown = false
        }
    }
    // Поворот и изменение окна: адресная строка уже на новом месте через кадр.
    LaunchedEffect(window) {
        if (!visible) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        anchor = origins.resolve("search")
    }
    if (!shown) return
    val dismiss by rememberUpdatedState(onDismiss)
    BackHandler(enabled = visible) { dismiss() }
    val status = WindowInsets.statusBars
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().onGloballyPositioned { base = it.positionInRoot() }) {
        Box(
            Modifier.matchParentSize()
                .drawBehind { drawRect(Color.Black, alpha = 0.24f * progress.value.coerceIn(0f, 1f)) }
                .pointerInput(Unit) { detectTapGestures { dismiss() } },
        )
        Box(Modifier.fillMaxSize().imePadding().navigationBarsPadding()) {
            Surface(
                shape = PanelShape,
                color = panelFill(cs),
                border = panelEdge(cs),
                contentColor = cs.onSurface,
                shadowElevation = 12.dp,
                modifier = Modifier
                    .layout { measurable, constraints ->
                        val a = anchor
                        val side = 12.dp.roundToPx()
                        val room = (constraints.maxWidth - side * 2).coerceAtLeast(0)
                        // Поле внутри карточки отступает на 12 dp, поэтому ложится ровно на адресную строку.
                        val want = maxOf((a?.width ?: 0f) + 24.dp.toPx(), 560.dp.toPx()).coerceAtMost(720.dp.toPx())
                        val w = want.roundToInt().coerceAtMost(room)
                        val top = (((a?.top ?: 0f) - base.y) - SearchCardTop.toPx()).roundToInt()
                            .coerceAtLeast(status.getTop(this)).coerceAtMost(constraints.maxHeight)
                        val h = (constraints.maxHeight - top - side).coerceIn(0, 600.dp.roundToPx())
                        val p = measurable.measure(Constraints(minWidth = w, maxWidth = w, minHeight = 0, maxHeight = h))
                        val center = a?.let { it.center.x - base.x } ?: (constraints.maxWidth / 2f)
                        val x = (center - w / 2f).roundToInt().coerceIn(side, maxOf(side, constraints.maxWidth - side - w))
                        layout(constraints.maxWidth, constraints.maxHeight) { p.place(x, top) }
                    }
                    .graphicsLayer {
                        val p = progress.value
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        scaleX = 0.97f + 0.03f * p
                        scaleY = 0.92f + 0.08f * p
                        alpha = (p * 1.6f).coerceIn(0f, 1f)
                    },
                content = content,
            )
        }
    }
}
