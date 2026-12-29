@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.compose.foundation.LocalIndication
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import kotlinx.coroutines.Job
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun AddressBar(
    tab: Tab,
    browser: Browser,
    onSearch: () -> Unit,
    engine: SearchEngine,
    query: String?,
    onPickEngine: (SearchEngine) -> Unit,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
    inline: Boolean = false,
    inTrack: Boolean = false,
    onSwipeDown: (() -> Unit)? = null,
    onSwipeSide: ((Int) -> Unit)? = null,
    tabIndex: Int = 0,
    canPrev: Boolean = false,
    canNext: Boolean = false,
    onPageOptions: () -> Unit = {},
    homeExtras: (@Composable () -> Unit)? = null,
    onCopy: () -> Unit = {},
    onShare: () -> Unit = {},
    onPasteGo: () -> Unit = {},
    onCloseTab: () -> Unit = {},
    onCloseAll: () -> Unit = {},
) {
    val withPicker = tab.home || query != null
    var menuOpen by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val openMenu = {
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        menuOpen = true
    }
    val shown = when {
        tab.home -> ""
        query != null -> query
        else -> tab.url.removePrefix("https://")
    }
    val cs = MaterialTheme.colorScheme
    val barHeight = (if (inTrack) 36.dp else HeaderBar) * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    val fill = rememberLoadFill(tab)
    val swipe = rememberAddressSwipe()

    @Composable
    fun AddressText(textModifier: Modifier) {
        AnimatedContent(
            targetState = AddressLabel(shown, tabIndex),
            transitionSpec = {
                val d = targetState.tab - initialState.tab
                if (swipe.carrying) EnterTransition.None togetherWith ExitTransition.None using NoSizeAnimation
                else if (d != 0) tabSlide(if (d > 0) 1 else -1)
                else fadeIn(tween(160, delayMillis = 70)) togetherWith fadeOut(tween(90)) using NoSizeAnimation
            },
            contentAlignment = Alignment.Center,
            modifier = textModifier,
            label = "barText",
        ) { label ->
            val text = label.text
            val style = MaterialTheme.typography.bodyLarge
            if (text.isEmpty()) {
                Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(HripsIcons.Search, null, Modifier.size(20.dp), tint = cs.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text("Искать или задать вопрос", maxLines = 1, overflow = TextOverflow.Ellipsis, style = style, color = cs.onSurfaceVariant)
                }
            } else {
                Text(
                    text,
                    modifier = Modifier.padding(horizontal = 4.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    style = style,
                    color = cs.onSurface,
                )
            }
        }
    }

    val audioTarget = if (tab.soundShown) 36.dp else 0.dp
    val audioPad = animateDpAsState(audioTarget, tween(200), label = "audioPad")
    val sidePad = if (inline) (if (withPicker) 112.dp else 72.dp) else (if (withPicker) 76.dp else 44.dp)
    val density = LocalDensity.current
    val swipePx = with(density) { 36.dp.toPx() }
    val swipeDownNow by rememberUpdatedState(onSwipeDown)
    val swipeSideNow by rememberUpdatedState(onSwipeSide)
    val canPrevNow by rememberUpdatedState(canPrev)
    val canNextNow by rememberUpdatedState(canNext)

    @Composable
    fun BarBody(capsuleModifier: Modifier) {
        AddressCapsule(
            inTrack = inTrack,
            modifier = capsuleModifier.height(barHeight).originAnchor("search").then(
                if (onSwipeDown == null && onSwipeSide == null) Modifier else Modifier.pointerInput(onSwipeDown != null, onSwipeSide != null) {
                    var dx = 0f
                    var dy = 0f
                    var fired = false
                    var sideways: Boolean? = null
                    val tracker = VelocityTracker()
                    detectDragGestures(
                        onDragStart = {
                            dx = 0f; dy = 0f; fired = false; sideways = null
                            tracker.resetTracking()
                            swipe.grab()
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            tracker.addPointerInputChange(change)
                            dx += amount.x
                            dy += amount.y
                            val side = sideways ?: (abs(dx) > abs(dy)).also { sideways = it }
                            if (side) {
                                if (swipeSideNow != null && swipe.drag(dx, canPrevNow, canNextNow)) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            } else {
                                val down = swipeDownNow
                                if (!fired && down != null && dy > swipePx) {
                                    fired = true
                                    haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                                    down()
                                }
                            }
                        },
                        onDragEnd = {
                            val dir = if (sideways == true && swipeSideNow != null) {
                                swipe.turn(dx, tracker.calculateVelocity().x, canPrevNow, canNextNow)
                            } else 0
                            if (dir == 0) swipe.settle()
                            else {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                swipe.go(dir) { swipeSideNow?.invoke(dir) }
                            }
                        },
                        onDragCancel = { swipe.settle() },
                    )
                },
            ),
        ) {
          Box(Modifier.fillMaxSize()) {
            if (fill.visible) LoadFill(fill, tab.loading, cs.onSurface)
            Box(
                Modifier.fillMaxSize().sidePaddingOf { sidePad + audioPad.value }.graphicsLayer { with(swipe) { place() } }.holdSlide().secondaryClick { menuOpen = true }.combinedClickable(
                    onClickLabel = "Ввести запрос или адрес",
                    onLongClickLabel = "Действия с адресом",
                    onLongClick = openMenu,
                    onClick = onSearch,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AddressText(Modifier.weight(1f, fill = false))
                    if (inline && !withPicker) {
                        BarButton(onClick = onPageOptions, modifier = Modifier.size(28.dp)) { PageMenuGlyph(tab, iconSize = 18.dp, ringSize = 24.dp) }
                    }
                }
            }
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                if (inline) {
                    BarButton(onClick = onCloseTab, modifier = Modifier.padding(start = 2.dp).size(36.dp)) {
                        Icon(HripsIcons.Close, "Закрыть вкладку", Modifier.size(18.dp))
                    }
                }
                if (withPicker) {
                    Box(Modifier.padding(start = HripsLayout.chipInset(barHeight))) { EnginePicker(engine, glass = browser.store.glass.enabled, bar = barHeight, onPick = onPickEngine) }
                } else if (inline) {
                    Spacer(Modifier.width(6.dp))
                    TabSiteIcon(tab, 18.dp, shape = CircleShape)
                } else {
                    BarButton(onClick = onPageOptions, modifier = Modifier.size(40.dp)) { PageMenuGlyph(tab) }
                }
                Spacer(Modifier.weight(1f))
                if (tab.home) {
                    homeExtras?.invoke()
                    Spacer(Modifier.width(4.dp))
                } else {
                    SoundSlot(tab, 24.dp, touch = 36.dp)
                    BarButton(modifier = Modifier.size(40.dp), onClick = { tab.reloadOrStop() }, enabled = !tab.home) { ReloadGlyph(tab) }
                }
            }

            PillMenu(
                expanded = menuOpen,
                onDismiss = { menuOpen = false },
                browser = browser,
                tab = tab,
                fromBottom = false,
                onCopy = onCopy,
                onShare = onShare,
                onPasteGo = onPasteGo,
                onCloseTab = onCloseTab,
                onCloseAll = onCloseAll,
            )
          }
        }
    }

        val measurer = rememberTextMeasurer()
        val label = shown.ifEmpty { "Искать или задать вопрос" }
        val textStyle = MaterialTheme.typography.bodyLarge
        val textDp = remember(measurer, label, textStyle, density) {
            with(density) { measurer.measure(AnnotatedString(label), textStyle, maxLines = 1).size.width.toDp() }
        }
        val chrome = (sidePad + audioTarget) * 2 + 8.dp + (if (shown.isEmpty()) 28.dp else 0.dp)
        val wanted = animateDpAsState(maxOf(560.dp, textDp + chrome), tween(220), label = "barWidth")
        BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
            val availW = maxWidth
            Row(verticalAlignment = Alignment.CenterVertically) {
                // На широком планшете поле растёт вместе с окном, но не на всю шапку.
                val roomy = (availW * 0.86f).coerceAtMost(680.dp)
                BarBody(Modifier.widthOf { maxOf(wanted.value, roomy).coerceAtMost(availW) })
            }
        }
}

