package com.hrips.browser

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.core.net.toUri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Тёмные чернила для светлых обоев: холодный графит под цвет елей, а не чистый чёрный. */
internal val WallpaperInk = Color(0xFF1B2133)

internal fun wallpaperInk(art: WallpaperArt?, fallback: Color): Color = when {
    art == null -> fallback
    art.bright -> WallpaperInk
    else -> Color.White
}

/**
 * Светлым обоям — лёгкая белая дымка сверху (логотип и подписи), тёмным — мягкое затемнение к низу.
 * Раньше любое фото накрывалось одинаковым чёрным градиентом, и светлая картинка становилась серой.
 */
@Composable
internal fun WallpaperBackdrop(art: WallpaperArt) {
    Image(art.bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = art.focus)
    val veil = remember(art.bright) {
        if (art.bright) Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.22f),
            0.34f to Color.White.copy(alpha = 0.06f),
            0.72f to Color.Transparent,
            1f to Color.White.copy(alpha = 0.10f),
        ) else Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.20f),
            0.4f to Color.Black.copy(alpha = 0.04f),
            1f to Color.Black.copy(alpha = 0.32f),
        )
    }
    Box(Modifier.fillMaxSize().background(veil))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StartPage(store: Store, wallpaper: WallpaperArt?, onOpen: (String) -> Unit, onSearch: () -> Unit, onScanQr: () -> Unit, onSearchImage: () -> Unit, modifier: Modifier = Modifier, engine: SearchEngine? = null, onPickEngine: ((SearchEngine) -> Unit)? = null, showSearch: Boolean = true, backdrop: Boolean = true, headerPx: () -> Int = { 0 }, onScrolled: (Boolean) -> Unit = {}) {
    val wide = isWideWindow()
    val textColor = wallpaperInk(wallpaper, MaterialTheme.colorScheme.onSurface)
    // На фото подписям нужна подложка-ореол: светлый на светлых обоях, тень на тёмных.
    val labelStyle = MaterialTheme.typography.bodySmall.let { base ->
        when {
            wallpaper == null -> base
            wallpaper.bright -> base.copy(shadow = Shadow(Color.White.copy(alpha = 0.75f), Offset.Zero, 10f))
            else -> base.copy(shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 1.5f), 6f))
        }
    }
    var showAdd by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<Entry?>(null) }
    var toEdit by remember { mutableStateOf<Entry?>(null) }
    var menuKey by remember { mutableStateOf<String?>(null) }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()
    val drag = remember { DialDrag() }
    val onScrolledNow by rememberUpdatedState(onScrolled)
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 4 }.collect { onScrolledNow(it) }
    }
    val screenW = LocalWindowInfo.current.containerDpSize.width.value.toInt()
    val barMax = if (wide) (screenW * 0.4375f).dp.coerceIn(360.dp, 640.dp) else 640.dp
    val islandSpace = if (wide) 0.dp else HripsLayout.phoneIslandSpace(HripsLayout.phoneBarButton(screenW)) + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(modifier.fillMaxSize()) {
    // На планшете обои рисует BrowserScreen: они лежат под всем окном, включая шапку.
    if (wallpaper != null && backdrop) WallpaperBackdrop(wallpaper)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val gap = HripsSpace.S
        val inner = maxWidth.coerceAtMost(880.dp) - HripsSpace.L * 2
        // Столбцы и размер значков — из настроек «Ярлыки на главной», отдельно для телефона и планшета.
        val grid = dialGrid(
            innerDp = inner.value,
            wide = wide,
            cols = if (wide) store.dialTabletCols else store.dialPhoneCols,
            size = if (wide) store.dialTabletSize else store.dialPhoneSize,
        )
        val cols = grid.cols
        val tile = grid.tileDp.dp
        val tileR = tile * 0.38f
        val cellLabel = if (grid.compact) labelStyle.copy(fontSize = 11.sp, lineHeight = 14.sp) else labelStyle
        val total = store.speedDial.size + 1
        val lastRow = total % cols
        val splitAt = if (lastRow == 0) -1 else total - lastRow
        val padSpan = if (lastRow == 0) 0 else cols - lastRow
        // Планшет: блок стоит чуть выше середины свободного места, а не прижат к шапке.
        val density = LocalDensity.current
        val rows = (total + cols - 1) / cols
        val block = START_LOGO_BLOCK + (tile + 44.dp) * rows
        val room = maxHeight
        val headerNow by rememberUpdatedState(headerPx)
        val padding = remember(density, room, block, wide, islandSpace) {
            HeaderPadding(PaddingValues(start = HripsSpace.L, top = HripsSpace.XL, end = HripsSpace.L, bottom = HripsSpace.XL + islandSpace)) {
                val header = with(density) { headerNow().toDp() }
                header + if (wide) startDrop(room.value - header.value, block.value).dp else 0.dp
            }
        }
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(cols * 2),
            modifier = Modifier.widthIn(max = 880.dp).fillMaxSize(),
            contentPadding = padding,
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalArrangement = Arrangement.spacedBy(grid.rowGapDp.dp),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        painter = painterResource(R.drawable.logo_panda),
                        contentDescription = "Panda",
                        modifier = Modifier.height(if (wide) 104.dp else if (showSearch) 72.dp else 88.dp),
                        contentScale = ContentScale.Fit,
                        colorFilter = ColorFilter.tint(textColor),
                    )
                    if (showSearch) Spacer(Modifier.height(HripsSpace.XL))
                    val searchHeight = 56.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
                    if (showSearch) Surface(
                        onClick = onSearch,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.widthIn(max = barMax).fillMaxWidth().height(searchHeight).originAnchor("search"),
                    ) {
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            if (engine != null && onPickEngine != null) {
                                Box(Modifier.padding(start = 6.dp)) { EnginePicker(engine, glass = store.glass.enabled, onPick = onPickEngine) }
                            } else {
                                Box(Modifier.width(56.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                    Icon(HripsIcons.Search, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Text(
                                "Искать или задать вопрос",
                                modifier = Modifier.weight(1f).padding(start = if (engine != null && onPickEngine != null) 10.dp else 0.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Box(
                                Modifier.width(40.dp).fillMaxHeight().clip(CircleShape).clickable(role = Role.Button, onClick = onSearchImage),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(HripsIcons.Image, "Поиск по фото", Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Box(
                                Modifier.width(40.dp).fillMaxHeight().clip(CircleShape).clickable(onClick = onScanQr),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(HripsIcons.QrScan, "Сканировать QR-код", Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                    }
                }
            }

            val dial = store.speedDial.toList()
            val dialTile: @Composable LazyGridItemScope.(Entry) -> Unit = { e ->
                val k = tileKey(e)
                val lifted = drag.key == k
                val settling = drag.settling == k
                val scale by animateFloatAsState(
                    if (lifted) 1.14f else 1f,
                    spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
                    label = "dialLift",
                )
                val elevation by animateDpAsState(if (lifted) 16.dp else 0.dp, label = "dialElevation")
                val tileSource = remember(k) { MutableInteractionSource() }
                val tileCtx = androidx.compose.ui.platform.LocalContext.current
                LaunchedEffect(tileSource, e.url) {
                    tileSource.interactions.collect { i ->
                        if (i is androidx.compose.foundation.interaction.PressInteraction.Press) {
                            val host = runCatching { e.url.toUri().host }.getOrNull()
                            (tileCtx.applicationContext as? HripsApp)?.browserIfReady?.connectHost(host)
                        }
                    }
                }
                val press = rememberPress(tileSource)

                fun reorder() {
                    val infos = gridState.layoutInfo.visibleItemsInfo
                    val me = infos.firstOrNull { it.key == k } ?: return
                    val cx = drag.startOffset.x + drag.delta.x + me.size.width / 2f
                    val cy = drag.startOffset.y + drag.delta.y + me.size.height / 2f
                    val keys = store.speedDial.map { tileKey(it) }
                    val target = infos.firstOrNull {
                        it.key != k && it.key in keys &&
                            cx >= it.offset.x && cx < it.offset.x + it.size.width &&
                            cy >= it.offset.y && cy < it.offset.y + it.size.height
                    } ?: return
                    val from = keys.indexOf(k)
                    val to = keys.indexOf(target.key)
                    if (from >= 0 && to >= 0 && from != to) {
                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        store.moveDial(from, to)
                    }
                }

                fun finish() {
                    if (drag.key != k) return
                    val from = drag.translation(gridState, k)
                    val wasMoved = drag.moved
                    drag.key = null
                    drag.settling = k
                    store.saveDial()
                    scope.launch {
                        drag.settle.snapTo(from)
                        if (!wasMoved) menuKey = k
                        drag.settle.animateTo(Offset.Zero, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow))
                        if (drag.settling == k) drag.settling = null
                    }
                }

                Box(
                    Modifier
                        .then(if (lifted || settling) Modifier else Modifier.animateItem())
                        .zIndex(if (lifted || settling) 1f else 0f)
                        .graphicsLayer {
                            val t = when {
                                lifted -> drag.translation(gridState, k)
                                settling -> drag.settle.value
                                else -> Offset.Zero
                            }
                            translationX = t.x
                            translationY = t.y
                            val s = scale * (if (lifted) 1f else 1f + (HripsMotion.PressScale - 1f) * press.value)
                            scaleX = s
                            scaleY = s
                        },
                ) {
                    Column(
                        Modifier
                            .secondaryClick { menuKey = k }
                            .combinedClickable(interactionSource = tileSource, indication = null, onClick = { onOpen(e.url) }, onLongClick = {})
                            .pointerInput(k) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        val info = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == k }
                                        if (info != null) {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            menuKey = null
                                            drag.begin(k, info.offset)
                                        }
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        drag.delta += amount
                                        if (drag.delta.getDistance() > viewConfiguration.touchSlop) drag.moved = true
                                        reorder()
                                    },
                                    onDragEnd = { finish() },
                                    onDragCancel = { finish() },
                                )
                            }
                            .padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val (bg, fg) = tileColors(e.title)
                        Surface(
                            shape = RoundedCornerShape(tileR),
                            color = bg,
                            shadowElevation = elevation,
                            modifier = Modifier.size(tile),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Favicon(e.url, tile, fill = true) {
                                    SiteTile(e.url, e.title.ifBlank { siteKey(e.url) ?: e.url }, tile, shape = RoundedCornerShape(tileR))
                                }
                            }
                        }
                        Spacer(Modifier.height(if (grid.compact) 6.dp else HripsSpace.S))
                        Text(
                            e.title,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            style = cellLabel,
                            color = textColor,
                        )
                    }
                    HripsDropdown(expanded = menuKey == k, onDismissRequest = { if (menuKey == k) menuKey = null }) {
                        DropdownMenuItem(
                            text = { Text("Изменить") },
                            leadingIcon = { Icon(HripsIcons.Pencil, null, Modifier.size(20.dp)) },
                            onClick = { menuKey = null; toEdit = e },
                        )
                        DropdownMenuItem(
                            text = { Text("Удалить") },
                            leadingIcon = { Icon(HripsIcons.Trash, null, Modifier.size(20.dp)) },
                            onClick = { menuKey = null; toDelete = e },
                        )
                    }
                }
            }

            val head = if (splitAt < 0) dial else dial.take(splitAt)
            val tail = if (splitAt < 0) emptyList() else dial.drop(splitAt)
            items(head, key = { tileKey(it) }, span = { GridItemSpan(2) }, contentType = { "dial" }) { e -> dialTile(e) }
            if (padSpan > 0) item(key = "pad", span = { GridItemSpan(padSpan) }) { Spacer(Modifier.fillMaxWidth()) }
            items(tail, key = { tileKey(it) }, span = { GridItemSpan(2) }, contentType = { "dial" }) { e -> dialTile(e) }

            item(key = "add", span = { GridItemSpan(2) }) {
                val addSource = remember { MutableInteractionSource() }
                val addPress = rememberPress(addSource)
                Column(
                    Modifier
                        .animateItem()
                        .graphicsLayer {
                            val s = 1f + (HripsMotion.PressScale - 1f) * addPress.value
                            scaleX = s
                            scaleY = s
                        }
                        .clickable(interactionSource = addSource, indication = null, role = Role.Button) { showAdd = true }
                        .padding(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ShapeBadge(
                        HripsIcons.Add, tile, badge = Badge.COOKIE9,
                        // На обоях — полупрозрачная «льдинка», а не сплошное пятно цвета темы.
                        container = when {
                            wallpaper == null -> MaterialTheme.colorScheme.surfaceContainerHighest
                            wallpaper.bright -> Color.White.copy(alpha = 0.55f)
                            else -> Color.White.copy(alpha = 0.14f)
                        },
                        content = if (wallpaper == null) MaterialTheme.colorScheme.onSurfaceVariant else textColor,
                    )
                    Spacer(Modifier.height(HripsSpace.S))
                    Text(
                        "Добавить",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        style = cellLabel,
                        color = textColor,
                    )
                }
            }
        }
    }
    }

    if (showAdd) {
        DialDialog(
            icon = HripsIcons.Add,
            title = "Новая плитка",
            confirm = "Добавить",
            initialName = "",
            initialAddress = "",
            onDismiss = { showAdd = false },
        ) { name, address ->
            val url = toUrl(address)
            store.addDial(url, name.ifBlank { plainHost(url) ?: url })
            showAdd = false
        }
    }

    toEdit?.let { e ->
        DialDialog(
            icon = HripsIcons.Pencil,
            title = "Изменить плитку",
            confirm = "Сохранить",
            initialName = e.title,
            initialAddress = e.url,
            onDismiss = { toEdit = null },
        ) { name, address ->
            val url = toUrl(address)
            store.updateDial(e, url, name.ifBlank { plainHost(url) ?: url })
            toEdit = null
        }
    }

    toDelete?.let { e ->
        HripsDialog(
            icon = HripsIcons.Trash,
            onDismissRequest = { toDelete = null },
            title = { Text("Удалить плитку?") },
            text = { Text(e.title) },
            confirmButton = { HripsTextButton(onClick = { store.removeDial(e); toDelete = null }) { Text("Удалить") } },
            dismissButton = { HripsTextButton(onClick = { toDelete = null }) { Text("Отмена") } },
        )
    }
}

