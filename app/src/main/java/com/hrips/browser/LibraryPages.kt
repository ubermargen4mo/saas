package com.hrips.browser

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Calendar
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ListPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    header: (@Composable () -> Unit)? = null,
    side: (@Composable () -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .consumeTaps()
            .nestedScroll(scroll.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { PageTopBar(title, onBack, scroll, actions, maxWidth = if (side != null) WITH_SIDE_MAX_WIDTH else PAGE_BAR_MAX_WIDTH, onTop = { listState.glideToTop() }) },
    ) { pad ->
        // С боковой панелью шапка, панель и список выровнены как один блок, иначе заголовок висел отдельно от колонок.
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.TopCenter) {
        Row(Modifier.then(if (side != null) Modifier.widthIn(max = WITH_SIDE_MAX_WIDTH) else Modifier).fillMaxSize()) {
            if (side != null) {
                Box(Modifier.width(SIDE_PANE_WIDTH).fillMaxHeight().padding(start = HripsLayout.PageGutter)) { side() }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                header?.let {
                    Box(Modifier.fillMaxWidth().padding(horizontal = HripsLayout.PageGutter), contentAlignment = Alignment.TopCenter) { it() }
                }
                val rows = LocalSwipeGroup.current
                LaunchedEffect(listState, rows) {
                    // Прокрутка закрывает открытую свайпом строку.
                    snapshotFlow { listState.isScrollInProgress }.collect { if (it) rows.open = null }
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth().topFade(MaterialTheme.colorScheme.surface, rememberTopFade(listState)).then(modifier),
                    contentPadding = PaddingValues(start = HripsLayout.PageGutter, end = HripsLayout.PageGutter, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    state = listState,
                    content = content,
                )
            }
        }
        }
    }
}

@Composable
internal fun PageSearchField(hint: String, query: String, onChange: (String) -> Unit) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(HripsIcons.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            BasicTextField(
                value = query,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 16.dp),
                decorationBox = { inner ->
                    Box {
                        if (query.isEmpty()) {
                            Text(hint, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                        }
                        inner()
                    }
                },
            )
            if (query.isNotEmpty()) {
                IconButton(onClick = { onChange("") }) { Icon(HripsIcons.Close, "Очистить поиск") }
            }
        }
    }
}

@Composable
private fun PageHeaderText(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
    )
}

@Composable
private fun EntryRow(e: Entry, shape: RoundedCornerShape, time: String?, onOpen: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    SwipeRow("Удалить", onRemove, modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth()) {
        PressSurface(
            onClick = onOpen,
            corners = shape.asCorners(),
            color = cs.surfaceContainerHigh,
            contentColor = cs.onSurface,
            grow = 0.dp,
            animateColors = false,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Favicon(e.url, 40.dp, fill = true, shape = CircleShape, network = false) {
                    SiteTile(e.url, e.title.ifBlank { siteKey(e.url) ?: "?" }, 40.dp, shape = CircleShape)
                }
                Column(Modifier.weight(1f)) {
                    Text(e.title.ifBlank { e.url }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    val site = remember(e.url) { siteKey(e.url) ?: e.url }
                    val line = if (time != null) "$site • $time" else site
                    Text(
                        line, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRemove) { Icon(HripsIcons.Close, "Удалить") }
            }
        }
    }
}

private const val DAY_MS = 24L * 60L * 60L * 1000L
private val SIDE_PANE_WIDTH = 280.dp
private val PAGE_BAR_MAX_WIDTH = HripsLayout.PageMaxWidth + HripsLayout.PageGutter * 2
private val WITH_SIDE_MAX_WIDTH = SIDE_PANE_WIDTH + HripsLayout.PageMaxWidth + HripsLayout.PageGutter * 3

internal fun startOfDay(time: Long): Long = daySpan(time).start

internal fun dayTitle(context: Context, day: Long, today: Long, short: Boolean = false): String {
    return when {
        day == today -> "Сегодня"
        today - day in 1..(DAY_MS + 3_600_000L) -> "Вчера"
        short -> {
            val sameYear = Calendar.getInstance().apply { timeInMillis = day }.get(Calendar.YEAR) ==
                Calendar.getInstance().apply { timeInMillis = today }.get(Calendar.YEAR)
            DateUtils.formatDateTime(
                context, day,
                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or
                    (if (sameYear) DateUtils.FORMAT_NO_YEAR else DateUtils.FORMAT_SHOW_YEAR),
            )
        }
        else -> DateUtils.formatDateTime(
            context, day,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_YEAR,
        )
    }
}

@Composable
private fun DayRow(title: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = HripsShapes.L,
        color = if (selected) cs.primaryContainer else Color.Transparent,
        contentColor = if (selected) cs.onPrimaryContainer else cs.onSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) cs.onPrimaryContainer.copy(alpha = 0.75f) else cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun DaysPane(
    groups: List<VisitDay>,
    total: Int,
    selected: Long?,
    today: Long,
    onSelect: (Long?) -> Unit,
) {
    val context = LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, end = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "all") { DayRow("Все дни", total, selected == null) { onSelect(null) } }
        items(groups, key = { it.start }) { (day, count) ->
            DayRow(dayTitle(context, day, today, short = true), count, selected == day) { onSelect(day) }
        }
    }
}

