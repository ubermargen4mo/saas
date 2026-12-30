package com.hrips.browser

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.items as lazyItems

@Composable
fun DownloadsScreen(downloads: Downloads, onBack: () -> Unit) {
    val context = LocalContext.current
    var filter by remember { mutableStateOf<FileKind?>(null) }
    var query by remember { mutableStateOf("") }
    var pickedDay by remember { mutableStateOf<Long?>(null) }
    var showDays by remember { mutableStateOf(false) }
    val wide = isWideWindow()

    val all = downloads.items.toList()
    val kinds = remember(all) { kindsByCount(all.map(::fileKind)) }
    val activeFilter = filter?.takeIf { it in kinds }
    val q = query.trim()
    val shown = remember(all, activeFilter, q) {
        if (activeFilter == null && q.isEmpty()) all else all.filter {
            (activeFilter == null || fileKind(it) == activeFilter) && (q.isEmpty() || it.name.contains(q, ignoreCase = true))
        }
    }
    val list = rememberLazyListState()
    val done = shown.filter { it.status == DlStatus.DONE }
    val days = remember(done, done.map { it.finishedAt }) { downloadDays(done) { it.finishedAt } }
    val today = startOfDay(System.currentTimeMillis())
    val dayCounts = remember(days) { days.mapNotNull { (day, files) -> day?.let { VisitDay(it, files.size) } } }
    // День мог опустеть после удаления, поиска или смены вида: тогда снова видны все.
    val day = pickedDay?.takeIf { picked -> dayCounts.any { it.start == picked } }
    // В выбранном дне только его файлы: идущие и неудачные ещё ни к какому дню не относятся.
    val running = if (day != null) emptyList() else shown.filter { downloads.isOngoing(it) }
    val failed = if (day != null) emptyList() else shown.filter { it.status == DlStatus.FAILED || it.status == DlStatus.CANCELLED }
    val shownDays = if (day != null) days.filter { it.first == day } else days
    LaunchedEffect(day) { list.scrollToItem(0) }

    ListPage(
        title = "Загрузки",
        onBack = onBack,
        actions = {
            if (!wide && (dayCounts.size > 1 || day != null)) {
                IconButton(onClick = { showDays = true }) {
                    Icon(HripsIcons.Calendar, "Выбрать день", tint = if (day != null) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                }
            }
            if (all.any { downloads.isActive(it) && it.canPause }) {
                IconButton(onClick = { downloads.pauseAll() }) { Icon(HripsIcons.Pause, "Приостановить все") }
            }
            if (all.any { it.status == DlStatus.PAUSED }) {
                IconButton(onClick = { downloads.resumeAll() }) { Icon(HripsIcons.Play, "Продолжить все") }
            }
            if (all.any { !downloads.isOngoing(it) }) {
                IconButton(onClick = { downloads.clearFinished() }) { Icon(HripsIcons.Trash, "Очистить список") }
            }
        },
        side = if (wide && dayCounts.isNotEmpty()) ({ DaysPane(dayCounts, done.size, day, today) { pickedDay = it } }) else null,
        listState = list,
    ) {
        if (all.isNotEmpty()) {
            item {
                Column(Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth()) {
                    PageSearchField("Поиск в загрузках", query) { query = it }
                    if (kinds.size > 1) {
                        LazyRow(
                            Modifier.padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            item {
                                FilterChip(
                                    selected = activeFilter == null,
                                    onClick = { filter = null },
                                    label = { Text("Все") },
                                    shape = CircleShape,
                                    leadingIcon = if (activeFilter == null) {
                                        { Icon(HripsIcons.Check, null, Modifier.size(18.dp)) }
                                    } else null,
                                )
                            }
                            lazyItems(kinds, key = { it.name }) { k ->
                                val sel = activeFilter == k
                                FilterChip(
                                    selected = sel,
                                    onClick = { filter = if (sel) null else k },
                                    label = { Text(k.label) },
                                    shape = CircleShape,
                                    leadingIcon = { Icon(if (sel) HripsIcons.Check else kindIcon(k), null, Modifier.size(18.dp)) },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (!wide && day != null) item(key = "picked") {
            PickedDayPill(dayTitle(context, day, today, short = true), onOpen = { showDays = true }, onClear = { pickedDay = null }, Modifier.animateItem())
        }

        if (shown.isEmpty()) {
            item {
                EmptyState(
                    icon = if (all.isNotEmpty()) HripsIcons.Search else HripsIcons.Download,
                    title = if (all.isNotEmpty()) "Ничего не найдено" else "Загрузок пока нет",
                    text = if (all.isNotEmpty()) "Попробуйте другой запрос или тип файла" else "Файлы, которые вы скачаете, появятся здесь",
                    modifier = Modifier.padding(top = 24.dp),
                    badge = Badge.COOKIE9,
                )
            }
        }

        if (running.isNotEmpty()) {
            item { SectionHeader("Загружаются", runningSummary(context, running)) }
            group(running, downloads)
        }
        // Над днями: под длинным списком готовых неудачные были бы не видны.
        if (failed.isNotEmpty()) {
            item { SectionHeader("Не удалось") }
            group(failed, downloads)
        }
        shownDays.forEach { (date, files) ->
            item(key = "day$date", contentType = "day") {
                SectionHeader(if (date != null) dayTitle(context, date, today) else if (days.size > 1) "Раньше" else "Завершено")
            }
            group(files, downloads)
        }
    }

    if (showDays && !wide) {
        DaysSheet("Загрузки по дням", dayCounts, day, today, { ruPlural(it, "файл", "файла", "файлов") }, onSelect = { pickedDay = it }, onDismiss = { showDays = false })
    }
}

private fun LazyListScope.group(list: List<DownloadItem>, downloads: Downloads) {
    itemsIndexed(list, key = { _, d -> d.id }, contentType = { _, _ -> "download" }) { i, d ->
        val width = Modifier.animateItem().widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth()
        val row: @Composable () -> Unit = { DownloadRow(d, HripsShapes.segment(i, list.size), downloads) }
        // Свайп убирает только запись, файл остаётся. Идущую загрузку так не остановить.
        if (downloads.isOngoing(d)) Box(width) { row() }
        else SwipeRow(
            "Убрать из списка", { downloads.remove(d, deleteFile = false) }, width, icon = HripsIcons.Close,
            color = MaterialTheme.colorScheme.secondaryContainer, ink = MaterialTheme.colorScheme.onSecondaryContainer, content = row,
        )
    }
}

@Composable
private fun SectionHeader(title: String, trailing: String? = null) {
    Row(
        Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DownloadRow(d: DownloadItem, shape: Shape, downloads: Downloads, compact: Boolean = false, onOpened: () -> Unit = {}) {
    val context = LocalContext.current
    val status = d.status
    var menu by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme

    Surface(
        shape = shape,
        color = if (compact) Color.Transparent else cs.surfaceContainerHigh,
        contentColor = cs.onSurface,
        modifier = Modifier.fillMaxWidth().clip(shape),
        onClick = { if (status == DlStatus.DONE) { onOpened(); downloads.open(d) } },
        enabled = status == DlStatus.DONE,
    ) {
        val side = if (compact) 12.dp else 16.dp
        val gap = if (compact) 8.dp else 12.dp
        Row(Modifier.padding(start = side, end = 4.dp, top = gap, bottom = gap), verticalAlignment = Alignment.CenterVertically) {
            KindBadge(fileKind(d), if (compact) 40.dp else 48.dp)
            Column(Modifier.weight(1f).padding(horizontal = side)) {
                Text(d.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                when (status) {
                    DlStatus.QUEUED, DlStatus.RUNNING, DlStatus.PAUSED, DlStatus.WAITING -> {
                        Spacer(Modifier.height(8.dp))
                        val known = d.total > 0
                        val fraction = if (known) (d.done.toFloat() / d.total).coerceIn(0f, 1f) else 0f
                        if (d.saving || (!known && (status == DlStatus.RUNNING || status == DlStatus.QUEUED))) {
                            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                        } else {
                            DownloadWave(fraction, moving = status == DlStatus.RUNNING, color = if (status == DlStatus.PAUSED) cs.outline else cs.primary)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(runningLine(context, d, speed = !compact), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                    DlStatus.DONE -> Text(
                        Formatter.formatShortFileSize(context, d.done) +
                            if (d.finishedAt > 0) " • " + downloadTime(d.finishedAt, withDate = compact) else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                    DlStatus.FAILED -> {
                        Text(
                            "Ошибка загрузки" + (d.error?.let { ": $it" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.error,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (d.done > 0 && d.canRetry && d.validator != null) {
                            Text(
                                "Скачано ${Formatter.formatShortFileSize(context, d.done)}: продолжится с этого места",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                    DlStatus.CANCELLED -> Text("Остановлено", style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                }
            }
            when (status) {
                DlStatus.QUEUED, DlStatus.RUNNING, DlStatus.WAITING -> {
                    if (d.canPause) {
                        IconButton(onClick = { downloads.pause(d) }) { Icon(HripsIcons.Pause, "Приостановить") }
                    }
                    IconButton(onClick = { if (d.done > 0) confirmStop = true else downloads.cancel(d) }) {
                        Icon(HripsIcons.Close, "Остановить окончательно")
                    }
                }
                DlStatus.PAUSED -> {
                    IconButton(onClick = { downloads.resume(d) }) { Icon(HripsIcons.Play, "Продолжить") }
                    IconButton(onClick = { confirmStop = true }) { Icon(HripsIcons.Close, "Остановить окончательно") }
                }
                DlStatus.DONE -> Box {
                    IconButton(onClick = { menu = true }) { Icon(HripsIcons.More, "Ещё") }
                    HripsDropdown(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("Открыть") },
                            leadingIcon = { Icon(HripsIcons.Open, null) },
                            onClick = { menu = false; onOpened(); downloads.open(d) },
                        )
                        DropdownMenuItem(
                            text = { Text("Поделиться") },
                            leadingIcon = { Icon(HripsIcons.Share, null) },
                            onClick = { menu = false; onOpened(); downloads.share(d) },
                        )
                        DropdownMenuItem(
                            text = { Text("Убрать из списка") },
                            leadingIcon = { Icon(HripsIcons.Close, null) },
                            onClick = { menu = false; downloads.remove(d, deleteFile = false) },
                        )
                        DropdownMenuItem(
                            text = { Text("Удалить файл") },
                            leadingIcon = { Icon(HripsIcons.Trash, null) },
                            onClick = { menu = false; confirmDelete = true },
                        )
                    }
                }
                else -> {
                    if (d.canRetry) {
                        IconButton(onClick = { downloads.resume(d) }) {
                            Icon(HripsIcons.Refresh, if (status == DlStatus.FAILED && d.done > 0) "Продолжить" else "Повторить")
                        }
                    }
                    IconButton(onClick = { downloads.remove(d, deleteFile = false) }) { Icon(HripsIcons.Close, "Убрать из списка") }
                }
            }
        }
    }

    if (confirmDelete) {
        HripsDialog(
            icon = HripsIcons.Trash,
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить файл?") },
            text = { Text("«${d.name}» будет удалён с устройства без возможности восстановления.") },
            confirmButton = { HripsTextButton(onClick = { confirmDelete = false; downloads.remove(d, deleteFile = true) }) { Text("Удалить") } },
            dismissButton = { HripsTextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }

    if (confirmStop) {
        HripsDialog(
            icon = HripsIcons.Trash,
            onDismissRequest = { confirmStop = false },
            title = { Text("Остановить загрузку?") },
            text = {
                Text(
                    "«${d.name}» будет остановлена окончательно, уже скачанная часть " +
                        "(${Formatter.formatShortFileSize(context, d.done)}) удалится. " +
                        if (d.canPause) "Чтобы продолжить позже, используйте паузу." else "",
                )
            },
            confirmButton = { HripsTextButton(onClick = { confirmStop = false; downloads.cancel(d) }) { Text("Остановить") } },
            dismissButton = { HripsTextButton(onClick = { confirmStop = false }) { Text("Не надо") } },
        )
    }
}

/** Ход загрузки волной. На паузе и в ожидании волна распрямляется, точки в конце дорожки нет. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DownloadWave(fraction: Float, moving: Boolean, color: Color) {
    val shown by animateFloatAsState(fraction, WavyProgressIndicatorDefaults.ProgressAnimationSpec, label = "downloadWave")
    LinearWavyProgressIndicator(
        progress = { shown },
        modifier = Modifier.fillMaxWidth(),
        color = color,
        stopSize = 0.dp,
        amplitude = { if (moving) WavyProgressIndicatorDefaults.indicatorAmplitude(it) else 0f },
    )
}

/** [speed] = false в окошке: там скорость уже стоит в заголовке. */
private fun runningLine(context: Context, d: DownloadItem, speed: Boolean): String {
    val done = Formatter.formatShortFileSize(context, d.done)
    val head = if (d.total > 0) "$done из ${Formatter.formatShortFileSize(context, d.total)}" else done
    return when {
        d.saving -> "Сохранение в «Загрузки»…"
        d.status == DlStatus.PAUSED -> if (d.validator == null) "Пауза • начнётся заново" else "Приостановлено • $head"
        d.status == DlStatus.WAITING -> (d.waitReason ?: "Ожидание") + " • $head"
        d.status == DlStatus.QUEUED -> if (d.done > 0) "В очереди • $head" else "В очереди"
        else -> {
            val tail = if (speed && d.speed > 0) " • ${Formatter.formatFileSize(context, d.speed)}/с" else ""
            val left = if (d.total > 0 && d.speed > 0) " • осталось ${duration(((d.total - d.done) / d.speed).coerceAtLeast(0))}" else ""
            head + tail + left
        }
    }
}

internal fun runningSummary(context: Context, running: List<DownloadItem>): String? {
    var speed = 0L
    var left: Long? = null
    var unknown = false
    running.forEach { item ->
        if (item.status != DlStatus.RUNNING) return@forEach
        val rate = item.speed
        speed += rate
        if (item.total <= 0 || rate <= 0) unknown = true
        else left = maxOf(left ?: 0, (item.total - item.done) / rate)
    }
    if (speed <= 0) return null
    val s = Formatter.formatFileSize(context, speed) + "/с"
    val seconds = left
    return if (!unknown && seconds != null && seconds > 0) "$s • через ${duration(seconds)}" else s
}

private val timeFormat = java.time.format.DateTimeFormatter.ofPattern("HH:mm", java.util.Locale.ROOT)
private val dateFormat = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm", java.util.Locale.ROOT)

/** [withDate] = false на странице: там день уже в заголовке. */
internal fun downloadTime(finishedAt: Long, withDate: Boolean): String =
    java.time.Instant.ofEpochMilli(finishedAt).atZone(java.time.ZoneId.systemDefault()).format(if (withDate) dateFormat else timeFormat)

private fun duration(sec: Long): String = when {
    sec <= 0 -> "меньше секунды"
    sec < 60 -> "$sec с"
    sec < 3600 -> "${sec / 60} мин"
    else -> "${sec / 3600} ч ${sec % 3600 / 60} мин"
}
