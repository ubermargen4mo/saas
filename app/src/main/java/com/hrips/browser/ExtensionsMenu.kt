@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.hrips.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import kotlin.math.roundToInt

/** Куда ведут меню расширений. */
internal class ExtNavigation(
    val manage: () -> Unit,
    val store: () -> Unit,
    val details: (WebExtension) -> Unit,
)

private fun hint(ext: WebExtension, action: WebExtension.Action?, isPrivate: Boolean): String? = when {
    !ext.metaData.enabled -> "Выключено"
    isPrivate && !ext.metaData.allowedInPrivateBrowsing -> "Не работает в приватных вкладках"
    action == null -> "Работает в фоне"
    else -> null
}

/** Нажатие на расширение: своё окно, иначе настройки, иначе страница с подробностями. */
private fun openExtension(ext: WebExtension, action: WebExtension.Action?, extensions: Extensions, isPrivate: Boolean, nav: ExtNavigation) {
    val options = ext.metaData.optionsPageUrl?.takeIf { it.isNotBlank() && ext.metaData.enabled }
    when {
        canOpen(ext, action, isPrivate) -> action?.click()
        options != null -> extensions.openTab(options, true, false)
        else -> nav.details(ext)
    }
}

/** Планшет: меню под значком пазла, как в настольных браузерах. */
@Composable
internal fun ExtensionsDropdown(
    visible: Boolean,
    onDismiss: () -> Unit,
    extensions: Extensions,
    tab: Tab,
    files: ExtFileActions,
    nav: ExtNavigation,
) {
    var opened by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(visible) { if (visible) opened = null }
    SegMenuPopup(visible, onDismiss, rememberAnchorMenuPosition(), TransformOrigin(0.8f, 0f)) {
        val list = extensions.visible
        val ext = list.firstOrNull { it.id == opened }
        if (ext != null) {
            ExtensionCommands(ext, extensions, files, nav, onBack = { opened = null }, onDismiss = onDismiss)
            return@SegMenuPopup
        }
        val cs = MaterialTheme.colorScheme
        FloatingPlate {
            Column(Modifier.width(348.dp).padding(10.dp)) {
                Text(
                    "Расширения", Modifier.padding(start = 10.dp, top = 4.dp, bottom = 10.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                )
                Column(Modifier.weight(1f, fill = false).heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    if (list.isEmpty()) {
                        Text(
                            "Пока ничего не установлено", Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
                            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                        )
                    } else {
                        MenuIsland {
                            list.sortedByDescending { it.metaData.enabled }.forEach { item ->
                                key(item.id) {
                                    val action = extensions.actionFor(item.id, tab.session)
                                    Row(
                                        Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                            onDismiss()
                                            openExtension(item, action, extensions, tab.isPrivate, nav)
                                        }.heightIn(min = 54.dp).padding(start = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        ExtLabel(item, action, tab.isPrivate, Modifier.weight(1f))
                                        if (extensions.isPinned(item.id)) Icon(HripsIcons.TabPin, "На панели", Modifier.size(16.dp), tint = cs.primary)
                                        IconButton(onClick = { opened = item.id }) {
                                            Icon(HripsIcons.More, "Действия: ${displayName(item)}", Modifier.size(20.dp), tint = cs.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                MenuIsland {
                    ActionLine(HripsIcons.Settings, "Управление расширениями") { onDismiss(); nav.manage() }
                    ActionLine(HripsIcons.OpenTab, "Найти на addons.mozilla.org") { onDismiss(); nav.store() }
                }
            }
        }
    }
}

@Composable
private fun ExtLabel(ext: WebExtension, action: WebExtension.Action?, isPrivate: Boolean, modifier: Modifier) {
    val on = ext.metaData.enabled
    Row(modifier.alpha(if (on) 1f else 0.55f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ExtIconWithBadge(ext, action, 26.dp)
        Column(Modifier.weight(1f)) {
            Text(displayName(ext), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            hint(ext, action, isPrivate)?.let {
                Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** «Три точки» у расширения. */
@Composable
private fun ExtensionCommands(
    ext: WebExtension,
    extensions: Extensions,
    files: ExtFileActions,
    nav: ExtNavigation,
    onBack: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val md = ext.metaData
    val locked = ext.isBuiltIn
    fun act(block: () -> Unit): () -> Unit = { onDismiss(); block() }
    val pinned = extensions.isPinned(ext.id)
    val main = buildList {
        add(MenuEntry(if (pinned) HripsIcons.TabUnpin else HripsIcons.TabPin, if (pinned) "Убрать с панели" else "Закрепить на панели", onClick = act { extensions.togglePin(ext.id) }))
        md.optionsPageUrl?.takeIf { it.isNotBlank() && md.enabled }?.let { url ->
            add(MenuEntry(HripsIcons.Settings, "Настройки расширения", onClick = act { extensions.openTab(url, true, false) }))
        }
        add(MenuEntry(HripsIcons.Info, "Подробности и разрешения", onClick = act { nav.details(ext) }))
        if (extensions.developerMode && extensions.sourceOf(ext.id) != null) {
            add(MenuEntry(HripsIcons.Refresh, "Перезагрузить", onClick = act { ExtensionFiles.reload(context, extensions, ext.id) }))
        }
        if (!locked) {
            add(MenuEntry(HripsIcons.Export, "Экспорт в файл…", onClick = act { files.export(ext) }))
            add(MenuEntry(HripsIcons.Power, if (md.enabled) "Выключить" else "Включить", onClick = act { extensions.setEnabled(ext, !md.enabled) }))
        }
    }
    SegMenuColumn(
        listOf(
            listOf(MenuEntry(HripsIcons.ChevronBack, displayName(ext), onClick = onBack)),
            main,
            if (locked) emptyList() else listOf(MenuEntry(HripsIcons.Trash, "Удалить…", danger = true, onClick = act { extensions.removing = ext })),
        ),
    )
}

/** Значки закреплённых расширений рядом с пазлом. */
@Composable
internal fun PinnedExtensions(extensions: Extensions, tab: Tab, size: androidx.compose.ui.unit.Dp, limit: Int, nav: ExtNavigation) {
    extensions.visible.filter { extensions.isPinned(it.id) && it.metaData.enabled }.take(limit).forEach { ext ->
        key(ext.id) {
            val action = extensions.actionFor(ext.id, tab.session)
            BarButton(
                modifier = Modifier.size(size).semantics { contentDescription = action?.title?.takeIf { it.isNotBlank() } ?: displayName(ext) },
                onClick = { openExtension(ext, action, extensions, tab.isPrivate, nav) },
            ) { ExtIconWithBadge(ext, action, 22.dp) }
        }
    }
}

/** Телефон, меню сайта: включённые расширения прямо в списке, как в Safari. */
@Composable
internal fun ExtensionsIsland(extensions: Extensions, tab: Tab, close: (() -> Unit) -> Unit, nav: ExtNavigation) {
    val usable = extensions.visible.filter { canOpen(it, extensions.actionFor(it.id, tab.session), tab.isPrivate) }
    MenuIsland {
        usable.forEach { ext ->
            key(ext.id) {
                val action = extensions.actionFor(ext.id, tab.session)
                ActionLine(
                    HripsIcons.Puzzle, displayName(ext), count = action?.badgeText?.toIntOrNull(),
                    leading = { ExtIcon(ext, action, 22.dp) },
                ) { close { action?.click() } }
            }
        }
        ActionLine(HripsIcons.Puzzle, "Управление расширениями") { close(nav.manage) }
    }
}

/** Телефон: шторка с выключателями, как «Управлять расширениями» в Safari. */
@Composable
internal fun ExtensionsSheet(onDismiss: () -> Unit, extensions: Extensions, tab: Tab, nav: ExtNavigation) {
    val cs = MaterialTheme.colorScheme
    val sheet = rememberBottomSheetState(SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    val close: (() -> Unit) -> Unit = { after ->
        if (!closing) {
            closing = true
            scope.launch { try { sheet.hide(); after() } finally { onDismiss() } }
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        sheetMaxWidth = 540.dp,
        shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
        containerColor = panelFill(cs),
        contentColor = cs.onSurface,
        scrimColor = cs.scrim.copy(alpha = 0.14f),
        contentWindowInsets = { WindowInsets.safeDrawing },
        dragHandle = { SheetHandle() },
    ) {
        DialogDepth()
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Расширения", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                HripsTextButton(onClick = { close {} }) { Text("Готово") }
            }
            val list = extensions.visible
            if (list.isEmpty()) {
                Text(
                    "Пока ничего не установлено. Расширения блокируют рекламу, хранят пароли, меняют вид сайтов.",
                    Modifier.padding(start = 6.dp, end = 6.dp, bottom = 16.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                )
            } else {
                MenuIsland {
                    list.forEach { ext ->
                        key(ext.id) {
                            val action = extensions.actionFor(ext.id, tab.session)
                            Row(
                                Modifier.fillMaxWidth().clickable(role = Role.Button) {
                                    close { openExtension(ext, action, extensions, tab.isPrivate, nav) }
                                }.heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ExtLabel(ext, action, tab.isPrivate, Modifier.weight(1f))
                                if (!ext.isBuiltIn) {
                                    HripsSwitch(
                                        checked = ext.metaData.enabled, onCheckedChange = { extensions.setEnabled(ext, it) },
                                        modifier = Modifier.semantics { contentDescription = displayName(ext) },
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            MenuIsland {
                ActionLine(HripsIcons.OpenTab, "Найти на addons.mozilla.org") { close(nav.store) }
                ActionLine(HripsIcons.Settings, "Все настройки расширений", submenu = true) { close(nav.manage) }
            }
        }
    }
}

@Composable
private fun SheetHandle(modifier: Modifier = Modifier) {
    Box(modifier.padding(vertical = 11.dp).size(36.dp, 5.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f), CircleShape))
}

/** Окно самого расширения. Планшет: карточка под панелью. Телефон: шторка снизу, закрывается свайпом за заголовок. */
@Composable
internal fun ExtensionPopupWindow(popup: ExtPopup, wide: Boolean, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    if (wide) {
        FloatingWindow(onClose) {
            FloatingPlate(
                Modifier.align(Alignment.TopEnd).padding(top = if (maxHeight < 420.dp) 0.dp else 54.dp)
                    .width(400.dp).height(600.dp.coerceAtMost(maxHeight - if (maxHeight < 420.dp) 0.dp else 54.dp))
                    .panelEntrance(TransformOrigin(0.8f, 0f)),
            ) {
                Column {
                    PopupTitle(popup.extension, onClose)
                    PopupPage(popup, Modifier.fillMaxWidth().weight(1f).padding(start = 8.dp, end = 8.dp, bottom = 8.dp).clip(RoundedCornerShape(22.dp)))
                }
            }
        }
        return
    }
    FloatingWindow(onClose, edgeToEdge = true) {
        var pulled by remember { mutableFloatStateOf(0f) }
        val dismiss by rememberUpdatedState(onClose)
        Surface(
            shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
            color = panelFill(cs), contentColor = cs.onSurface, shadowElevation = 10.dp,
            modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 540.dp).fillMaxWidth().height(maxHeight * 0.86f)
                .offset { IntOffset(0, pulled.roundToInt()) }.panelEntrance(TransformOrigin(0.5f, 1f)),
        ) {
            Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))) {
                Column(
                    Modifier.fillMaxWidth().pointerInput(Unit) {
                        val limit = 110.dp.toPx()
                        detectVerticalDragGestures(
                            onDragEnd = { if (pulled > limit) dismiss() else pulled = 0f },
                            onDragCancel = { pulled = 0f },
                        ) { change, dy ->
                            change.consume()
                            pulled = (pulled + dy).coerceAtLeast(0f)
                        }
                    },
                ) {
                    SheetHandle(Modifier.align(Alignment.CenterHorizontally))
                    PopupTitle(popup.extension, onClose)
                }
                PopupPage(popup, Modifier.fillMaxWidth().weight(1f))
            }
        }
    }
}

@Composable
private fun PopupTitle(ext: WebExtension, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ExtIcon(ext, null, 24.dp)
        Text(displayName(ext), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = onClose) { Icon(HripsIcons.Close, "Закрыть") }
    }
}

@Composable
private fun PopupPage(popup: ExtPopup, modifier: Modifier) {
    key(popup.session) {
        AndroidView(
            factory = { ctx ->
                GeckoView(ctx).apply {
                    // SurfaceView лежит отдельным слоем: не скругляется и отстаёт, когда окно двигают.
                    setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW)
                    setSession(popup.session)
                }
            },
            modifier = modifier,
            onRelease = { it.releaseSession() },
        )
    }
}