private data class AddressLabel(val text: String, val tab: Int)

private fun Browser.selectById(id: String) {
    tabs.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { currentIndex = it }
}

private fun Browser.closeById(id: String) {
    tabs.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { closeTab(it) }
}

internal fun Browser.contextTabs(of: Tab): List<Tab> {
    if (of.isPrivate) return tabs.filter { it.isPrivate }
    val group = store.groupOf(of.id)
    return tabs.filter { !it.isPrivate && store.groupOf(it.id) == group }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TabStrip(browser: Browser, above: Boolean = false, classic: ClassicHeader? = null) {
    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var settlingId by remember { mutableStateOf<String?>(null) }
    val settleJob = remember { arrayOfNulls<Job>(1) }
    val scope = rememberCoroutineScope()
    val release: () -> Unit = {
        val id = draggingId
        if (id != null) {
            draggingId = null
            settlingId = id
            settleJob[0]?.cancel()
            settleJob[0] = scope.launch {
                val a = Animatable(dragOffset)
                a.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow)) { dragOffset = value }
                dragOffset = 0f
                if (settlingId == id) settlingId = null
            }
        }
    }

    val shown = browser.contextTabs(browser.current)
    val shownNow by rememberUpdatedState(shown)
    val seen = remember { shown.map { it.id }.toMutableSet() }
    val lastSize = remember { intArrayOf(shown.size) }

    LaunchedEffect(browser.current.id, shown.size) {
        seen.retainAll(shown.mapTo(HashSet()) { it.id })
        val grew = shown.size > lastSize[0]
        lastSize[0] = shown.size
        val index = shown.indexOfFirst { it.id == browser.current.id }
        if (index < 0) return@LaunchedEffect
        if (!grew) {
            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == index }
            if (!visible) listState.animateScrollToItem(index)
            return@LaunchedEffect
        }
        repeat(30) {
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == index }
            if (item == null) {
                listState.animateScrollToItem(index)
            } else {
                val end = info.viewportEndOffset - info.afterContentPadding
                val start = info.viewportStartOffset + info.beforeContentPadding
                val delta = when {
                    item.offset + item.size > end -> item.offset + item.size - end
                    item.offset < start -> item.offset - start
                    else -> 0
                }
                if (delta != 0) listState.scrollBy(delta.toFloat())
            }
            withFrameNanos { }
        }
    }

    // Одна общая дорожка: вкладки делят её поровну, а когда становится тесно, прокручиваются.
    val tabHeight = (if (classic != null) 36.dp else 30.dp) * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
    val selectedColor = classic?.paper ?: selectedFill()
    val idleColor = classic?.idle ?: selectedColor.copy(alpha = 0f)
    val dragColor = selectedColor.compositeOver(MaterialTheme.colorScheme.surface)
    val lineColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val track: @Composable (@Composable () -> Unit) -> Unit = { body ->
        if (classic != null) Box(Modifier.fillMaxWidth().padding(top = 6.dp)) { body() }
        else HeaderPill(
            Modifier.fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = if (above) 4.dp else 0.dp, bottom = if (above) 2.dp else 8.dp),
        ) { body() }
    }
    track {
    BoxWithConstraints(if (classic != null) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().padding(TrackPad)) {
        val count = shown.size.coerceAtLeast(1)
        val share = if (classic != null) ((maxWidth - ClassicEdge * 2 - ClassicAdd - TabGap * (count - 1)) / count).coerceIn(ClassicMinWidth, ClassicMaxWidth)
        else ((maxWidth - TabGap * (count - 1)) / count).coerceAtLeast(TabMinWidth)
        val tabWidth = animateDpAsState(share, MaterialTheme.motionScheme.defaultSpatialSpec<Dp>(), label = "tabShare")
        Row(verticalAlignment = Alignment.CenterVertically) {
        LazyRow(
            (if (classic != null) Modifier.weight(1f, fill = false) else Modifier.fillMaxWidth().clip(CircleShape)).wheelScroll(listState),
            state = listState,
            contentPadding = PaddingValues(horizontal = if (classic != null) ClassicEdge else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(TabGap),
        ) {
            itemsIndexed(shown, key = { _, t -> t.id }) { i, t ->
                val id = t.id
                val grow = remember(id) { Animatable(if (seen.add(id)) 0f else 1f) }
                LaunchedEffect(id) {
                    if (grow.value < 1f) grow.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow))
                }
                val growing by remember(grow) { derivedStateOf { grow.value < 1f } }
                val dragging = draggingId == id
                val held = dragging || settlingId == id
                val isCurrent = t.id == browser.current.id
                val tabColor = animateColorAsState(
                    if (dragging) dragColor else if (isCurrent) selectedColor else idleColor,
                    MaterialTheme.motionScheme.defaultEffectsSpec<Color>(),
                    label = "tabStripColor",
                )
                val lift by animateFloatAsState(if (dragging) 1.03f else 1f, MaterialTheme.motionScheme.fastSpatialSpec<Float>(), label = "tabLift")
                val shadow by animateDpAsState(if (dragging && classic == null) 4.dp else 0.dp, label = "tabShadow")
                val closable = classic != null || isCurrent || share >= TabCloseWidth
                // Черта только между двумя невыбранными соседями: выбранную вкладку и так отделяет её подложка.
                val line = animateFloatAsState(
                    if (i > 0 && !held && !isCurrent && shown[i - 1].id != browser.current.id && idleColor.alpha == 0f) 1f else 0f,
                    MaterialTheme.motionScheme.fastEffectsSpec<Float>(),
                    label = "tabLine",
                )
                Surface(
                    onClick = { browser.selectById(id) },
                    shape = if (classic != null) ClassicTabShape else CircleShape,
                    color = Color.Transparent, // заливка ниже, только при рисовании
                    shadowElevation = shadow,
                    modifier = Modifier
                        .semantics { this.selected = isCurrent }
                        .layout { m, _ ->
                            val p = m.measure(Constraints.fixed(tabWidth.value.toPx().toInt().coerceAtLeast(0), tabHeight.roundToPx()))
                            val w = (p.width * grow.value).roundToInt()
                            layout(w, p.height) { p.place(0, 0) }
                        }
                        .drawBehind {
                            if (line.value > 0.01f) {
                                val x = -(TabGap / 2).toPx()
                                drawLine(lineColor, Offset(x, size.height * 0.25f), Offset(x, size.height * 0.75f), 1.dp.toPx(), alpha = line.value)
                            }
                        }
                        .then(if (growing) Modifier.clipToBounds() else Modifier)
                        .then(if (held) Modifier.zIndex(1f) else Modifier.zIndex(if (isCurrent) 0.5f else 0f).animateItem(fadeInSpec = null))
                        .middleClick { browser.closeById(id) }
                        .graphicsLayer {
                            translationX = if (held) dragOffset else 0f
                            scaleX = lift
                            scaleY = lift
                            alpha = grow.value
                        }
                        .pointerInput(id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    settleJob[0]?.cancel()
                                    settlingId = null
                                    draggingId = id
                                    dragOffset = 0f
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.x
                                    val infos = listState.layoutInfo.visibleItemsInfo
                                    val me = infos.firstOrNull { it.key == id } ?: return@detectDragGesturesAfterLongPress
                                    val from = me.index
                                    if (shownNow.getOrNull(from)?.id != id) return@detectDragGesturesAfterLongPress
                                    val center = me.offset + me.size / 2f + dragOffset
                                    val target = infos.firstOrNull { it.key != id && center >= it.offset && center <= it.offset + it.size }
                                    if (target != null) {
                                        val fullFrom = browser.tabs.indexOfFirst { it.id == id }
                                        val fullTo = browser.tabs.indexOfFirst { it.id == target.key }
                                        if (fullFrom < 0 || fullTo < 0) return@detectDragGesturesAfterLongPress
                                        browser.moveTab(fullFrom, fullTo)
                                        val newOffset = if (target.index > from) target.offset + target.size - me.size else target.offset
                                        dragOffset += me.offset - newOffset
                                    }
                                },
                                onDragEnd = { release() },
                                onDragCancel = { release() },
                            )
                        }
                        .then(if (classic != null) Modifier.classicTab(joined = isCurrent || dragging) { tabColor.value }.fillMaxSize() else Modifier),
                ) {
                    Box(Modifier.fillMaxSize().then(if (classic != null) Modifier else Modifier.drawBehind { drawRect(tabColor.value) })) {
                        Row(
                            if (classic != null) Modifier.align(Alignment.CenterStart).padding(start = 12.dp, end = 34.dp)
                            else Modifier.align(Alignment.Center).padding(horizontal = if (closable) 34.dp else 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TabGlyph(t, size = 16.dp)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                t.label(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isCurrent) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        if (closable) {
                            IconButton(
                                onClick = { browser.closeById(id) },
                                modifier = (if (classic != null) Modifier.align(Alignment.CenterEnd).padding(end = 4.dp) else Modifier.align(Alignment.CenterStart).padding(start = 2.dp)).size(28.dp),
                            ) {
                                Icon(HripsIcons.Close, "Закрыть вкладку: ${t.label()}", Modifier.size(17.dp))
                            }
                        }
                    }
                }
            }
        }
        if (classic != null) Box(Modifier.width(ClassicAdd), contentAlignment = Alignment.Center) {
            NewTabButton(browser, Modifier.size(34.dp).clip(CircleShape).background(idleColor))
        }
        }
    }
}
}

