@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.LoadingIndicator
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.mozilla.geckoview.WebExtension
import java.util.Locale
import kotlin.math.abs

@Composable
fun ExtIcon(ext: WebExtension, action: WebExtension.Action?, size: Dp, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val image = action?.icon ?: ext.metaData.icon
    var bmp by remember(ext.id) { mutableStateOf<ImageBitmap?>(null) }
    DisposableEffect(ext.id, image, px) {
        var active = true
        runCatching { image.getBitmap(px).accept({ b -> if (active && b != null) bmp = b.asImageBitmap() }, { }) }
        onDispose { active = false }
    }
    val b = bmp
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (b != null) {
            Image(b, null, Modifier.size(size))
        } else {
            PuzzleDot(size)
        }
    }
}

@Composable
private fun PuzzleDot(size: Dp, modifier: Modifier = Modifier, icon: ImageVector = HripsIcons.Puzzle) {
    val cs = MaterialTheme.colorScheme
    ShapeBadge(
        icon, size, modifier, badge = Badge.COOKIE6,
        container = cs.primaryContainer, content = cs.onPrimaryContainer,
    )
}

@Composable
internal fun ExtEmpty(icon: ImageVector, title: String, text: String) {
    EmptyState(icon, title, text, badge = Badge.COOKIE6)
}

private class ExtBtn(
    val label: String,
    val icon: ImageVector,
    val container: Color,
    val content: Color,
    val onClick: () -> Unit,
)