private fun filterEntries(all: List<Entry>, query: String): List<Entry> =
    if (query.isBlank()) all else all.filter { matchesQuery(it.title.ifBlank { it.url }, it.url, query) }

private fun LazyListScope.searchItem(visible: Boolean, hint: String, query: String, bottom: Dp, onChange: (String) -> Unit) {
    if (!visible) return
    item(key = "search") {
        Column(Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth().padding(bottom = bottom)) {
            PageSearchField(hint, query, onChange)
        }
    }
}

private fun LazyListScope.emptyItems(isEmpty: Boolean, noMatches: Boolean, empty: @Composable () -> Unit) {
    if (isEmpty) {
        item(key = "empty") { empty() }
    } else if (noMatches) {
        item(key = "none") {
            EmptyState(HripsIcons.Search, "Ничего не найдено", "Попробуйте другой запрос", Modifier.padding(top = 56.dp))
        }
    }
}

@Composable
fun HistoryScreen(store: Store, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val db = store.history
    val revision = db.revision.intValue
    val wide = isWideWindow()
    val listState = rememberLazyListState()
    var pickedDay by remember { mutableStateOf<Long?>(null) }
    val selectedDay = pickedDay
    var showDays by remember { mutableStateOf(false) }
    val end = remember(selectedDay) { selectedDay?.let { day -> Calendar.getInstance().run {
        timeInMillis = day
        add(Calendar.DAY_OF_YEAR, 1)
        timeInMillis
    } } }
    var count by remember(db) { mutableStateOf<Int?>(null) }
    var days by remember(db) { mutableStateOf<List<VisitDay>>(emptyList()) }
    var visits by remember(db, query, selectedDay) { mutableStateOf<List<Visit>>(emptyList()) }
    var loading by remember(db, query, selectedDay, revision) { mutableStateOf(true) }
    var failed by remember(db, query, selectedDay, revision) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val today = startOfDay(System.currentTimeMillis())

    LaunchedEffect(query, selectedDay) { listState.scrollToItem(0) }
    LaunchedEffect(db, revision, query, retry) {
        try {
            if (query.isNotBlank()) delay(120)
            count = db.count()
            days = db.days(query)
            if (pickedDay != null && days.none { it.start == pickedDay }) pickedDay = null
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { AppLog.w("History", "Не удалось прочитать сводку истории", e) }
    }
    LaunchedEffect(db, revision, query, selectedDay, end, retry) {
        loading = true
        failed = false
        try {
            if (query.isNotBlank()) delay(120)
            val alreadyLoaded = visits.size
            val loaded = ArrayList<Visit>()
            var after: Visit? = null
            do {
                val page = db.page(query, selectedDay, end, after)
                loaded.addAll(page)
                after = page.lastOrNull()
                val atEnd = page.size < HistoryDatabase.PAGE_SIZE
                // A deletion or new visit should not yank the user back to the first page.
                if (!atEnd && loaded.size < alreadyLoaded) continue
                visits = loaded.toList()
                loading = false
                if (atEnd) break
                val prefetchIds = page.takeLast(12).mapTo(HashSet()) { it.id }
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { (it.key as? Long)?.let(prefetchIds::contains) == true } }.first { it }
            } while (true)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            loading = false
            failed = true
            AppLog.w("History", "Не удалось прочитать историю", e)
        }
    }
    val groups = remember(visits) { groupByDay(visits) { it.entry.time } }
    // Формат 12/24 часа читается из настроек системы один раз на экран, а не для каждой строки.
    val timeFormat = remember(context) { DateFormat.getTimeFormat(context) }

    ListPage(
        title = "История",
        onBack = onBack,
        actions = {
            if (!wide && days.size > 1) {
                IconButton(onClick = { showDays = true }) {
                    Icon(HripsIcons.Calendar, "Выбрать день", tint = if (selectedDay != null) MaterialTheme.colorScheme.primary else LocalContentColor.current)
                }
            }
            if ((count ?: 0) > 0 || visits.isNotEmpty()) {
                IconButton(onClick = { confirmClear = true }) { Icon(HripsIcons.Trash, "Очистить историю") }
            }
        },
        side = if (wide && days.isNotEmpty()) ({ DaysPane(days, days.sumOf { it.count }, selectedDay, today) { pickedDay = it } }) else null,
        listState = listState,
    ) {
        searchItem(count != 0 || query.isNotBlank(), "Поиск в истории", query, 4.dp) { query = it }
        if (!wide && selectedDay != null) item(key = "picked") {
            PickedDayPill(dayTitle(context, selectedDay, today, short = true), onOpen = { showDays = true }, onClear = { pickedDay = null }, Modifier.animateItem())
        }
        if (failed) item(key = "error") {
            HripsTextButton(onClick = { retry++ }) { Text("Не удалось загрузить историю. Повторить") }
        } else if (loading && visits.isEmpty()) item(key = "loading") {
            Text("Загрузка…", Modifier.padding(top = 24.dp))
        } else emptyItems(visits.isEmpty() && query.isBlank() && selectedDay == null, visits.isEmpty()) {
            EmptyState(
                HripsIcons.History, "История пуста",
                "Здесь появятся страницы, которые вы открывали. Приватные вкладки сюда не попадают.",
                Modifier.padding(top = 56.dp), badge = Badge.CLOVER,
            )
        }
        for ((day, list) in groups) {
            item(key = "day$day", contentType = "day") { PageHeaderText(dayTitle(context, day, today)) }
            itemsIndexed(list, key = { _, v -> v.id }, contentType = { _, _ -> "entry" }) { i, v ->
                EntryRow(v.entry, segShape(i, list.size), time = remember(v, timeFormat) { timeFormat.format(Date(v.entry.time)) },
                    onOpen = { onOpen(v.entry.url) },
                    onRemove = {
                        db.remove(v.id)
                        Notices.show("Удалено из истории", "Вернуть") { db.add(v.entry) }
                    },
                    modifier = Modifier.animateItem())
            }
        }
    }

    if (showDays && !wide) {
        DaysSheet("История по дням", days, selectedDay, today, { ruPlural(it, "страница", "страницы", "страниц") }, onSelect = { pickedDay = it }, onDismiss = { showDays = false })
    }

    if (confirmClear) {
        HripsDialog(
            icon = HripsIcons.Trash,
            onDismissRequest = { confirmClear = false },
            title = { Text("Очистить историю?") },
            text = { Text("Все записи о посещениях будут удалены. Закладки и загрузки не затрагиваются.") },
            confirmButton = {
                HripsTextButton(onClick = {
                    confirmClear = false
                    store.clearHistory { ok -> Notices.show(if (ok) "История очищена" else "Не удалось очистить историю") }
                }) { Text("Очистить") }
            },
            dismissButton = { HripsTextButton(onClick = { confirmClear = false }) { Text("Отмена") } },
        )
    }
}

