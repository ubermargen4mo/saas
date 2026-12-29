package com.hrips.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val DIAL_FOLDER_NAME = "Папка"
private const val DIAL_FOLDER_NAME_MAX = 30

/**
 * Место на главной: один ярлык или папка. Сами ярлыки хранятся общим плоским списком, папка это метка
 * [Entry.folder] у каждого из них. Поэтому подсказки в поиске и проверка «уже есть» видят и то, что внутри папок.
 */
internal sealed interface DialItem {
    val key: String
    val title: String
    val entries: List<Entry>

    data class Site(val entry: Entry) : DialItem {
        override val key get() = dialKey(entry)
        override val title get() = entry.title
        override val entries get() = listOf(entry)
    }

    data class Folder(val id: String, override val title: String, override val entries: List<Entry>) : DialItem {
        override val key get() = "folder|$id"
    }
}

internal fun dialKey(e: Entry) = "${e.time}|${e.url}|${e.title}"

/** Папка стоит на месте своего первого ярлыка. Папка из одного ярлыка показывается просто ярлыком. */
internal fun dialItems(list: List<Entry>, names: Map<String, String>): List<DialItem> {
    val groups = list.filter { it.folder.isNotEmpty() }.groupBy { it.folder }
    val shown = HashSet<String>()
    return list.mapNotNull { e ->
        val members = groups[e.folder]
        when {
            members == null || members.size < 2 -> DialItem.Site(e)
            shown.add(e.folder) -> DialItem.Folder(e.folder, names[e.folder] ?: DIAL_FOLDER_NAME, members)
            else -> null
        }
    }
}

/** Собирает папки подряд и снимает метку с тех, где остался один ярлык. */
internal fun tidyDial(list: List<Entry>): List<Entry> = dialItems(list, emptyMap()).flatMap { item ->
    if (item is DialItem.Site && item.entry.folder.isNotEmpty()) listOf(item.entry.copy(folder = "")) else item.entries
}

/** Ставит [key] перед [target] или сразу после него. */
internal fun moveDialItem(list: List<Entry>, key: String, target: String, after: Boolean): List<Entry> {
    val items = dialItems(list, emptyMap()).toMutableList()
    val from = items.indexOfFirst { it.key == key }
    if (from < 0 || key == target || items.none { it.key == target }) return list
    val item = items.removeAt(from)
    items.add(items.indexOfFirst { it.key == target } + if (after) 1 else 0, item)
    return items.flatMap { it.entries }
}

/** Кладёт ярлык [key] на [target]: в папку или, вместе с другим ярлыком, в новую папку [newId] на его месте. */
internal fun mergeDial(list: List<Entry>, key: String, target: String, newId: String): List<Entry> {
    val items = dialItems(list, emptyMap())
    val moved = items.firstOrNull { it.key == key } as? DialItem.Site ?: return list
    val into = items.firstOrNull { it.key == target } ?: return list
    if (key == target) return list
    val id = (into as? DialItem.Folder)?.id ?: newId
    return items.filter { it !== moved }.flatMap { item ->
        if (item === into) (item.entries + moved.entry).map { it.copy(folder = id) } else item.entries
    }
}

/** Возвращает ярлык на главную, сразу после его папки. */
internal fun takeFromFolder(list: List<Entry>, e: Entry): List<Entry> {
    if (e.folder.isEmpty() || e !in list) return list
    val rest = list - e
    val at = rest.indexOfLast { it.folder == e.folder } + 1
    return tidyDial(rest.subList(0, at) + e.copy(folder = "") + rest.subList(at, rest.size))
}

/** Подложка папки. На обоях полупрозрачная «льдинка», как у «Добавить». */
@Composable
internal fun folderFill(wallpaper: WallpaperArt?): Color = when {
    wallpaper == null -> MaterialTheme.colorScheme.surfaceContainerHighest
    wallpaper.bright -> Color.White.copy(alpha = 0.55f)
    else -> Color.White.copy(alpha = 0.22f)
}

/** Значок папки: до четырёх первых сайтов сеткой 2 × 2. */
@Composable
internal fun FolderIcon(entries: List<Entry>, size: Dp, fill: Color, network: Boolean = true) {
    val pad = size * 0.15f
    val gap = size * 0.07f
    val cell = (size - pad * 2 - gap) / 2
    val shape = RoundedCornerShape(cell * 0.36f)
    Column(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.38f)).background(fill).padding(pad),
        verticalArrangement = Arrangement.spacedBy(gap),
    ) {
        entries.take(4).chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                row.forEach { e -> DialIcon(e, cell, shape, network) }
            }
        }
    }
}