@Composable
internal fun ExtIconWithBadge(ext: WebExtension, action: WebExtension.Action?, size: Dp) {
    val small = size < 32.dp
    Box {
        ExtIcon(ext, action, size)
        val text = action?.badgeText
        val bg = action?.badgeBackgroundColor
        val fg = action?.badgeTextColor
        if (!text.isNullOrEmpty()) {
            Surface(
                shape = CircleShape,
                color = bg?.let { Color(it) } ?: MaterialTheme.colorScheme.primary,
                // У маленького значка счётчик уходит за край, иначе закрывает его целиком.
                modifier = if (small) Modifier.align(Alignment.TopEnd).offset(6.dp, (-5).dp) else Modifier.align(Alignment.TopEnd),
            ) {
                Text(
                    text, Modifier.padding(horizontal = if (small) 3.dp else 5.dp, vertical = if (small) 0.dp else 1.dp), maxLines = 1,
                    fontSize = if (small) 8.sp else 10.sp, lineHeight = if (small) 11.sp else 14.sp,
                    color = fg?.let { Color(it) } ?: MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

internal fun canOpen(ext: WebExtension, action: WebExtension.Action?, isPrivate: Boolean): Boolean {
    val md = ext.metaData
    return md.enabled && !(isPrivate && !md.allowedInPrivateBrowsing) && action != null && action.enabled != false
}

@Composable
internal fun ExtensionsScreen(
    extensions: Extensions,
    isPrivate: Boolean,
    startOnStore: Boolean,
    onBack: () -> Unit,
    files: ExtFileActions,
    onOpenStore: () -> Unit,
    focus: String? = null,
) {
    var tab by remember { mutableIntStateOf(if (startOnStore) 1 else 0) }
    var expanded by remember { mutableStateOf(focus) }
    var askDeveloper by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AmoAddon>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(tab, query, reload) {
        if (tab != 1) return@LaunchedEffect
        loading = true
        failed = false
        if (query.isNotBlank()) delay(450)
        Amo.search(query.trim())
            .onSuccess { results = it }
            .onFailure { failed = true }
        loading = false
    }

    val mine = extensions.visible
    val listState = rememberLazyListState()
    // «Подробности» из меню: карточка раскрыта, список сразу стоит на ней (первая строка это заголовок).
    LaunchedEffect(focus) {
        val i = mine.indexOfFirst { it.id == focus }
        if (i >= 0) listState.scrollToItem(i + 1)
    }
    val toggle: (String) -> Unit = { id -> expanded = if (expanded == id) null else id }

    var shown by remember { mutableIntStateOf(tab) }
    val slide = remember { Animatable(0f) }
    LaunchedEffect(tab) {
        if (shown == tab) {
            slide.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 500f))
            return@LaunchedEffect
        }
        val dir = if (tab > shown) 1f else -1f
        slide.animateTo(-dir, tween(90))
        shown = tab
        slide.snapTo(dir)
        slide.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 500f))
    }

    val swipeThreshold = with(LocalDensity.current) { 64.dp.toPx() }
    Box(
        Modifier.fillMaxSize().pointerInput(tab) {
            var total = 0f
            detectHorizontalDragGestures(
                onDragStart = { total = 0f },
                onDragEnd = {
                    if (total < -swipeThreshold && tab == 0) tab = 1 else if (total > swipeThreshold && tab == 1) tab = 0
                },
                onDragCancel = { total = 0f },
                onHorizontalDrag = { _, dx -> total += dx },
            )
        },
    ) {
    ListPage(
        title = "Расширения",
        onBack = onBack,
        listState = listState,
        actions = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(HripsIcons.More, "Действия с расширениями") }
                SegMenuPopup(menu, { menu = false }, rememberAnchorMenuPosition(), TransformOrigin(0.9f, 0f)) {
                    val act: (() -> Unit) -> () -> Unit = { run -> { menu = false; run() } }
                    SegMenuColumn(
                        listOf(
                            listOf(
                                MenuEntry(HripsIcons.Refresh, "Проверить обновления", enabled = !extensions.updating, onClick = act { extensions.checkUpdates(manual = true) }),
                                MenuEntry(HripsIcons.OpenTab, "Открыть addons.mozilla.org", onClick = act(onOpenStore)),
                            ),
                            listOf(
                                MenuEntry(HripsIcons.Import, "Установить из файла…", onClick = act(files.pickFile)),
                                MenuEntry(HripsIcons.Export, "Сохранить копию всех…", enabled = mine.any { !it.isBuiltIn }, onClick = act(files.backup)),
                                MenuEntry(HripsIcons.Restore, "Восстановить из копии…", onClick = act(files.pickFile)),
                            ),
                        ),
                    )
                }
            }
        },
        header = {
            Box(Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) {
                PillTabs(listOf("Установленные (${mine.size})", "Каталог"), tab, { tab = it })
            }
        },
        modifier = Modifier.graphicsLayer {
            translationX = slide.value * size.width * 0.18f
            alpha = (1f - abs(slide.value)).coerceIn(0f, 1f)
        },
    ) {
        if (shown == 0) {
            if (mine.isEmpty()) {
                item(key = "empty") {
                    Column(Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        ExtEmpty(
                            HripsIcons.Puzzle, "Расширений пока нет",
                            "Ставьте расширения из каталога Mozilla: блокировщики, менеджеры паролей, тёмные темы и другие.",
                        )
                        Button(onClick = { tab = 1 }) { Text("Открыть каталог") }
                    }
                }
            } else {
                item(key = "h-mine") { ExtHeader("Ваши расширения") }
                extGroup(mine, extensions, isPrivate, expanded, toggle, onClose = onBack, files = files) { extensions.removing = it }
            }
            item(key = "developer") {
                Column(Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth()) {
                    DeveloperSection(extensions, files) { askDeveloper = true }
                }
            }
        } else {
            item(key = "site") {
                PanelItem(
                    "Открыть addons.mozilla.org", Modifier.widthIn(max = HripsLayout.PageMaxWidth).padding(bottom = 8.dp),
                    subtitle = "Отзывы, снимки и установка прямо с сайта", icon = HripsIcons.Globe, nav = true, onClick = onOpenStore,
                )
            }
            storeItems(extensions, query, { query = it }, results, loading, failed) { reload++ }
        }
    }
    }

    if (askDeveloper) {
        HripsDialog(
            icon = HripsIcons.Alert,
            onDismissRequest = { askDeveloper = false },
            title = { Text("Включить режим разработчика?") },
            text = {
                Text(
                    "Браузер перестанет проверять подпись Mozilla у расширений. Неподписанное расширение никто не проверял: " +
                        "оно может читать страницы, пароли и переписку. Ставьте только то, что написали сами или чему доверяете.",
                )
            },
            confirmButton = { HripsTextButton(onClick = { askDeveloper = false; extensions.setDeveloperMode(true) }) { Text("Включить") } },
            dismissButton = { HripsTextButton(onClick = { askDeveloper = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun PillTabs(labels: List<String>, current: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Segments(
        labels.size, current, onSelect, track = cs.surfaceContainerHigh, thumbColor = { cs.primary },
        modifier = modifier.fillMaxWidth().height(50.dp), inset = 4.dp, role = Role.Tab,
    ) { i, near ->
        BasicText(
            labels[i], Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = { lerp(cs.onSurfaceVariant, cs.onPrimary, near()) },
        )
    }
}

@Composable
private fun ExtHeader(text: String) {
    Text(
        text,
        Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 8.dp)
            .semantics { heading() },
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    )
}

private fun LazyListScope.extGroup(
    list: List<WebExtension>,
    extensions: Extensions,
    isPrivate: Boolean,
    expanded: String?,
    onToggle: (String) -> Unit,
    onClose: () -> Unit,
    files: ExtFileActions,
    onRemove: (WebExtension) -> Unit,
) {
    itemsIndexed(list, key = { _, e -> e.id }) { i, ext ->
        Box(Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth()) {
            InstalledCard(
                ext, extensions, isPrivate, segCorners(list.size, 1, i, 28.dp, 8.dp), expanded == ext.id,
                onToggle = { onToggle(ext.id) },
                onOpen = { onClose(); extensions.actions[ext.id]?.click() },
                onLeave = onClose,
                onRemove = { onRemove(ext) },
                onExport = { files.export(ext) },
            )
        }
    }
}

@Composable
private fun InstalledCard(
    ext: WebExtension,
    extensions: Extensions,
    isPrivate: Boolean,
    corners: Corners,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
    onLeave: () -> Unit,
    onRemove: () -> Unit,
    onExport: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val cs = MaterialTheme.colorScheme
    val md = ext.metaData
    val action = extensions.actions[ext.id]
    val usable = canOpen(ext, action, isPrivate)
    val locked = ext.isBuiltIn || ext.id == AdBlock.EXTENSION_ID
    val sub = listOfNotNull(
        md.version.takeIf { it.isNotBlank() }?.let { "v$it" },
        if (extensions.sourceOf(ext.id) != null) "из файла" else null,
        when {
            !md.enabled -> disabledReason(md.disabledFlags)
            isPrivate && !md.allowedInPrivateBrowsing -> "выключено в приватных вкладках"
            action == null -> "работает в фоне"
            else -> null
        },
    ).joinToString(" · ")
    PressSurface(onToggle, corners, cs.surfaceContainerHigh, cs.onSurface, grow = 0.dp, modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                ExtIconWithBadge(ext, action, 44.dp)
                Column(Modifier.weight(1f).alpha(if (md.enabled) 1f else 0.6f)) {
                    Text(displayName(ext), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(sub, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
                if (!locked) {
                    HripsSwitch(
                        checked = md.enabled, onCheckedChange = { extensions.setEnabled(ext, it) },
                        modifier = Modifier.semantics { contentDescription = displayName(ext) },
                    )
                }
            }
            AnimatedVisibility(expanded) {
                Column(
                    Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    md.description?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                    }
                    Surface(shape = HripsShapes.M, color = cs.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("В приватных вкладках", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "Расширение сможет видеть страницы, открытые инкогнито",
                                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                                )
                            }
                            HripsSwitch(
                                checked = md.allowedInPrivateBrowsing, onCheckedChange = { extensions.setAllowedInPrivate(ext, it) },
                                modifier = Modifier.semantics { contentDescription = "В приватных вкладках" },
                            )
                        }
                    }
                    ExtensionPermissions(ext, extensions)
                    if (extensions.developerMode && !locked) {
                        Text("ID: ${ext.id}", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    val extra = buildList {
                        if (extensions.developerMode && extensions.sourceOf(ext.id) != null) {
                            add(ExtBtn("Перезагрузить", HripsIcons.Refresh, cs.surfaceContainerHighest, cs.onSurface) { ExtensionFiles.reload(context, extensions, ext.id) })
                        }
                        if (!locked) add(ExtBtn("Экспорт", HripsIcons.Export, cs.surfaceContainerHighest, cs.onSurface, onExport))
                        md.amoListingUrl?.takeIf { it.startsWith("https://") }?.let { url ->
                            add(ExtBtn("На сайте", HripsIcons.OpenTab, cs.surfaceContainerHighest, cs.onSurface) { onLeave(); extensions.openTab(url, true, false) })
                        }
                    }
                    ExtButtons(extra)
                    val buttons = buildList {
                        if (usable) add(ExtBtn("Открыть", HripsIcons.Open, cs.primary, cs.onPrimary, onOpen))
                        md.optionsPageUrl?.takeIf { it.isNotBlank() }?.let { url ->
                            add(ExtBtn("Настройки", HripsIcons.Settings, cs.surfaceContainerHighest, cs.onSurface) { onLeave(); extensions.openTab(url, true, false) })
                        }
                        if (!locked) add(ExtBtn("Удалить", HripsIcons.Trash, cs.surfaceContainerHighest, cs.error, onRemove))
                    }
                    ExtButtons(buttons)
                }
            }
        }
    }
}

@Composable
private fun ExtButtons(buttons: List<ExtBtn>) {
    if (buttons.isEmpty()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        buttons.forEachIndexed { i, btn ->
            ToolButton(
                btn.label, if (buttons.size >= 3) null else btn.icon, btn.container, btn.content,
                segCorners(buttons.size, buttons.size, i, 24.dp, 8.dp), Modifier.weight(1f), height = 48.dp,
                onClick = btn.onClick,
            )
        }
    }
}

internal fun disabledReason(flags: Int): String = when {
    flags and WebExtension.DisabledFlags.SIGNATURE != 0 -> "выключено: нет подписи Mozilla"
    flags and WebExtension.DisabledFlags.BLOCKLIST != 0 -> "заблокировано Mozilla"
    flags and WebExtension.DisabledFlags.APP_VERSION != 0 -> "выключено: не подходит этой версии браузера"
    else -> "выключено"
}

/** Обязательные разрешения списком, необязательные выключателями. */
@Composable
private fun ExtensionPermissions(ext: WebExtension, extensions: Extensions) {
    if (ext.isBuiltIn) return
    val cs = MaterialTheme.colorScheme
    val md = ext.metaData
    val required = remember(ext) { md.requiredPermissions.mapNotNull { permissionLabel(it) }.distinct() + originLines(md.requiredOrigins.toList()) }
    val optional = remember(ext) {
        md.optionalPermissions.mapNotNull { p -> permissionLabel(p)?.let { Triple(it, listOf(p), emptyList<String>()) } } +
            md.optionalOrigins.map { o -> Triple(originLines(listOf(o)).firstOrNull() ?: o, emptyList<String>(), listOf(o)) }
    }
    if (required.isEmpty() && optional.isEmpty()) return
    Surface(shape = HripsShapes.M, color = cs.surfaceContainerHighest, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Разрешения", style = MaterialTheme.typography.bodyLarge)
            required.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
            optional.forEach { (label, permissions, origins) ->
                val on = permissions.all { it in md.grantedOptionalPermissions } && origins.all { it in md.grantedOptionalOrigins }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    HripsSwitch(
                        checked = on, onCheckedChange = { extensions.setOptional(ext, permissions, origins, it) },
                        modifier = Modifier.semantics { contentDescription = label },
                    )
                }
            }
        }
    }
}

@Composable
private fun DeveloperSection(extensions: Extensions, files: ExtFileActions, onEnable: () -> Unit) {
    val on = extensions.developerMode
    ExtHeader("Для разработчиков")
    val rows = buildList<@Composable (Shape) -> Unit> {
        add { shape ->
            PanelSwitch(
                "Режим разработчика", "Расширения без подписи Mozilla, из файла .zip, .xpi или папки", on,
                { if (it) onEnable() else extensions.setDeveloperMode(false) }, shape = shape,
            )
        }
        if (on) {
            add { shape -> PanelItem("Загрузить из файла", shape = shape, subtitle = ".zip или .xpi", icon = HripsIcons.Archive, onClick = files.pickFile) }
            add { shape -> PanelItem("Загрузить папку", shape = shape, subtitle = "Папка, в которой лежит manifest.json", icon = HripsIcons.Folder, onClick = files.pickFolder) }
            add { shape ->
                PanelSwitch(
                    "Отладка по USB", "Консоль и инспектор через about:debugging в Firefox на компьютере", extensions.usbDebug,
                    extensions::setUsbDebug, shape = shape,
                )
            }
        }
    }
    Group(*rows.toTypedArray())
}

private fun LazyListScope.storeItems(
    extensions: Extensions,
    query: String,
    onQuery: (String) -> Unit,
    results: List<AmoAddon>,
    loading: Boolean,
    failed: Boolean,
    onRetry: () -> Unit,
) {
    item(key = "search") {
        Box(Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth()) { PageSearchField("Поиск расширений", query, onQuery) }
    }
    item(key = "h-store") { ExtHeader(if (query.isBlank()) "Самые популярные" else "Результаты поиска") }
    when {
        loading && results.isEmpty() -> item(key = "loading") {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
        }
        failed -> item(key = "failed") {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                ExtEmpty(HripsIcons.Puzzle, "Каталог недоступен", "Проверьте соединение и попробуйте ещё раз.")
                FilledTonalButton(onClick = onRetry) { Text("Повторить") }
            }
        }
        results.isEmpty() -> item(key = "none") { ExtEmpty(HripsIcons.Search, "Ничего не найдено", "Попробуйте другой запрос.") }
        else -> {
            itemsIndexed(results, key = { _, a -> a.guid }) { i, a ->
                Box(Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth()) { StoreCard(a, extensions, segShape(i, results.size)) }
            }
            item(key = "footer") {
                Text(
                    "Каталог: addons.mozilla.org. Расширения подписаны Mozilla, но написаны сторонними авторами.",
                    Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth().padding(horizontal = 8.dp, vertical = 16.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StoreCard(a: AmoAddon, extensions: Extensions, shape: Shape) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = shape, color = cs.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            RemoteIcon(a.iconUrl, 48.dp) {
                PuzzleDot(48.dp)
            }
            Column(Modifier.weight(1f)) {
                Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                if (a.summary.isNotBlank()) {
                    Text(
                        a.summary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                }
                val meta = buildList {
                    if (a.ratingCount > 0) add("★ " + String.format(androidx.compose.ui.platform.LocalConfiguration.current.locales[0], "%.1f", a.rating))
                    if (a.users > 0) add(countLabel(a.users) + " польз.")
                }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(meta, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                }
            }
            when {
                extensions.installed.any { it.id == a.guid } -> FilledTonalButton(onClick = {}, enabled = false) { Text("Установлено") }
                a.guid in extensions.installing -> LoadingIndicator(Modifier.size(32.dp))
                a.xpiUrl != null -> Button(onClick = { extensions.install(a.guid, a.xpiUrl) }) { Text("Установить") }
            }
        }
    }
}

private fun countLabel(n: Long): String = when {
    n >= 1_000_000 -> String.format(Locale.getDefault(), "%.1f млн", n / 1_000_000.0)
    n >= 1_000 -> "${n / 1_000} тыс."
    else -> n.toString()
}

private fun permissionLabel(p: String): String? = when (p) {
    "tabs" -> "Видеть адреса и названия открытых вкладок"
    "webRequest", "webRequestBlocking", "webRequestAuthProvider" -> "Перехватывать и менять сетевые запросы"
    "declarativeNetRequest", "declarativeNetRequestWithHostAccess" -> "Блокировать и перенаправлять сетевые запросы"
    "cookies" -> "Читать и менять cookies"
    "history" -> "Читать и менять историю"
    "bookmarks" -> "Читать и менять закладки"
    "downloads", "downloads.open" -> "Управлять загрузками"
    "clipboardRead" -> "Читать буфер обмена"
    "clipboardWrite" -> "Записывать в буфер обмена"
    "notifications" -> "Показывать уведомления"
    "geolocation" -> "Определять ваше местоположение"
    "nativeMessaging" -> "Обмениваться данными с другими приложениями"
    "management" -> "Управлять другими расширениями"
    "privacy" -> "Менять настройки приватности браузера"
    "browserSettings" -> "Менять настройки браузера"
    "proxy" -> "Управлять прокси браузера"
    "browsingData" -> "Очищать данные браузера"
    "topSites" -> "Видеть часто посещаемые сайты"
    "webNavigation" -> "Видеть переходы между страницами"
    "find" -> "Искать текст на страницах"
    "search" -> "Использовать поисковые системы"
    "sessions" -> "Видеть недавно закрытые вкладки"
    "menus", "contextMenus" -> "Добавлять пункты в контекстное меню"
    "identity" -> "Входить в аккаунты от вашего имени"
    "activeTab" -> "Работать с открытой страницей по вашему нажатию"
    "tabHide" -> "Скрывать и показывать вкладки"
    "devtools" -> "Расширять инструменты разработчика"
    "dns" -> "Определять адреса сайтов (DNS)"
    "contextualIdentities" -> "Управлять контейнерами вкладок"
    "pkcs11" -> "Подключать модули безопасности (PKCS#11)"
    "storage", "unlimitedStorage", "alarms", "idle", "theme", "scripting", "declarativeNetRequestFeedback",
    "webRequestFilterResponse", "webRequestFilterResponse.serviceWorkerScript", "menus.overrideContext" -> null
    else -> "Разрешение: $p"
}

private fun dataCollectionLine(keys: List<String>): String? {
    val labels = keys.mapNotNull {
        when (it) {
            "none" -> null
            "authenticationInfo" -> "данные для входа"
            "bookmarksInfo" -> "закладки"
            "browsingActivity" -> "историю просмотров"
            "financialAndPaymentInfo" -> "платёжные данные"
            "healthInfo" -> "данные о здоровье"
            "locationInfo" -> "местоположение"
            "personalCommunications" -> "личную переписку"
            "personallyIdentifyingInfo" -> "данные, по которым вас можно опознать"
            "searchTerms" -> "поисковые запросы"
            "websiteActivity" -> "действия на сайтах"
            "websiteContent" -> "содержимое сайтов"
            "technicalAndInteraction" -> "технические данные и данные о работе с расширением"
            else -> it
        }
    }
    return if (labels.isEmpty()) null else "Автор собирает: " + labels.joinToString(", ")
}

private val allSites = setOf("<all_urls>", "*://*/*", "http://*/*", "https://*/*", "*://*/", "http://*/", "https://*/")

private fun originLines(origins: List<String>): List<String> {
    if (origins.isEmpty()) return emptyList()
    if (origins.any { it in allSites }) return listOf("Доступ к вашим данным на всех сайтах")
    val lines = ArrayList<String>(2)
    val web = origins.filter { !it.startsWith("file:", ignoreCase = true) }
    if (web.size != origins.size) lines += "Доступ к локальным файлам"
    val hosts = web.map { it.substringAfter("://").substringBefore("/").removePrefix("*.") }.filter { it.isNotBlank() }.distinct()
    if (hosts.isNotEmpty()) {
        val shown = hosts.take(3).joinToString(", ")
        lines += "Доступ к данным на сайтах: $shown" + if (hosts.size > 3) " и ещё ${hosts.size - 3}" else ""
    }
    return lines
}

@Composable
fun ExtensionPromptDialog(prompt: ExtPrompt, onAnswer: (allow: Boolean, privateAllowed: Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var priv by remember(prompt) { mutableStateOf(false) }
    val name = displayName(prompt.extension)
    val lines = remember(prompt) {
        prompt.permissions.mapNotNull { permissionLabel(it) } + originLines(prompt.origins) +
            listOfNotNull(dataCollectionLine(prompt.dataCollection))
    }
    HripsDialog(
        icon = HripsIcons.Puzzle,
        onDismissRequest = { onAnswer(false, false) },
        title = {
            Text(
                when (prompt.kind) {
                    ExtPrompt.Kind.INSTALL -> "Установить «$name»?"
                    ExtPrompt.Kind.UPDATE -> "Обновить «$name»?"
                    ExtPrompt.Kind.OPTIONAL -> "«$name» просит доступ"
                },
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    when {
                        lines.isEmpty() -> "Расширению не нужны особые разрешения."
                        prompt.kind == ExtPrompt.Kind.UPDATE -> "Для обновления нужны новые разрешения:"
                        else -> "Расширению потребуется:"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                lines.forEach {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(HripsIcons.Check, null, Modifier.size(18.dp).padding(top = 2.dp), tint = cs.primary)
                        Text(it, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (prompt.kind == ExtPrompt.Kind.INSTALL) {
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Разрешить в приватных вкладках", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        HripsSwitch(checked = priv, onCheckedChange = { priv = it })
                    }
                }
            }
        },
        confirmButton = {
            HripsTextButton(onClick = { onAnswer(true, priv) }) {
                Text(if (prompt.kind == ExtPrompt.Kind.INSTALL) "Установить" else "Разрешить")
            }
        },
        dismissButton = { HripsTextButton(onClick = { onAnswer(false, false) }) { Text("Отмена") } },
    )
}

@Composable
internal fun ExtensionRemoveDialog(ext: WebExtension, extensions: Extensions) {
    HripsDialog(
        icon = HripsIcons.Trash,
        onDismissRequest = { extensions.removing = null },
        title = { Text("Удалить «${displayName(ext)}»?") },
        text = { Text("Расширение и его данные будут удалены с этого устройства.") },
        confirmButton = { HripsTextButton(onClick = { extensions.uninstall(ext); extensions.removing = null }) { Text("Удалить") } },
        dismissButton = { HripsTextButton(onClick = { extensions.removing = null }) { Text("Отмена") } },
    )
}

@Composable
fun ExtensionErrorDialog(message: String, onDismiss: () -> Unit) {
    HripsDialog(
        icon = HripsIcons.Alert,
        onDismissRequest = onDismiss,
        title = { Text("Расширения") },
        text = { Text(message) },
        confirmButton = { HripsTextButton(onClick = onDismiss) { Text("Понятно") } },
    )
}