@Composable
fun BookmarksScreen(store: Store, onOpen: (String) -> Unit, onBack: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val all = store.bookmarks.toList()
    val shown = remember(all, query) { filterEntries(all, query) }

    val context = LocalContext.current
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/html"),
    ) { uri ->
        if (uri != null) {
            val html = BookmarksHtml.export(store.bookmarks.toList())
            val count = store.bookmarks.size
            AppExecutors.startThread("hrips-bm-export", onError = { Notices.show("Не удалось записать файл") }) {
                val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("файл не открывается")
                out.use { it.write(html.toByteArray(Charsets.UTF_8)) }
                Notices.show("Выгружено закладок: $count", NoticeKind.SUCCESS)
            }
        }
    }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            AppExecutors.startThread("hrips-bm-import", onError = { Notices.show("Не удалось прочитать файл") }) {
                val found = BookmarksHtml.parse(readImportText(context, uri))
                MainThread.handler.post {
                    val added = store.importBookmarks(found)
                    Notices.show(
                        if (found.isEmpty()) "В файле нет закладок" else "Добавлено закладок: $added из ${found.size}",
                        if (added > 0) NoticeKind.SUCCESS else NoticeKind.INFO,
                    )
                }
            }
        }
    }

    ListPage(title = "Закладки", onBack = onBack, actions = {
        IconButton(onClick = { importLauncher.launch(arrayOf("text/html", "*/*")) }) {
            Icon(HripsIcons.Import, contentDescription = "Импорт закладок")
        }
        IconButton(enabled = all.isNotEmpty(), onClick = { exportLauncher.launch("panda-bookmarks.html") }) {
            Icon(HripsIcons.Export, contentDescription = "Экспорт закладок")
        }
    }) {
        searchItem(all.isNotEmpty(), "Поиск в закладках", query, 12.dp) { query = it }
        emptyItems(all.isEmpty(), shown.isEmpty()) {
            EmptyState(
                HripsIcons.Star, "Закладок пока нет",
                "Нажмите на звёздочку в меню страницы, чтобы сохранить её здесь.",
                Modifier.padding(top = 56.dp),
            )
        }
        itemsIndexed(shown, key = { _, e -> e.url }, contentType = { _, _ -> "entry" }) { i, e ->
            EntryRow(e, segShape(i, shown.size), time = null, onOpen = { onOpen(e.url) },
                onRemove = {
                    val at = store.bookmarks.indexOf(e)
                    store.removeBookmark(e)
                    Notices.show("Закладка удалена", NoticeKind.SUCCESS, actionLabel = "Вернуть", onAction = { store.restoreBookmark(e, at) })
                },
                modifier = Modifier.animateItem())
        }
    }
}
