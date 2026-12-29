@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.rememberLazyListState
import kotlinx.coroutines.Job
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.core.net.toUri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp as lerpFloat
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** [container] is read only while drawing: its fade costs no recomposition of the bar. */
internal class BarPalette(
    val container: State<Color>,
    val content: Color,
    val glass: BarGlass?,
)

@Composable
internal fun rememberBarPalette(glass: BarGlass? = null): BarPalette {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    // Pills outside the page bar (tab switcher, find bar) turn to glass only with «Окна и меню».
    val fill = if (glass == null) glassControlFill(cs, cs.surfaceContainerHigh) else cs.surfaceContainerHigh
    val container = animateColorAsState(fill, motion.defaultEffectsSpec<Color>(), label = "barContainer")
    // Цвет значков меняется сразу: плавный пересобирал бы всю панель на каждом кадре при смене вкладки.
    val content = cs.onSurface
    return remember(container, content, glass) { BarPalette(container, content, glass) }
}

@Composable
internal fun BarPill(
    palette: BarPalette,
    modifier: Modifier = Modifier,
    pressHost: Boolean = true,
    /** False while the capsule is folded away: its glass is then left out of the frame. */
    shown: () -> Boolean = AlwaysShown,
    content: @Composable () -> Unit,
) {
    val host = remember { PillPress() }
    val glow = if (pressHost) Modifier.pillGlow(host, palette.content) else Modifier
    val glass = palette.glass
    val edge = if (glass == null) panelEdge(MaterialTheme.colorScheme) else remember(glass, palette.content) { glass.border(palette.content) }
    Surface(
        modifier = if (pressHost) {
            modifier.pillSwell(host)
        } else {
            modifier
        },
        shape = CircleShape,
        color = Color.Transparent, // filled below, in the drawing phase
        contentColor = palette.content,
        shadowElevation = if (glass == null) 6.dp else 4.dp,
        border = edge,
    ) {
        CompositionLocalProvider(LocalPillPress provides if (pressHost) host else null) {
            if (glass == null) {
                Box(Modifier.drawBehind { drawRect(palette.container.value) }.then(glow), propagateMinConstraints = true) { content() }
            } else {
                GlassPillContent(glass, palette.container, shown) { Box(glow, propagateMinConstraints = true) { content() } }
            }
        }
    }
}

private val AlwaysShown: () -> Boolean = { true }

private fun Modifier.collapseWidth(t: () -> Float): Modifier = this
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val keep = (1f - t()).coerceIn(0f, 1f)
        val w = (placeable.width * keep).roundToInt()
        val h = (placeable.height * keep).roundToInt()
        layout(w, h) { placeable.placeRelative((w - placeable.width) / 2, (h - placeable.height) / 2) }
    }
    .graphicsLayer {
        val keep = (1f - t()).coerceIn(0f, 1f)
        alpha = keep
        val s = 0.7f + 0.3f * keep
        scaleX = s
        scaleY = s
    }

private fun Modifier.shrinkWidth(t: () -> Float): Modifier = this
    .clipToBounds()
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints.copy(minWidth = 0))
        val keep = (1f - t()).coerceIn(0f, 1f)
        val w = (placeable.width * keep).roundToInt()
        layout(w, placeable.height) { placeable.placeRelative((w - placeable.width) / 2, 0) }
    }
    .graphicsLayer { alpha = (1f - t()).coerceIn(0f, 1f) }

private fun Modifier.barWidth(t: () -> Float, margin: Dp, compactPx: () -> Float): Modifier = layout { measurable, constraints ->
    val full = (constraints.maxWidth - margin.roundToPx() * 2).coerceAtLeast(0)
    val compact = compactPx().roundToInt().coerceIn(0, full)
    val w = lerpFloat(full.toFloat(), compact.toFloat(), t().coerceIn(0f, 1f)).roundToInt()
    val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
    layout(constraints.maxWidth, placeable.height) { placeable.placeRelative((constraints.maxWidth - w) / 2, 0) }
}

internal val NoSizeAnimation = SizeTransform(clip = false) { _, _ -> snap() }

internal fun AnimatedContentTransitionScope<*>.tabSlide(dir: Int): ContentTransform =
    (fadeIn(tween(200, delayMillis = 40)) +
        slideInHorizontally(tween(260, easing = HripsMotion.ChromeEasing)) { it / 3 * dir }) togetherWith
        (fadeOut(tween(100)) +
            slideOutHorizontally(tween(200, easing = HripsMotion.ChromeEasing)) { -it / 3 * dir }) using
        NoSizeAnimation