private fun Browser.swapNeighbor(shown: List<Tab>, id: String, forward: Boolean): Boolean {
    val i = shown.indexOfFirst { it.id == id }
    val other = shown.getOrNull(if (forward) i + 1 else i - 1) ?: return false
    val from = tabs.indexOfFirst { it.id == id }
    val to = tabs.indexOfFirst { it.id == other.id }
    if (from < 0 || to < 0) return false
    moveTab(from, to)
    return true
}

@Composable
internal fun VerticalTabs(browser: Browser, modifier: Modifier = Modifier) {
    val shown = browser.contextTabs(browser.current)
    val shownNow by rememberUpdatedState(shown)
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val pitch = with(LocalDensity.current) { (40.dp + 2.dp).toPx() }
    Column(
        modifier.width(248.dp).fillMaxHeight().padding(start = 12.dp, end = 8.dp, top = 2.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(20.dp)).background(flatFill()).padding(6.dp),
    ) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(shown, key = { it.id }) { t ->
                val id = t.id
                val isCurrent = id == browser.current.id
                val dragging = draggingId == id
                Surface(
                    onClick = { browser.selectById(id) },
                    shape = RoundedCornerShape(14.dp),
                    color = when {
                        dragging -> selectedFill().compositeOver(cs.surface)
                        isCurrent -> selectedFill()
                        else -> Color.Transparent
                    },
                    shadowElevation = if (dragging) 8.dp else 0.dp,
                    modifier = Modifier
                        .fillMaxWidth().height(40.dp)
                        .semantics { this.selected = isCurrent }
                        .then(if (dragging) Modifier.zIndex(1f) else Modifier.animateItem())
                        .graphicsLayer { translationY = if (dragging) dragOffset else 0f }
                        .pointerInput(id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    draggingId = id
                                    dragOffset = 0f
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                    if (dragOffset > pitch / 2 && browser.swapNeighbor(shownNow, id, forward = true)) dragOffset -= pitch
                                    else if (dragOffset < -pitch / 2 && browser.swapNeighbor(shownNow, id, forward = false)) dragOffset += pitch
                                },
                                onDragEnd = { draggingId = null; dragOffset = 0f },
                                onDragCancel = { draggingId = null; dragOffset = 0f },
                            )
                        },
                ) {
                    Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        TabGlyph(t, size = 18.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            t.label(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isCurrent) cs.onSurface else cs.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { browser.closeById(id) },
                            modifier = Modifier.size(32.dp),
                        ) { Icon(HripsIcons.Close, "Закрыть вкладку: ${t.label()}", Modifier.size(18.dp)) }
                    }
                }
            }
        }
        Surface(
            onClick = { browser.newTab(incognito = browser.current.isPrivate) },
            shape = RoundedCornerShape(14.dp),
            color = Color.Transparent,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(40.dp),
        ) {
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(HripsIcons.Add, null, Modifier.size(20.dp), tint = cs.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Text("Новая вкладка", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun InlineTabsRow(browser: Browser, showTabs: Boolean, modifier: Modifier = Modifier, address: @Composable (inTrack: Boolean) -> Unit) {
    val shown = browser.contextTabs(browser.current)
    val shownNow by rememberUpdatedState(shown)
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scroll = rememberScrollState()
    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val gap = 4.dp
    val barHeight = 36.dp * density.fontScale.coerceIn(1f, 1.6f)
    val others = if (showTabs) (shown.size - 1).coerceAtLeast(0) else 0
    val inTrack = others > 0
    val lineColor = cs.onSurface.copy(alpha = 0.16f)
    val dragColor = selectedFill().compositeOver(cs.surface)
    // Вкладки и адрес лежат в одной дорожке, адрес занимает место выбранной вкладки.
    val track: @Composable (@Composable () -> Unit) -> Unit = { body -> if (inTrack) HeaderPill(modifier) { body() } else Box(modifier) { body() } }
    track {
    BoxWithConstraints(if (inTrack) Modifier.fillMaxWidth().padding(TrackPad).clip(CircleShape) else Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val total = maxWidth
        val activeW = if (others == 0) total else (total * 0.5f).coerceIn(300.dp, 520.dp).coerceAtMost(total)
        val otherW = if (others == 0) 0.dp else ((total - activeW - gap * others) / others).coerceIn(52.dp, 150.dp)
        val widths by rememberUpdatedState(activeW to otherW)
        LaunchedEffect(browser.current.id, shown.size, showTabs) {
            if (!showTabs) return@LaunchedEffect
            val idx = shown.indexOfFirst { it.id == browser.current.id }
            if (idx < 0 || scroll.maxValue <= 0) return@LaunchedEffect
            val x = with(density) { (otherW + gap).toPx() * idx }
            val view = with(density) { total.toPx() }
            scroll.animateScrollTo((x - (view - with(density) { activeW.toPx() }) / 2f).toInt().coerceIn(0, scroll.maxValue))
        }
        Row(
            Modifier.horizontalScroll(scroll),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            shown.forEachIndexed { i, t ->
                key(t.id) {
                    val id = t.id
                    val isCurrent = id == browser.current.id
                    if (isCurrent || showTabs) {
                        val w = animateDpAsState(if (isCurrent) activeW else otherW, MaterialTheme.motionScheme.defaultSpatialSpec<Dp>(), label = "inlineTabW")
                        val dragging = draggingId == id
                        if (isCurrent) {
                            Box(Modifier.widthOf { w.value }) { address(inTrack) }
                        } else {
                            Surface(
                                onClick = { browser.selectById(id) },
                                shape = CircleShape,
                                color = if (dragging) dragColor else Color.Transparent,
                                shadowElevation = if (dragging) 4.dp else 0.dp,
                                modifier = Modifier
                                    .widthOf { w.value }.height(barHeight)
                                    .drawBehind {
                                        if (i > 0 && !dragging && shown[i - 1].id != browser.current.id) {
                                            val x = -(gap / 2).toPx()
                                            drawLine(lineColor, Offset(x, size.height * 0.25f), Offset(x, size.height * 0.75f), 1.dp.toPx())
                                        }
                                    }
                                    .then(if (dragging) Modifier.zIndex(1f) else Modifier)
                                    .graphicsLayer { translationX = if (dragging) dragOffset else 0f }
                                    .pointerInput(id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                draggingId = id
                                                dragOffset = 0f
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDrag = { change, amount ->
                                                change.consume()
                                                dragOffset += amount.x
                                                val list = shownNow
                                                val i = list.indexOfFirst { it.id == id }
                                                val forward = dragOffset > 0
                                                val neighbor = list.getOrNull(if (forward) i + 1 else i - 1) ?: return@detectDragGesturesAfterLongPress
                                                val (aw, ow) = widths
                                                val nw = if (neighbor.id == browser.current.id) aw else ow
                                                val pitch = with(density) { ((ow + nw) / 2 + gap).toPx() }
                                                if (abs(dragOffset) > pitch / 2 && browser.swapNeighbor(list, id, forward)) {
                                                    dragOffset += if (forward) -pitch else pitch
                                                }
                                            },
                                            onDragEnd = { draggingId = null; dragOffset = 0f },
                                            onDragCancel = { draggingId = null; dragOffset = 0f },
                                        )
                                    },
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    TabGlyph(t, size = 18.dp, audioGap = 4.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        t.label(),
                                        maxLines = 1,
                                        overflow = TextOverflow.Clip,
                                        softWrap = false,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
}

@Composable
internal fun SiteHeaderTheme(siteColor: () -> Color?, glass: Boolean = false, paint: Boolean = true, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val site = siteColor()
    // Плавный переход рисует только фон. Палитра меняется один раз, а [content] стоит на одном месте: шапка
    // с вкладками не пересобирается на каждом кадре и не создаётся заново между главной и сайтом.
    val bg = animateColorAsState(site ?: cs.surface, tween(250), label = "siteHeaderBg")
    val scheme = remember(cs, site, glass) { if (site == null) cs else if (glass) siteBarScheme(cs, site, glass = true) else siteHeaderScheme(cs, site) }
    val ink = if (site == null) LocalContentColor.current else scheme.onSurface
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MaterialTheme.motionScheme,
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
    ) {
        CompositionLocalProvider(LocalContentColor provides ink, LocalIndication provides remember(ink) { PressHighlight(ink) }) {
            Box(Modifier.fillMaxWidth().drawBehind { if (paint && site != null && !glass) drawRect(bg.value) }) { content() }
        }
    }
}

private fun siteHeaderScheme(cs: ColorScheme, bg: Color): ColorScheme {
    val dark = bg.luminance() <= 0.179f
    val fg = siteInk(bg, dark)
    return cs.copy(
        surface = bg,
        background = bg,
        onSurface = fg,
        onBackground = fg,
        onSurfaceVariant = fg.copy(alpha = 0.72f),
        surfaceContainerLowest = lerp(bg, fg, 0.02f),
        surfaceContainerLow = lerp(bg, fg, 0.05f),
        surfaceContainer = lerp(bg, fg, 0.08f),
        surfaceContainerHigh = lerp(bg, fg, 0.12f),
        surfaceContainerHighest = lerp(bg, fg, 0.18f),
        primary = fg,
        onPrimary = bg,
        secondaryContainer = lerp(bg, fg, 0.18f),
    )
}

/** Заливка кнопок шапки, когда под ней обои главной (планшет). null: обычный фон, хватает лёгкого налёта. */
internal val LocalHeaderFill = compositionLocalOf<Color?> { null }

@Composable
internal fun flatFill(): Color = LocalHeaderFill.current ?: MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)

/** Выбранная вкладка на дорожке: в светлой шапке светлее дорожки, в тёмной ярче неё. */
@Composable
internal fun selectedFill(): Color {
    val cs = MaterialTheme.colorScheme
    return when {
        cs.onSurface.luminance() > cs.surface.luminance() -> cs.onSurface.copy(alpha = 0.16f)
        // Светлое стекло на белом сайте само почти белое: белая вкладка на нём пропадала.
        LocalHeaderGlass.current != null -> cs.onSurface.copy(alpha = 0.10f)
        else -> lerp(cs.surface, Color.White, 0.7f)
    }
}

/** Высота капсул шапки: место под палец как на телефоне, 44 dp как в Safari. */
internal val HeaderBar = 44.dp

private val TrackPad = 4.dp
private val TabGap = 2.dp
private val TabMinWidth = 136.dp
private val TabCloseWidth = 160.dp

/**
 * Шапка планшета: кнопки по краям, адрес ровно посередине окна, даже если справа кнопок больше. Когда для этого
 * тесно или [fill], середина занимает всё место между кнопками.
 */
@Composable
internal fun TabletToolbar(
    fill: Boolean,
    modifier: Modifier = Modifier,
    leading: @Composable () -> Unit,
    trailing: @Composable () -> Unit,
    center: @Composable () -> Unit,
) {
    Layout(contents = listOf(leading, center, trailing), modifier = modifier) { (left, middle, right), constraints ->
        val gap = 12.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val l = left.map { it.measure(loose) }
        val r = right.map { it.measure(loose) }
        val lw = l.sumOf { it.width }
        val rw = r.sumOf { it.width }
        val width = constraints.maxWidth
        val even = width - 2 * (maxOf(lw, rw) + gap)
        val centered = !fill && even >= 400.dp.roundToPx()
        val mw = (if (centered) even else width - lw - rw - 2 * gap).coerceAtLeast(0)
        val m = middle.map { it.measure(loose.copy(minWidth = mw, maxWidth = mw)) }
        val height = (l + m + r).maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            var x = 0
            l.forEach { it.placeRelative(x, (height - it.height) / 2); x += it.width }
            val mx = if (centered) (width - mw) / 2 else lw + gap
            m.forEach { it.placeRelative(mx, (height - it.height) / 2) }
            x = width - rw
            r.forEach { it.placeRelative(x, (height - it.height) / 2); x += it.width }
        }
    }
}

@Composable
private fun AddressCapsule(inTrack: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    if (inTrack) Surface(modifier = modifier, shape = CircleShape, color = selectedFill(), content = content)
    else HeaderPill(modifier, content = content)
}

@Composable
internal fun ToolbarGroup(
    horizontalPadding: Dp = 2.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val rowModifier = Modifier.height(HeaderBar * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)).padding(horizontal = horizontalPadding)
    HeaderPill(press = true) { Row(rowModifier, verticalAlignment = Alignment.CenterVertically, content = content) }
}

internal fun siteInk(bg: Color, dark: Boolean): Color {
    val neutral = if (dark) Color(0xFFF3F3F3) else Color(0xFF1A1A1A)
    return lerp(neutral, siteInkRaw(bg, dark), 0.4f)
}

private fun siteInkRaw(bg: Color, dark: Boolean): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(bg.toArgb(), hsv)
    val k = (hsv[1] / 0.12f).coerceIn(0f, 1f)
    fun contrast(a: Float, b: Float) = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
    val bgLum = bg.luminance()
    if (dark) {
        hsv[1] = k * minOf(hsv[1], 0.28f)
        hsv[2] = 0.95f
        var ink = Color(android.graphics.Color.HSVToColor(hsv))
        var guard = 0
        while (contrast(ink.luminance(), bgLum) < 5f && hsv[2] < 1f && guard++ < 8) {
            hsv[2] = minOf(1f, hsv[2] + 0.02f)
            ink = Color(android.graphics.Color.HSVToColor(hsv))
        }
        return ink
    }
    hsv[1] = k * minOf(0.85f, hsv[1] * 0.6f + 0.4f)
    hsv[2] = 0.26f
    var ink = Color(android.graphics.Color.HSVToColor(hsv))
    var guard = 0
    while (contrast(ink.luminance(), bgLum) < 5f && hsv[2] > 0.04f && guard++ < 12) {
        hsv[2] = maxOf(0.04f, hsv[2] - 0.03f)
        ink = Color(android.graphics.Color.HSVToColor(hsv))
    }
    return if (k == 0f) Color(0xFF1A1A1A) else ink
}
