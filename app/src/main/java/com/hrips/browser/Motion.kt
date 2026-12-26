package com.hrips.browser

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.State
import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.min
import androidx.compose.ui.geometry.lerp as lerpRect
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.util.lerp as lerpFloat

/** Снимок страницы и место карточки, из которой он раскрывается. */
class TabFlight(val image: ImageBitmap, val card: Rect, val corner: Float)

class OriginTracker {
    var lastDown: Offset = Offset.Unspecified

    var instantClose: Boolean = false

    var currentCardRect by mutableStateOf<Rect?>(null)

    var expandStamp by mutableIntStateOf(0)

    /** Скругление превью в текущем виде списка вкладок, dp. */
    var cardCorner: Float = 18f

    /** Страница летит в карточку или из неё: сам список тогда не масштабируется. */
    var heroFlight: Boolean = false

    /** Карточка, которая сейчас раскрывается в страницу. */
    var flight by mutableStateOf<TabFlight?>(null)

    /** Раскрыть вкладку из карточки. Без снимка (главная, нет превью) остаётся обычное растворение. */
    fun flyToPage(tab: Tab, card: Rect?) {
        val image = if (tab.home || card == null || card.isEmpty) null
        else tab.thumbnail ?: if (tab.isPrivate) null else TabThumbs.peek(tab.id, false) ?: TabThumbs.peek(tab.id, true)
        flight = if (image != null && card != null) TabFlight(image, card, cardCorner) else null
        heroFlight = image != null
    }

    private val covers = mutableStateListOf<State<Boolean>>()

    /** Поверх главного экрана лежит полностью открытая непрозрачная страница. */
    val covered: Boolean get() = covers.any { it.value }

    fun addCover(cover: State<Boolean>) { covers.add(cover) }

    fun removeCover(cover: State<Boolean>) { covers.remove(cover) }

    private val anchors = HashMap<Any, Pair<String, Rect>>()

    fun put(id: Any, group: String, rect: Rect) {
        anchors[id] = group to rect
    }

    fun remove(id: Any) {
        anchors.remove(id)
    }

    fun resolve(group: String?): Rect? {
        if (group == null) return null
        val list = anchors.values.filter { it.first == group && !it.second.isEmpty }.map { it.second }
        if (list.isEmpty()) return null
        val p = lastDown
        if (!p.isSpecified) return list.first()
        return list.firstOrNull { it.contains(p) } ?: list.minByOrNull { (it.center - p).getDistance() }
    }
}

val LocalOrigins = staticCompositionLocalOf { OriginTracker() }

val LocalRevealProgress = staticCompositionLocalOf<() -> Float> { { 1f } }

@Composable
fun Modifier.originAnchor(group: String): Modifier {
    val tracker = LocalOrigins.current
    val id = remember { Any() }
    DisposableEffect(id, tracker) { onDispose { tracker.remove(id) } }
    return this.onGloballyPositioned { tracker.put(id, group, it.boundsInRoot()) }
}

fun Modifier.trackTouches(tracker: OriginTracker): Modifier = pointerInput(tracker) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val down = event.changes.firstOrNull { it.pressed && !it.previousPressed }
            if (down != null) tracker.lastDown = down.position
        }
    }
}

private const val FADE_OPEN_MS = 200
private const val FADE_CLOSE_MS = 160
private const val SELF_OPEN_MS = 340
private const val SELF_CLOSE_MS = 260

object HripsMotion {
    const val ChromeMs = 220

    val ChromeEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    const val PageSwapMs = 180

    const val PressScale = 1.08f

    const val FlightMs = 600

    /** Страница уходит в карточку вкладки и раскрывается из неё. */
    const val FlightInMs = 320
    const val FlightOutMs = 280

    fun <T> barCollapse() = spring<T>(dampingRatio = 1f, stiffness = 420f)

    fun <T> barAppear() = spring<T>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)

    fun <T> pressRelease() = spring<T>(dampingRatio = 0.55f, stiffness = stiffnessOf(0.36f))
    fun <T> pressDown() = spring<T>(dampingRatio = 0.85f, stiffness = stiffnessOf(0.17f))

    /** Меню и карточки, которые вырастают из кнопки, и обратный путь: его можно перехватить на полдороге. */
    fun menuOpen() = spring<Float>(dampingRatio = 0.8f, stiffness = stiffnessOf(0.32f))
    fun menuClose() = spring<Float>(dampingRatio = 1f, stiffness = stiffnessOf(0.17f))
    const val MenuFrom = 0.45f
}

private val OpenEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
private val CloseEasing = CubicBezierEasing(0.3f, 0f, 0.2f, 1f)