internal fun CoroutineScope.springBack(from: Float, spec: SpringSpec<Float>, set: (Float) -> Unit) {
    launch { Animatable(from).animateTo(0f, spec) { set(value) } }
}

internal class LoadFillState(
    val progress: Animatable<Float, AnimationVector1D>,
    val alpha: State<Float>,
    private val on: State<Boolean>,
) {
    // Меняется дважды за загрузку, а не на каждом кадре растворения.
    val visible: Boolean by derivedStateOf { on.value || alpha.value > 0.01f }
}

@Composable
internal fun rememberLoadFill(tab: Tab): LoadFillState {
    val spec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val progress = remember { Animatable(0f) }
    LaunchedEffect(tab) {
        snapshotFlow { if (tab.home) 0f else if (tab.loading) tab.progress / 100f else 1f }.collectLatest { v ->
            if (v < progress.value && tab.loading) progress.snapTo(v) else progress.animateTo(v, spec)
        }
    }
    val on = remember { mutableStateOf(false) }
    LaunchedEffect(tab.loading, tab.home) {
        if (tab.loading && !tab.home) {
            on.value = true
        } else if (on.value) {
            delay(450)
            on.value = false
        }
    }
    val alpha = animateFloatAsState(if (on.value) 1f else 0f, spec, label = "barFillAlpha")
    return remember(progress, alpha, on) { LoadFillState(progress, alpha, on) }
}

@Composable
internal fun ReloadGlyph(tab: Tab) {
    val motion = MaterialTheme.motionScheme
    AnimatedContent(
        targetState = tab.loading,
        transitionSpec = {
            (fadeIn(motion.defaultEffectsSpec<Float>()) + scaleIn(motion.fastSpatialSpec<Float>(), initialScale = 0.6f)) togetherWith
                (fadeOut(motion.fastEffectsSpec<Float>()) + scaleOut(motion.fastSpatialSpec<Float>(), targetScale = 0.6f)) using
                NoSizeAnimation
        },
        contentAlignment = Alignment.Center,
        label = "barReload",
    ) { loading ->
        if (loading) LoadRing(tab.progress / 100f, LocalContentColor.current)
        else Icon(HripsIcons.Refresh, "Обновить", Modifier.size(24.dp))
    }
}

@Composable
internal fun TabGlyph(t: Tab, size: Dp, siteSize: Dp = size, audioSize: Dp = size, audioGap: Dp = 6.dp) {
    val cs = MaterialTheme.colorScheme
    SoundSlot(t, audioSize, tint = cs.primary, gap = audioGap, touch = audioSize + 6.dp)
    when {
        t.isPrivate -> Icon(HripsIcons.Mask, null, Modifier.size(size), tint = cs.primary)
        t.home -> Icon(HripsIcons.Home, null, Modifier.size(size), tint = cs.onSurfaceVariant)
        else -> TabSiteIcon(t, siteSize, shape = CircleShape)
    }
}

@Composable
private fun rememberAppear(delayMs: Int): Animatable<Float, AnimationVector1D> {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        a.animateTo(1f, HripsMotion.barAppear())
    }
    return a
}

private fun Modifier.appearLayer(a: Animatable<Float, AnimationVector1D>, rise: Float): Modifier = graphicsLayer {
    val v = a.value
    alpha = (v * 1.4f).coerceIn(0f, 1f)
    translationY = (1f - v) * rise
    val s = 0.9f + 0.1f * v
    scaleX = s
    scaleY = s
}