@Composable
private fun DialIcon(e: Entry, size: Dp, shape: RoundedCornerShape, network: Boolean = true) {
    Box(
        Modifier.size(size).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Favicon(e.url, size, fill = true, network = network) {
            SiteTile(e.url, e.title.ifBlank { siteKey(e.url) ?: e.url }, size, shape = shape)
        }
    }
}

/** Открытая папка: название сверху, ярлыки сеткой. Удержание ярлыка открывает его меню. */
@Composable
internal fun DialFolderPanel(
    folder: DialItem.Folder,
    tile: Dp,
    onOpen: (String) -> Unit,
    onRename: () -> Unit,
    onTakeOut: (Entry) -> Unit,
    onEdit: (Entry) -> Unit,
    onDelete: (Entry) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var menuKey by remember { mutableStateOf<String?>(null) }
    FloatingWindow(onDismiss) {
        val room = maxHeight
        val cols = if (maxWidth < 340.dp) 3 else 4
        FloatingPlate(Modifier.widthIn(max = 440.dp).fillMaxWidth().panelEntrance(TransformOrigin.Center)) {
            Column(Modifier.heightIn(max = room).padding(top = 12.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        folder.title,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = onRename) { Icon(HripsIcons.Pencil, "Переименовать папку", Modifier.size(22.dp), tint = cs.onSurfaceVariant) }
                }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    folder.entries.chunked(cols).forEach { row ->
                        Row(Modifier.fillMaxWidth()) {
                            row.forEach { e ->
                                val k = dialKey(e)
                                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(HripsShapes.S)
                                            .secondaryClick { menuKey = k }
                                            .combinedClickable(
                                                role = Role.Button,
                                                onLongClickLabel = "Действия с ярлыком",
                                                onLongClick = { menuKey = k },
                                                onClick = { onOpen(e.url) },
                                            )
                                            .padding(4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        DialIcon(e, tile, RoundedCornerShape(tile * 0.38f))
                                        Spacer(Modifier.height(HripsSpace.S))
                                        Text(
                                            e.title,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    HripsDropdown(expanded = menuKey == k, onDismissRequest = { if (menuKey == k) menuKey = null }) {
                                        DialMenuItem(HripsIcons.Export, "Убрать из папки") { menuKey = null; onTakeOut(e) }
                                        DialMenuItem(HripsIcons.Pencil, "Изменить") { menuKey = null; onEdit(e) }
                                        DialMenuItem(HripsIcons.Trash, "Удалить") { menuKey = null; onDelete(e) }
                                    }
                                }
                            }
                            // Неполный ряд не растягивается: ярлыки стоят под своими столбцами.
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DialMenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { Icon(icon, null, Modifier.size(20.dp)) },
        onClick = onClick,
    )
}

@Composable
internal fun DialFolderNameDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    HripsDialog(
        icon = HripsIcons.Folder,
        onDismissRequest = onDismiss,
        title = { Text("Название папки") },
        text = { HripsField(name, { name = it.take(DIAL_FOLDER_NAME_MAX) }, label = { Text("Название") }, singleLine = true) },
        confirmButton = { HripsTextButton(enabled = name.isNotBlank(), onClick = { onSave(name.trim()) }) { Text("Сохранить") } },
        dismissButton = { HripsTextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** То же объединение без перетаскивания: удобно, когда ярлыков много или пользуются TalkBack. */
@Composable
internal fun DialMergeDialog(targets: List<DialItem>, onDismiss: () -> Unit, onPick: (DialItem) -> Unit) {
    val cs = MaterialTheme.colorScheme
    HripsDialog(
        icon = HripsIcons.FolderAdd,
        onDismissRequest = onDismiss,
        title = { Text("Объединить в папку") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                targets.sortedBy { it !is DialItem.Folder }.forEach { t ->
                    Row(
                        Modifier.fillMaxWidth().clip(HripsShapes.S).clickable(role = Role.Button) { onPick(t) }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when (t) {
                            is DialItem.Folder -> FolderIcon(t.entries, 40.dp, cs.surfaceContainerHighest)
                            is DialItem.Site -> DialIcon(t.entry, 40.dp, RoundedCornerShape(15.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(t.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = { HripsTextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

internal fun Modifier.folderSemantics(folder: DialItem.Folder): Modifier =
    semantics { contentDescription = "Папка, ярлыков: ${folder.entries.size}" }