private fun revealTween(opening: Boolean, selfAnimated: Boolean, fadeOnly: Boolean): FiniteAnimationSpec<Float> {
    // Страница из плитки или кнопки: пружина помнит скорость, поэтому «Назад» посреди открытия разворачивает её плавно.
    if (!selfAnimated && !fadeOnly) {
        return if (opening) spring(dampingRatio = 1f, stiffness = stiffnessOf(0.36f), visibilityThreshold = 0.002f)
        else spring(dampingRatio = 1f, stiffness = stiffnessOf(0.28f), visibilityThreshold = 0.01f)
    }
    val ms = when {
        selfAnimated -> if (opening) SELF_OPEN_MS else SELF_CLOSE_MS
        else -> if (opening) FADE_OPEN_MS else FADE_CLOSE_MS
    }
    val easing = if (!selfAnimated) FastOutSlowInEasing else if (opening) OpenEasing else CloseEasing
    return tween(ms, easing = easing)
}

internal class RevealShape(val rect: Rect, val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(rect, CornerRadius(corner)))
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RevealHost(
    visible: Boolean,
    group: String?,
    modifier: Modifier = Modifier,
    startColor: Color = Color.Unspecified,
    onDismiss: (() -> Unit)? = null,
    fadeOnly: Boolean = false,
    selfAnimated: Boolean = false,
    content: @Composable () -> Unit,
) {
    val tracker = LocalOrigins.current
    val density = LocalDensity.current
    val progress = remember { Animatable(0f) }
    var origin by remember { mutableStateOf<Rect?>(null) }
    var shown by remember { mutableStateOf(false) }
    val endColor = MaterialTheme.colorScheme.surface
    val fromColor = if (startColor == Color.Unspecified) endColor else startColor

    val back = remember { Animatable(0f) }
    var backEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }
    val scope = rememberCoroutineScope()
    val dismiss = rememberUpdatedState(onDismiss)
    PredictiveBackHandler(enabled = visible && shown && onDismiss != null) { events ->
        try {
            events.collect { e ->
                backEdge = e.swipeEdge
                back.snapTo(e.progress)
            }
            dismiss.value?.invoke()
        } catch (c: CancellationException) {
            scope.launch { back.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) }
            throw c
        }
    }

    LaunchedEffect(visible) {
        if (visible) {
            back.snapTo(0f)
            // Открыли снова, пока страница ещё закрывалась: продолжаем с того же места.
            if (!shown) {
                origin = tracker.resolve(group)
                    ?: tracker.lastDown.takeIf { it.isSpecified }?.let { Rect(it, with(density) { 28.dp.toPx() }) }
                progress.snapTo(0f)
                shown = true
                withFrameNanos { }
                withFrameNanos { }
            }
            progress.animateTo(1f, revealTween(opening = true, selfAnimated, fadeOnly))
        } else if (shown) {
            if (tracker.instantClose) {
                tracker.instantClose = false
                progress.snapTo(0f)
            } else {
                progress.animateTo(0f, revealTween(opening = false, selfAnimated, fadeOnly))
            }
            shown = false
            back.snapTo(0f)
        }
    }

    if (!shown) return

    // Во время открытия, закрытия и жеста «Назад» экран под страницей виден и рисуется как обычно.
    val covering = remember(progress, back) { derivedStateOf { progress.value >= 1f && back.value <= 0f } }
    DisposableEffect(tracker, covering) {
        tracker.addCover(covering)
        onDispose { tracker.removeCover(covering) }
    }

    val from = origin
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = progress.value
                val full = Rect(0f, 0f, size.width, size.height)
                val start = from ?: Rect(size.center, 1f)
                val startCorner = if (from != null) min(from.width, from.height) / 2f else 0f
                val b = back.value.coerceIn(0f, 1f)
                val bs = 1f - 0.1f * b
                scaleX = bs
                scaleY = bs
                translationX = (if (backEdge == BackEventCompat.EDGE_LEFT) 1f else -1f) * b * 12.dp.toPx()
                if (selfAnimated) {
                    shape = RevealShape(full, b * 32.dp.toPx())
                    clip = b > 0f
                } else if (fadeOnly) {
                    alpha = p.coerceIn(0f, 1f)
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    shape = RevealShape(full, b * 32.dp.toPx())
                    clip = b > 0f
                } else {
                    val corner = max(lerpFloat(startCorner, 0f, p.coerceIn(0f, 1f)), b * 32.dp.toPx())
                    shape = RevealShape(lerpRect(start, full, p), corner)
                    clip = p < 1f || b > 0f
                }
            }
            .then(
                if (selfAnimated) Modifier else Modifier.drawBehind {
                    val t = (progress.value * 3f).coerceIn(0f, 1f)
                    drawRect(lerpColor(fromColor, endColor, t))
                },
            ),
    ) {
        val reveal = remember(progress) { { progress.value } }
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (selfAnimated) Modifier else Modifier.graphicsLayer {
                        val p = progress.value
                        alpha = if (fadeOnly) 1f else (p / 0.3f).coerceIn(0f, 1f)
                        val sc = if (fadeOnly) 1f else 0.94f + 0.06f * p.coerceIn(0f, 1f)
                        scaleX = sc
                        scaleY = sc
                    },
                ),
        ) { CompositionLocalProvider(LocalRevealProgress provides reveal) { content() } }
    }
}