private fun Modifier.barHeight(t: () -> Float): Modifier = layout { measurable, constraints ->
    val h = lerpFloat(HripsLayout.BarHeight.toPx(), HripsLayout.BarCompactHeight.toPx(), t().coerceIn(0f, 1f))
        .roundToInt()
        .coerceIn(constraints.minHeight, constraints.maxHeight)
    val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

private data class BarLabel(val text: String, val tab: Int, val compact: Boolean)

private const val MAX_DOTS = 8

/** Диагональный блик слева направо; p от 0 до 1, на краях проходит незаметно. */
private fun DrawScope.drawSheen(p: Float, color: Color, visible: Float) {
    if (p <= 0.001f || p >= 0.999f || visible <= 0.01f) return
    val band = size.height * 2.4f
    val x = -band + (size.width + band * 2f) * p
    val peak = 0.17f * (1f - abs(2f * p - 1f)) * visible
    drawRect(
        Brush.linearGradient(
            listOf(color.copy(alpha = 0f), color.copy(alpha = peak), color.copy(alpha = 0f)),
            start = Offset(x, 0f),
            end = Offset(x + band, size.height),
        ),
    )
}

private fun DrawScope.drawTabDots(count: Int, index: Float, color: Color, alpha: Float) {
    if (alpha <= 0.01f || count < 2 || count > MAX_DOTS) return
    val dot = 3.dp.toPx()
    val wide = 10.dp.toPx()
    val gap = 4.dp.toPx()
    var total = gap * (count - 1)
    for (i in 0 until count) total += lerpFloat(dot, wide, (1f - abs(i - index)).coerceIn(0f, 1f))
    var x = (size.width - total) / 2f
    val y = size.height - 6.dp.toPx() - dot / 2f
    for (i in 0 until count) {
        val k = (1f - abs(i - index)).coerceIn(0f, 1f)
        val w = lerpFloat(dot, wide, k)
        drawRoundRect(
            color = color.copy(alpha = (0.26f + 0.5f * k) * alpha),
            topLeft = Offset(x, y),
            size = Size(w, dot),
            cornerRadius = CornerRadius(dot / 2f),
        )
        x += w + gap
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BottomBar(
    tab: Tab,
    glass: BarGlass?,
    browser: Browser,
    shown: String,
    collapsed: Boolean,
    backEnabled: Boolean,
    tabCount: Int,
    tabIndex: Int,
    engine: SearchEngine,
    onPickEngine: (SearchEngine) -> Unit,
    onSearchImage: () -> Unit,
    onScanQr: () -> Unit,
    downloads: Downloads,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onAddress: () -> Unit,
    onPageOptions: () -> Unit,
    onMore: () -> Unit,
    onDownloads: () -> Unit,
    onExpand: () -> Unit,
    onSwipeUp: () -> Unit,
    onSwipeDown: () -> Unit,
    onSwipeSide: (Int) -> Unit,
    canAddTab: Boolean,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onPasteGo: () -> Unit,
    onCloseTab: () -> Unit,
    onCloseAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val palette = rememberBarPalette(glass)

    val calm = remember { spring<Float>(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow) }
    val collapseState = animateFloatAsState(
        if (collapsed) 1f else 0f,
        HripsMotion.barCollapse(),
        label = "barCollapse",
    )
    val t: () -> Float = remember(collapseState) { { collapseState.value.coerceIn(0f, 1f) } }

    val rise = with(density) { 36.dp.toPx() }
    val appearLeft = rememberAppear(0)
    val appearMid = rememberAppear(50)
    val appearRight = rememberAppear(100)

    // Когда страница догрузилась, по пилюле проходит мягкий блик (вместо прежнего подпрыгивания панели).
    val sheen = remember { Animatable(0f) }

    val domain = remember(tab.url, tab.home, shown) { tab.siteHost() ?: plainHost(tab.url) ?: shown }
    val shownText = if (collapsed) domain else shown
    val compactStyle = MaterialTheme.typography.labelLarge.copy(
        fontSize = HripsLayout.BarCompactTextSp.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val measurer = rememberTextMeasurer()
    val compactWidthPx = remember(domain, compactStyle, density) {
        measurer.measure(domain, compactStyle, maxLines = 1, softWrap = false).size.width +
            with(density) { HripsLayout.BarCompactPadding.toPx() } * 2f
    }

    val fill = rememberLoadFill(tab)

    LaunchedEffect(tab) {
        var was = tab.loading && !tab.home
        snapshotFlow { tab.loading && !tab.home }.collect { now ->
            if (was && !now) {
                withTimeoutOrNull(700) { snapshotFlow { fill.progress.value }.first { it >= 0.985f } }
                sheen.snapTo(0f)
                sheen.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
                sheen.snapTo(0f)
            }
            was = now
        }
    }

    val source = remember { MutableInteractionSource() }
    val press = rememberPress(source)
    val dotIndex = animateFloatAsState(tabIndex.toFloat(), calm, label = "barDots")

    val swipe = rememberAddressSwipe()
    val settling = remember { arrayOfNulls<Job>(1) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var lift by remember { mutableFloatStateOf(0f) }
    var swipeP by remember { mutableFloatStateOf(0f) }
    val liftMax = with(density) { 30.dp.toPx() }
    val launchLift = with(density) { 44.dp.toPx() }
    val pullMax = with(density) { 10.dp.toPx() }
    val swipeUp = with(density) { 36.dp.toPx() }
    val swipeDown = with(density) { 20.dp.toPx() }
    var menuOpen by remember { mutableStateOf(false) }
    var behindOpen by remember { mutableStateOf(false) }
    var aheadOpen by remember { mutableStateOf(false) }
    LaunchedEffect(collapsed, tab.home) { if (collapsed || tab.home) { behindOpen = false; aheadOpen = false } }
    // Жест живёт дольше одной сборки панели, поэтому берёт свежие данные: иначе второй свайп подряд считал бы
    // соседей от прежней вкладки.
    val canPrevNow by rememberUpdatedState(tabIndex > 0)
    val canNextNow by rememberUpdatedState(tabIndex < tabCount - 1 || canAddTab)
    val swipeSideNow by rememberUpdatedState(onSwipeSide)
    val swipeUpNow by rememberUpdatedState(onSwipeUp)
    val swipeDownNow by rememberUpdatedState(onSwipeDown)
    val canForward = tab.canGoForward && !tab.home
    val homeHide = animateFloatAsState(if (tab.home) 1f else 0f, calm, label = "barHomeHide")
    val leftT: () -> Float = remember(collapseState, homeHide) { { maxOf(collapseState.value, homeHide.value).coerceIn(0f, 1f) } }

    Row(
        modifier
            .fillMaxWidth()
            .glassStrip(glass)
            .barWidth(t, HripsLayout.BarSideMargin) { compactWidthPx },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.collapseWidth(leftT)) {
            PageTrailList(behindOpen, { behindOpen = false }, tab, forward = false)
            PageTrailList(aheadOpen, { aheadOpen = false }, tab, forward = true)
            BarPill(palette, Modifier.appearLayer(appearLeft, rise), shown = { leftT() < 1f }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BarButton(
                        onClick = onBack,
                        enabled = backEnabled,
                        inert = collapsed,
                        onLongClick = if (tab.canGoBack && !tab.home) ({
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            behindOpen = true
                        }) else null,
                        longClickLabel = "История вкладки",
                        modifier = Modifier.size(HripsLayout.BarHeight),
                    ) {
                        Icon(HripsIcons.ChevronBack.variant(2.2f), "Назад", Modifier.size(26.dp))
                    }
                    AnimatedVisibility(
                        visible = canForward,
                        enter = fadeIn(motion.defaultEffectsSpec<Float>()) +
                            expandHorizontally(motion.defaultSpatialSpec<IntSize>()) +
                            scaleIn(motion.fastSpatialSpec<Float>(), initialScale = 0.6f),
                        exit = fadeOut(motion.fastEffectsSpec<Float>()) +
                            shrinkHorizontally(motion.fastSpatialSpec<IntSize>()) +
                            scaleOut(motion.fastSpatialSpec<Float>(), targetScale = 0.6f),
                    ) {
                        BarButton(
                            onClick = onForward,
                            inert = collapsed,
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                aheadOpen = true
                            },
                            longClickLabel = "Страницы впереди",
                            modifier = Modifier.size(HripsLayout.BarHeight)) {
                            Icon(HripsIcons.ChevronForward.variant(2.2f), "Вперёд", Modifier.size(26.dp))
                        }
                    }
                }
            }
        }
        Box(Modifier.collapseWidth(leftT).width(8.dp))

        BarPill(
            palette,
            pressHost = false,
            modifier = Modifier
                .weight(1f)
                .barHeight(t)
                .originAnchor("tabs")
                .originAnchor("search")
                .graphicsLayer {
                    val s = swellScale(press.value, size.width, size.height, PressGrow.toPx())
                    val p = swipeP
                    scaleX = s * (1f - 0.03f * p)
                    scaleY = s * (1f + 0.10f * p)
                    translationY = lift
                }
                .appearLayer(appearMid, rise),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawTabDots(tabCount, dotIndex.value, palette.content, 1f - t())
                        drawSheen(sheen.value, palette.content, 1f - t())
                    }
                    .holdSlide()
                    .pointerInput(collapsed) {
                        var dx = 0f
                        var dy = 0f
                        var armed = false
                        var firedDown = false
                        // Ось выбирается один раз в начале: по диагонали панель не прыгает между жестами.
                        var sideways: Boolean? = null
                        val tracker = VelocityTracker()
                        val settle: () -> Unit = {
                            settling[0]?.cancel()
                            settling[0] = scope.launch {
                                springBack(dragY, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium)) { dragY = it }
                                springBack(lift, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)) { lift = it }
                                springBack(swipeP, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)) { swipeP = it }
                            }
                        }
                        detectDragGestures(
                            onDragStart = {
                                dx = 0f; dy = 0f; armed = false; firedDown = false; sideways = null
                                tracker.resetTracking()
                                settling[0]?.cancel()
                                dragY = 0f; lift = 0f; swipeP = 0f
                                swipe.grab()
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                tracker.addPointerInputChange(change)
                                dx += amount.x
                                dy += amount.y
                                val side = sideways ?: (abs(dx) > abs(dy)).also { sideways = it }
                                if (side) {
                                    if (swipe.drag(dx, canPrevNow, canNextNow)) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                } else if (dy < 0f) {
                                    lift = -liftMax * (1f - kotlin.math.exp(-(-dy) / (liftMax * 1.6f)))
                                    swipeP = (-dy / swipeUp).coerceIn(0f, 1f)
                                    dragY = 0f
                                    val over = -dy >= swipeUp
                                    if (over && !armed) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    armed = over
                                } else if (!firedDown) {
                                    dragY = (dy * 0.3f).coerceIn(0f, pullMax)
                                    lift = 0f
                                    swipeP = 0f
                                    if (!collapsed && dy > swipeDown) {
                                        firedDown = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        swipeDownNow()
                                        settle()
                                    }
                                }
                            },
                            onDragEnd = {
                                if (sideways == true) {
                                    val dir = swipe.turn(dx, tracker.calculateVelocity().x, canPrevNow, canNextNow)
                                    if (dir == 0) swipe.settle()
                                    else {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        swipe.go(dir) { swipeSideNow(dir) }
                                    }
                                } else if (dy < -swipeUp) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    swipeUpNow()
                                    if (collapsed) settle()
                                    else {
                                        settling[0]?.cancel()
                                        settling[0] = scope.launch {
                                            springBack(swipeP, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium)) { swipeP = it }
                                            Animatable(lift).animateTo(-launchLift, tween(120, easing = FastOutSlowInEasing)) { lift = value }
                                            Animatable(lift).animateTo(0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)) { lift = value }
                                        }
                                    }
                                } else {
                                    settle()
                                }
                            },
                            onDragCancel = { swipe.settle(); settle() },
                        )
                    }
                    .secondaryClick { menuOpen = true }
                    .combinedClickable(
                        interactionSource = source,
                        indication = null,
                        onClickLabel = if (collapsed) "Показать панель" else "Ввести запрос или адрес",
                        onLongClickLabel = "Действия со ссылкой",
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuOpen = true
                        },
                        onClick = { if (collapsed) onExpand() else onAddress() },
                    ),
            ) {
                if (fill.visible) LoadFill(fill, tab.loading, palette.content)
                Box(Modifier.fillMaxSize().graphicsLayer { with(swipe) { place() }; translationY = dragY }) {
                    Crossfade(targetState = tab.home, animationSpec = tween(160), label = "barMode") { home ->
                        if (home) {
                            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.padding(start = HripsLayout.chipInset(HripsLayout.BarHeight))) { EnginePicker(engine, glass = glass != null, onPick = onPickEngine) }
                                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                    Text(
                                        "Поиск",
                                        Modifier.padding(start = 12.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = cs.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = HripsLayout.BarTextSp.sp, fontWeight = FontWeight.Medium),
                                    )
                                }
                                BarButton(onClick = onSearchImage, modifier = Modifier.size(40.dp)) {
                                    Icon(HripsIcons.ImageSearch, "Поиск по фото", Modifier.size(22.dp))
                                }
                                BarButton(onClick = onScanQr, modifier = Modifier.size(40.dp)) {
                                    Icon(HripsIcons.QrScan, "Сканировать QR-код", Modifier.size(22.dp))
                                }
                                Box(Modifier.width(4.dp))
                            }
                        } else {
                            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.shrinkWidth(t).width(44.dp).fillMaxHeight(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BarButton(
                                        onClick = { if (tab.home) onAddress() else onPageOptions() },
                                        inert = collapsed,
                                        modifier = Modifier.size(40.dp),
                                    ) { PageMenuGlyph(tab) }
                                }

                                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                    AnimatedContent(
                                        targetState = BarLabel(shownText, tabIndex, collapsed),
                                        transitionSpec = {
                                            val d = targetState.tab - initialState.tab
                                            when {
                                                swipe.carrying -> EnterTransition.None togetherWith ExitTransition.None using NoSizeAnimation
                                                d != 0 -> tabSlide(if (d > 0) 1 else -1)
                                                targetState.compact != initialState.compact ->
                                                    (fadeIn(tween(220, delayMillis = 60)) +
                                                        scaleIn(tween(280, easing = HripsMotion.ChromeEasing), initialScale = 0.86f)) togetherWith
                                                        (fadeOut(tween(110)) +
                                                            scaleOut(tween(180, easing = HripsMotion.ChromeEasing), targetScale = 0.86f)) using
                                                        NoSizeAnimation
                                                else ->
                                                    (fadeIn(tween(180, delayMillis = 60)) + slideInVertically(tween(220)) { it / 3 }) togetherWith
                                                        (fadeOut(tween(90)) + slideOutVertically(tween(160)) { -it / 3 }) using
                                                        NoSizeAnimation
                                            }
                                        },
                                        contentAlignment = Alignment.Center,
                                        label = "barText",
                                    ) { label ->
                                        if (label.compact) {
                                            Text(
                                                label.text,
                                                Modifier.wrapContentWidth(unbounded = true),
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Clip,
                                                style = compactStyle,
                                            )
                                        } else {
                                            Text(
                                                label.text.ifEmpty { "Поиск" },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.bodyLarge.copy(fontSize = HripsLayout.BarTextSp.sp, fontWeight = FontWeight.Medium),
                                            )
                                        }
                                    }
                                }

                                val audioW = animateDpAsState(if (tab.soundShown) 72.dp else 44.dp, tween(200), label = "barAudioW")
                                Box(
                                    Modifier.shrinkWidth(t).widthOf { audioW.value }.fillMaxHeight(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (!tab.home) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            SoundSlot(tab, 24.dp, touch = 30.dp)
                                            BarButton(onClick = { tab.reloadOrStop() }, inert = collapsed, modifier = Modifier.size(40.dp)) {
                                                ReloadGlyph(tab)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                PillMenu(
                    expanded = menuOpen,
                    onDismiss = { menuOpen = false },
                    browser = browser,
                    tab = tab,
                    onCopy = onCopy,
                    onShare = onShare,
                    onPasteGo = onPasteGo,
                    onCloseTab = onCloseTab,
                    onCloseAll = onCloseAll,
                )
            }
        }

        Box(Modifier.collapseWidth(t).width(8.dp))
        Box(Modifier.collapseWidth(t)) {
            BarPill(palette, Modifier.appearLayer(appearRight, rise), shown = { t() < 1f }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnimatedDownloadsSlot(downloads, onClick = { if (!collapsed) onDownloads() }, size = HripsLayout.BarHeight, centered = true, barStyle = true)
                    val tabsFirst = glass?.style?.tabsFirst == true
                    BarButton(
                        onClick = if (tabsFirst) onSwipeUp else onMore,
                        onLongClick = if (tabsFirst) onMore else onSwipeUp,
                        longClickLabel = if (tabsFirst) "Меню" else "Вкладки",
                        inert = collapsed,
                        modifier = Modifier.size(HripsLayout.BarHeight),
                    ) {
                        when {
                            tabsFirst -> TabsIcon(tabCount, "Вкладки: $tabCount")
                            else -> Icon(HripsIcons.More, "Меню", Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
    }

}

private class AboveStartPosition(
    private val gap: Int,
    private val margin: Int,
    private val shadowPad: Int,
    private val below: Boolean = false,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = (anchorBounds.left - shadowPad).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        if (below) {
            val maxY = (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)
            return IntOffset(x, (anchorBounds.bottom + gap - shadowPad).coerceIn(margin, maxY))
        }
        val y = (anchorBounds.top - popupContentSize.height - gap + shadowPad).coerceAtLeast(margin)
        return IntOffset(x, y)
    }
}

/** Удержание «Назад» и «Вперёд»: только страницы этой вкладки. Читаются один раз, при открытии. */
@Composable
internal fun PageTrailList(
    visible: Boolean,
    onDismiss: () -> Unit,
    tab: Tab,
    forward: Boolean,
    below: Boolean = false,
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
    val list = rememberLazyListState()

    val density = LocalDensity.current
    val shadowPad = 12.dp
    val position = remember(density, below) {
        with(density) { AboveStartPosition(8.dp.roundToPx(), 12.dp.roundToPx(), shadowPad.roundToPx(), below) }
    }
    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        val trail = remember { tab.steps(forward) }
        if (trail.isEmpty()) {
            LaunchedEffect(Unit) { onDismiss() }
            return@Popup
        }
        Box(
            Modifier
                .padding(shadowPad)
                .graphicsLayer {
                    val p = progress.value
                    transformOrigin = TransformOrigin(0.08f, if (below) 0f else 1f)
                    val sc = HripsMotion.MenuFrom + (1f - HripsMotion.MenuFrom) * p
                    scaleX = sc
                    scaleY = sc
                    alpha = (p * 1.8f).coerceIn(0f, 1f)
                },
        ) {
            CompositionLocalProvider(LocalMenuRows provides rows) { FloatingPlate(Modifier.widthIn(min = 248.dp, max = 320.dp)) {
                LazyColumn(
                    Modifier.menuSlide { list.canScrollForward || list.canScrollBackward }.heightIn(max = 340.dp),
                    state = list,
                    contentPadding = PaddingValues(8.dp),
                ) {
                    items(trail, key = { it.index }, contentType = { "step" }) { step ->
                        QuickStepRow(step) {
                            tab.goToStep(step)
                            onDismiss()
                        }
                    }
                }
            } }
        }
    }
}

@Composable
private fun QuickStepRow(step: PageStep, onClick: () -> Unit) {
    val label = step.title.ifBlank { plainHost(step.url) ?: step.url }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).menuRow(onPick = onClick).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Favicon(step.url, 28.dp, fill = true, shape = CircleShape, network = false) { SiteTile(step.url, label, 28.dp, shape = CircleShape) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                step.url.substringAfter("://").removePrefix("www.").trimEnd('/'),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun PillMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    browser: Browser,
    tab: Tab,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onPasteGo: () -> Unit,
    onCloseTab: () -> Unit,
    onCloseAll: () -> Unit,
    fromBottom: Boolean = true,
) {
    val context = LocalContext.current
    val store = browser.store
    var groups by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) { if (expanded) groups = false }

    SegMenuPopup(
        visible = expanded,
        onDismiss = onDismiss,
        position = rememberAnchorMenuPosition(),
        origin = TransformOrigin(0.5f, if (fromBottom) 1f else 0f),
    ) {
        val act: (() -> Unit) -> () -> Unit = { action -> { onDismiss(); action() } }
        val entries = if (groups) {
            groupPickerEntries(
                store = store,
                current = store.groupOf(tab.id),
                onBack = { groups = false },
                onPick = { g ->
                    onDismiss()
                    store.assignTab(tab.id, g)
                    Notices.show("Вкладка добавлена в группу: ${store.groupName(g)}")
                },
                onNew = { onDismiss(); creating = true },
            )
        } else {
            val pinned = store.isPinned(tab.id)
            val second: List<MenuEntry> = if (tab.isPrivate) {
                emptyList()
            } else {
                listOf(
                    MenuEntry(HripsIcons.Folder, "Добавить в группу", submenu = true, onClick = { groups = true }),
                    MenuEntry(
                        if (pinned) HripsIcons.TabUnpin else HripsIcons.TabPin,
                        if (pinned) "Открепить вкладку" else "Закрепить вкладку",
                        onClick = act { store.setPinned(tab.id, !pinned) },
                    ),
                )
            }
            val others = browser.othersOf(tab).size
            val third = listOfNotNull(
                MenuEntry(HripsIcons.Close, "Закрыть вкладку", danger = true, onClick = act(onCloseTab)),
                if (others > 0) MenuEntry(HripsIcons.CloseTabs, "Закрыть остальные ($others)", danger = true, onClick = act { closeOthersWithNotice(browser, tab) }) else null,
                MenuEntry(HripsIcons.CloseTabs, "Закрыть все (${browser.tabs.size})", danger = true, onClick = act(onCloseAll)),
            )
            val query = remember(tab.url) { if (tab.home) null else parseSearch(tab.url)?.second }
            val page = buildList {
                if (query != null) add(MenuEntry(HripsIcons.Copy, "Копировать запрос", onClick = act { copyText(context, query, "Запрос скопирован") }))
                if (tab.soundShown) add(soundEntry(tab, act { tab.toggleMuted() }))
            }
            listOf(page + second, third)
        }
        if (groups) {
            SegMenuColumn(entries)
        } else {
            // Tiles run their own action, the menu closes first: act() already dismisses.
            val quick = buildList {
                if (!tab.home) {
                    add(MenuEntry(HripsIcons.Copy, "Копировать", onClick = act(onCopy)))
                    add(MenuEntry(HripsIcons.Share, "Поделиться", onClick = act(onShare)))
                }
                add(MenuEntry(HripsIcons.Paste, "Вставить", onClick = act(onPasteGo)))
            }
            SegMenuColumn(
                entries,
                header = if (tab.home) null else ({
                    MenuHeader(
                        icon = if (tab.isPrivate) HripsIcons.Mask else HripsIcons.Globe,
                        title = tab.title.ifBlank { tab.url.toUri().host ?: "Страница" },
                        detail = tab.url.removePrefix("https://").removePrefix("http://").removeSuffix("/"),
                        badge = null,
                    )
                }),
                quick = quick,
            )
        }
    }

    if (creating) {
        GroupDialog(
            title = "Новая группа",
            initialName = "",
            initialIcon = 1,
            onSave = { n, i ->
                val g = store.addTabGroup(n, i)
                store.assignTab(tab.id, g.id)
                creating = false
                Notices.show("Вкладка добавлена в группу: ${g.name}")
            },
            onDelete = null,
            onDismiss = { creating = false },
        )
    }
}

@Composable
internal fun LoadFill(fill: LoadFillState, loading: Boolean, ink: Color) {
    // Бесконечная анимация запрашивает кадр на каждый vsync, поэтому живёт только пока страница грузится.
    val sweep = if (loading) {
        rememberInfiniteTransition(label = "barSweep").animateFloat(
            initialValue = -0.4f,
            targetValue = 1.1f,
            animationSpec = infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing)),
            label = "barSweepX",
        )
    } else null
    Box(
        Modifier.fillMaxSize().drawBehind {
            val a = fill.alpha.value
            if (a <= 0.01f) return@drawBehind
            val w = size.width * fill.progress.value.coerceIn(0f, 1f)
            drawRect(ink.copy(alpha = 0.13f * a), size = Size(w, size.height))
            val edge = min(48.dp.toPx(), w)
            if (edge > 1f) {
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, ink.copy(alpha = 0.16f * a)),
                        startX = w - edge,
                        endX = w,
                    ),
                    topLeft = Offset(w - edge, 0f),
                    size = Size(edge, size.height),
                )
            }
            if (sweep != null) {
                val band = size.width * 0.35f
                val x = sweep.value * size.width
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, ink.copy(alpha = 0.10f * a), Color.Transparent),
                        startX = x,
                        endX = x + band,
                    ),
                    topLeft = Offset(x, 0f),
                    size = Size(band, size.height),
                )
            }
        },
    )
}