/** Логотип с отступами и верхнее поле сетки. */
private val START_LOGO_BLOCK = 184.dp

/** На сколько dp опустить логотип с ярлыками [block], если свободно [room]. */
internal fun startDrop(room: Float, block: Float): Float = ((room - block) * 0.36f).coerceIn(0f, 180f)

@Composable
private fun tileColors(key: String): Pair<Color, Color> {
    val c = MaterialTheme.colorScheme
    val options = listOf(
        c.surfaceContainerHigh to c.onSurface,
    )
    return options[Math.floorMod(key.hashCode(), options.size)]
}

private fun tileKey(e: Entry) = "${e.time}|${e.url}|${e.title}"

private class DialDrag {
    var key by mutableStateOf<String?>(null)
    var settling by mutableStateOf<String?>(null)
    var startOffset by mutableStateOf(IntOffset.Zero)
    var delta by mutableStateOf(Offset.Zero)
    var moved = false
    val settle = Animatable(Offset.Zero, Offset.VectorConverter)

    fun begin(k: String, offset: IntOffset) {
        key = k
        settling = null
        startOffset = offset
        delta = Offset.Zero
        moved = false
    }

    fun translation(state: LazyGridState, k: String): Offset {
        val cur = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == k }?.offset ?: startOffset
        return Offset(startOffset.x + delta.x - cur.x, startOffset.y + delta.y - cur.y)
    }
}

@Composable
private fun DialDialog(
    icon: ImageVector,
    title: String,
    confirm: String,
    initialName: String,
    initialAddress: String,
    onDismiss: () -> Unit,
    onConfirm: (name: String, address: String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var address by remember { mutableStateOf(initialAddress) }
    HripsDialog(
        icon = icon,
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(HripsSpace.S)) {
                HripsField(name, { name = it }, label = { Text("Название") }, singleLine = true)
                HripsField(address, { address = it }, label = { Text("Адрес") }, singleLine = true)
            }
        },
        confirmButton = { HripsTextButton(enabled = address.isNotBlank(), onClick = { onConfirm(name, address) }) { Text(confirm) } },
        dismissButton = { HripsTextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