private const val RING_INDETERMINATE = 0.04f

@Composable
internal fun LoadRing(progress: Float, color: Color) {
    val shown by animateFloatAsState(progress, MaterialTheme.motionScheme.defaultEffectsSpec<Float>(), label = "ring")
    val spin = if (progress < RING_INDETERMINATE) {
        rememberInfiniteTransition(label = "ringSpin").animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
            label = "ringAngle",
        )
    } else null
    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 2.5.dp.toPx()
            val inset = stroke / 2f
            val arc = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = color.copy(alpha = 0.18f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arc,
                style = Stroke(stroke),
            )
            val indeterminate = spin != null && shown < RING_INDETERMINATE
            drawArc(
                color = color,
                startAngle = if (indeterminate) spin.value else -90f,
                sweepAngle = if (indeterminate) 90f else 360f * shown.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arc,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
        Icon(HripsIcons.Close.variant(2f, 14f / 12f), "Остановить", Modifier.size(13.dp))
    }
}

@Composable
internal fun PageMenuGlyph(tab: Tab, iconSize: Dp = 24.dp, ringSize: Dp = 32.dp) {
    val cs = MaterialTheme.colorScheme
    val active = when {
        tab.home -> null
        tab.readerActive -> HripsIcons.Reader
        tab.translated || tab.translating -> HripsIcons.Translate
        tab.desktopMode -> HripsIcons.Desktop
        else -> null
    }
    val warn = !tab.home && !tab.loading && tab.trust == Trust.WARNING
    if (active != null && !warn) {
        Box(
            Modifier.size(ringSize).background(cs.primary.copy(alpha = 0.18f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(active, "Включено действие над страницей", Modifier.size(iconSize - 2.dp), tint = cs.primary) }
    } else {
        SymbolSwap(
            if (tab.home) HripsIcons.Search else active ?: HripsIcons.SiteMenu,
            if (tab.home) "Поиск" else "Меню сайта",
            Modifier.size(iconSize),
            tint = if (warn) cs.error else LocalContentColor.current,
        )
    }
}
