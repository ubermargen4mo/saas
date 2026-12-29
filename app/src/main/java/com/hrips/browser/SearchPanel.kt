@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@file:Suppress("DEPRECATION")

package com.hrips.browser

import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.net.toUri
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

object Suggestions {
    private const val CACHE_TTL_MS = 5 * 60_000L
    private const val CACHE_SIZE = 40

    private val cache = object : LinkedHashMap<String, Pair<Long, List<String>>>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<String>>>?): Boolean = size > CACHE_SIZE
    }

    suspend fun fetch(engine: SearchEngine, query: String): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank() || engine.suggest.isBlank()) return@withContext emptyList<String>()
        val key = engine.suggest + "\u0000" + query
        synchronized(cache) { cache[key] }?.let { (at, list) ->
            if (SystemClock.elapsedRealtime() - at < CACHE_TTL_MS) return@withContext list
        }
        val c = try { URL(engine.suggest + Uri.encode(query)).openConnection() as HttpURLConnection } catch (_: Exception) { return@withContext emptyList() }
        var ok = true
        try {
            c.connectTimeout = 3000
            c.readTimeout = 3000
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) hrips")
            if (c.responseCode !in 200..299) { ok = false; return@withContext emptyList<String>() }
            val bytes = c.inputStream.use { it.readBounded(256 * 1024) }
            val text = bytes.toString(Charsets.UTF_8)
            val arr = JSONArray(text).optJSONArray(1) ?: return@withContext emptyList()
            val result = (0 until minOf(arr.length(), 12)).mapNotNull { (arr.opt(it) as? String)?.takeIf { s -> s.isNotBlank() } }
            synchronized(cache) { cache[key] = SystemClock.elapsedRealtime() to result }
            result
        } catch (_: Exception) {
            ok = false
            emptyList()
        } finally {
            if (!ok) c.disconnect()
        }
    }
}

internal fun shouldSuggest(query: String, address: AddressInput.Url?, enabled: Boolean, incognito: Boolean): Boolean =
    enabled && !incognito && address == null && query.length in 2..256 &&
        '@' !in query && "://" !in query && query.none { it.isISOControl() }

private class Chip(val text: String, val icon: ImageVector?)

private class TopHit(val url: String, val host: String, val subtitle: String)

private fun normalizeTyped(q: String): String =
    q.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.")

private suspend fun findTopHit(store: Store, q: String, incognito: Boolean): TopHit? {
    val typed = normalizeTyped(q)
    if (typed.isEmpty() || typed.contains(' ')) return null
    val pools = buildList<Pair<String, List<Entry>>> {
        add("Плитка" to store.speedDial.toList())
        add("Закладка" to store.bookmarks.toList())
    }
    fun result(e: Entry, host: String, label: String, strict: Boolean): TopHit {
        val origin = e.url.toUri().let { "${it.scheme}://${it.encodedAuthority?.substringAfterLast('@') ?: it.host}" }
        return TopHit(if (strict) origin else e.url, host, label + if (e.title.isNotBlank() && !strict) " · " + e.title else "")
    }
    for (strict in listOf(true, false)) {
        for ((label, list) in pools) {
            for (e in list) {
                val host = siteKey(e.url) ?: continue
                val hit = if (strict) host.startsWith(typed) else host.contains(typed) || e.title.contains(typed, ignoreCase = true)
                if (hit) return result(e, host, label, strict)
            }
        }
        if (!incognito) {
            val entry = try { store.history.topHit(typed, strict) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { null }
            if (entry != null) siteKey(entry.url)?.let { return result(entry, it, "Из истории", strict) }
        }
    }
    if (!isSearch(q)) return TopHit(toUrl(q), typed.substringBefore('/'), "Открыть адрес")
    return null
}

private class PanelRow(val text: String, val sub: String?, val icon: ImageVector, val tap: String, val fill: String?, val deletable: Boolean = false)

internal fun readClipUrl(ctx: Context, initial: String): String? = runCatching {
    val cm = ctx.getSystemService(ClipboardManager::class.java)
    val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim()
    t?.takeIf { it.isNotEmpty() && it.length < 2000 && !it.contains(' ') && (it.contains("://") || it.contains('.')) && it != initial }
}.getOrNull()

internal fun segShape(i: Int, n: Int): RoundedCornerShape = HripsShapes.segment(i, n)

@Composable
fun SearchPanel(
    store: Store,
    initial: String,
    initialEngine: SearchEngine,
    onSubmit: (text: String, engine: SearchEngine) -> Unit,
    incognito: Boolean = false,
    /** Карточка поверх страницы (планшет): высота по содержимому, отступы экрана не нужны. */
    floating: Boolean = false,
    page: Tab? = null,
    openTabs: () -> List<Tab> = { emptyList() },
    onPickTab: (Tab) -> Unit = {},
    onCopyPage: () -> Unit = {},
    onSharePage: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    var engine by remember { mutableStateOf(initialEngine) }
    val input = rememberTextFieldState(initial, TextRange(0, initial.length))
    val text = input.text.toString()
    var clip by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val q = text.trim()
    val typing = q.isNotEmpty() && q != initial
    val address = remember(q, typing) { if (typing) parseAddressInput(q) as? AddressInput.Url else null }
    var remote by remember(q, engine, incognito, store.suggestionsOn) { mutableStateOf<List<String>>(emptyList()) }

    LaunchedEffect(Unit) {
        // Ждём монтажа поля, а не фиксированные 170 мс.
        withFrameNanos { }
        focus.requestFocus()
        keyboard?.show()
        delay(150)
        if (!incognito && input.text.toString() == initial) clip = readClipUrl(ctx, initial)
    }
    LaunchedEffect(engine, store.suggestionsOn, incognito) {
        if (incognito) return@LaunchedEffect
        val app = ctx.applicationContext as? HripsApp
        app?.browserIfReady?.connectHost(runCatching { engine.template.toUri().host }.getOrNull())
    }
    LaunchedEffect(address, incognito) {
        if (incognito || address == null) return@LaunchedEffect
        delay(210)
        val host = address.url.toUri().takeIf { it.scheme.equals("https", ignoreCase = true) && it.port in setOf(-1, 443) }?.host
        (ctx.applicationContext as? HripsApp)?.browserIfReady?.connectHost(host)
    }
    LaunchedEffect(q, engine, store.suggestionsOn, incognito) {
        if (!typing || !shouldSuggest(q, address, store.suggestionsOn, incognito)) return@LaunchedEffect
        delay(200)
        remote = Suggestions.fetch(engine, q)
    }

    fun submit(text: String) {
        if (text.isNotBlank()) onSubmit(text.trim(), engine)
    }

    val historyRevision = if (incognito) 0 else store.history.revision.intValue
    var topHit by remember(q, incognito) { mutableStateOf<TopHit?>(null) }
    LaunchedEffect(q, typing, incognito, historyRevision, store.bookmarks.size, store.speedDial.size) {
        if (typing) { delay(75); topHit = findTopHit(store, q, incognito) }
    }
    // Подсказанный сайт из истории, закладок или плиток открывают чаще всего: соединяемся, пока палец идёт к строке.
    val hitUrl = topHit?.url
    LaunchedEffect(hitUrl, incognito) {
        if (incognito || hitUrl == null || address != null) return@LaunchedEffect
        delay(250)
        val host = hitUrl.toUri().takeIf { it.scheme.equals("https", ignoreCase = true) && it.port in setOf(-1, 443) }?.host
        (ctx.applicationContext as? HripsApp)?.browserIfReady?.connectHost(host)
    }
    val tabHits = if (typing) tabMatches(openTabs(), q, { it.title }, { it.url }) else emptyList()
    val chips: List<Chip> = if (typing) {
        val local = (if (incognito) emptyList() else store.searches.toList()).filter { it.contains(q, ignoreCase = true) && !it.equals(q, ignoreCase = true) }.take(3)
        val net = remote.filter { r -> !r.equals(q, ignoreCase = true) && local.none { it.equals(r, ignoreCase = true) } }
        (local.map { Chip(it, HripsIcons.History) } + net.map { Chip(it, null) }).take(10)
    } else emptyList()
    val sections: List<List<PanelRow>> = if (typing) {
        emptyList()
    } else {
        listOfNotNull(
            clip?.let { listOf(PanelRow("Скопированная ссылка", it, HripsIcons.Paste, it, null)) },
            (if (incognito) emptyList() else store.searches.toList()).take(8).map { PanelRow(it, null, HripsIcons.History, it, it, deletable = true) }.takeIf { it.isNotEmpty() },
        )
    }

    // Высота как у строки, из которой поле раскрылось: на телефоне нижняя панель, на планшете шапка.
    val bar = if (floating) HeaderBar * LocalDensity.current.fontScale.coerceIn(1f, 1.6f) else HripsLayout.BarHeight
    val chip = HripsLayout.chip(bar)
    val inset = HripsLayout.chipInset(bar)
    Surface(
        if (floating) Modifier.fillMaxWidth() else Modifier.fillMaxSize(),
        color = if (floating) Color.Transparent else cs.surface, contentColor = cs.onSurface,
    ) {
        // На планшете подсказки не растягиваются на всю ширину экрана: колонка как у страниц настроек, по центру.
        Column(
            if (floating) Modifier.fillMaxWidth().padding(horizontal = 12.dp)
            else Modifier.fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = HripsLayout.PageMaxWidth + 24.dp).fillMaxWidth()
                .statusBarsPadding().imePadding().padding(horizontal = 12.dp),
        ) {
            Row(Modifier.padding(vertical = if (floating) SearchCardTop else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape, color = glassControlFill(cs, cs.surfaceContainerHigh),
                    border = if (store.glass.enabled) glassEdge(cs) else null,
                    modifier = Modifier.weight(1f).height(bar),
                ) {
                    Row(Modifier.fillMaxSize().padding(start = inset), verticalAlignment = Alignment.CenterVertically) {
                        EnginePicker(engine, glass = store.glass.enabled, bar = bar) { engine = it; focus.requestFocus() }
                        BasicTextField(
                            state = input,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                            cursorBrush = SolidColor(cs.primary),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search),
                            onKeyboardAction = KeyboardActionHandler { submit(input.text.toString()) },
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp).focusRequester(focus),
                            decorator = TextFieldDecorator { inner ->
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                    if (text.isEmpty()) {
                                        Text(
                                            "Искать или задать вопрос", color = cs.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    inner()
                                }
                            },
                        )
                        // Место под палец 48 dp кнопка получает сама, раскладку строки оно раздувать не должно.
                        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                            FilledIconButton(onClick = { submit(text) }, enabled = text.isNotBlank(), modifier = Modifier.padding(end = inset).size(chip)) {
                                Icon(HripsIcons.Search, "Найти", Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }

            LazyColumn(
                Modifier.weight(1f, fill = !floating).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = if (floating) PaddingValues(bottom = 12.dp) else PaddingValues(top = 8.dp, bottom = 16.dp),
            ) {
                if (!typing && page != null) {
                    item(key = "page") { PageCard(page, onCopyPage, onSharePage) }
                    item(key = "page-gap") { Spacer(Modifier.height(8.dp)) }
                }
                topHit?.let { hit ->
                    item(key = "tophit") {
                        Surface(onClick = { submit(hit.url) }, shape = HripsShapes.L, color = cs.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                            ListItem(
                                headlineContent = { Text(hit.host, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold) },
                                supportingContent = { Text(hit.subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingContent = {
                                    Favicon(hit.url, 32.dp, fill = true, shape = CircleShape, network = false) { Icon(HripsIcons.Globe, null, tint = cs.onSurfaceVariant) }
                                },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent, headlineColor = cs.onSurface, supportingColor = cs.onSurfaceVariant),
                            )
                        }
                    }
                    item(key = "tophit-gap") { Spacer(Modifier.height(8.dp)) }
                }
                if (tabHits.isNotEmpty()) {
                    itemsIndexed(tabHits, key = { _, t -> "t:" + t.id }) { i, t ->
                        Surface(onClick = { onPickTab(t) }, shape = segShape(i, tabHits.size), color = cs.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                            ListItem(
                                headlineContent = { Text(t.label(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                supportingContent = { Text("Перейти на вкладку · " + (t.siteHost() ?: t.url), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                leadingContent = { TabSiteIcon(t, 32.dp, shape = CircleShape) },
                                trailingContent = { Icon(HripsIcons.OpenTab, null, Modifier.size(20.dp), tint = cs.onSurfaceVariant) },
                                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            )
                        }
                    }
                    item(key = "tabs-gap") { Spacer(Modifier.height(8.dp)) }
                }
                if (chips.isNotEmpty()) {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(chips) { c ->
                                Surface(onClick = { input.setTextAndPlaceCursorAtEnd(c.text) }, shape = HripsShapes.S, color = cs.surfaceContainerHigh) {
                                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        if (c.icon != null) {
                                            Icon(c.icon, null, Modifier.size(16.dp), tint = cs.onSurfaceVariant)
                                            Spacer(Modifier.width(8.dp))
                                        }
                                        Text(c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                                    }
                                }
                            }
                        }
                    }
                }
                sections.forEach { rows ->
                    itemsIndexed(rows, key = { _, r -> (if (r.deletable) "h:" else "c:") + r.tap }) { i, r ->
                        val shape = segShape(i, rows.size)
                        val rowContent: @Composable () -> Unit = {
                            Surface(
                                onClick = { submit(r.tap) },
                                shape = shape,
                                color = cs.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                ListItem(
                                    headlineContent = { Text(r.text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = if (r.sub != null) { { Text(r.sub, maxLines = 1, overflow = TextOverflow.Ellipsis) } } else null,
                                    leadingContent = { Icon(r.icon, null, tint = cs.onSurfaceVariant) },
                                    trailingContent = if (r.fill != null) {
                                        {
                                            IconButton(onClick = { input.setTextAndPlaceCursorAtEnd(r.fill) }) {
                                                Icon(HripsIcons.InsertQuery, "Подставить в строку", tint = cs.onSurfaceVariant)
                                            }
                                        }
                                    } else null,
                                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                                )
                            }
                        }
                        if (r.deletable) {
                            SwipeRow("Удалить", { store.removeSearch(r.text) }, Modifier.animateItem(), content = rowContent)
                        } else {
                            Box(Modifier.animateItem()) { rowContent() }
                        }
                    }
                    item { Spacer(Modifier.height(10.dp)) }
                }
                if (!typing && store.searches.isNotEmpty()) {
                    item {
                        HripsTextButton(onClick = { store.clearSearches() }, modifier = Modifier.fillMaxWidth()) { Text("Очистить все") }
                    }
                }
            }
        }
    }
}

/** Поле в карточке планшета отступает сверху как адрес в шапке, поэтому раскрывается ровно на его месте. */
internal val SearchCardTop = 6.dp

/** Открытая страница под строкой адреса: скопировать или отправить ссылку в одно нажатие. */
@Composable
private fun PageCard(page: Tab, onCopy: () -> Unit, onShare: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = HripsShapes.L, color = cs.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(page.label(), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold) },
            supportingContent = { Text(page.url.removePrefix("https://"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingContent = { TabSiteIcon(page, 32.dp, shape = CircleShape) },
            trailingContent = {
                Row {
                    IconButton(onClick = onCopy) { Icon(HripsIcons.Copy, "Копировать адрес", tint = cs.onSurfaceVariant) }
                    IconButton(onClick = onShare) { Icon(HripsIcons.Share, "Поделиться страницей", tint = cs.onSurfaceVariant) }
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
    }
}

@Composable
fun EnginePicker(current: SearchEngine, glass: Boolean, bar: Dp = HripsLayout.BarHeight, onPick: (SearchEngine) -> Unit) {
    val chip = HripsLayout.chip(bar)
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    val rotation = animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>(),
        label = "chevron",
    )
    Box {
        // Со стеклом: лёгкий налёт чернил и тонкая кромка. Без стекла: сплошная заливка цветом темы, без кромки
        // и просвечивания. Открытое меню подсвечивает капсулу сильнее.
        val ink = LocalContentColor.current
        val solid = cs.surfaceContainerHigh
        val fill by animateColorAsState(
            when {
                glass -> ink.copy(alpha = if (open) 0.16f else 0.08f)
                else -> ink.copy(alpha = if (open) 0.18f else 0.10f).compositeOver(solid)
            },
            label = "engineChip",
        )
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Surface(
            onClick = { open = true },
            shape = CircleShape,
            color = fill,
            contentColor = ink,
            border = if (glass) BorderStroke(1.dp, ink.copy(alpha = 0.10f)) else null,
            modifier = Modifier.height(chip),
        ) {
            Row(Modifier.padding(start = 4.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                EngineLogo(current, chip - 8.dp)
                Spacer(Modifier.width(2.dp))
                Icon(
                    HripsIcons.ChevronDown,
                    "Поисковая система",
                    Modifier.size(18.dp).graphicsLayer { rotationZ = rotation.value },
                    tint = ink.copy(alpha = 0.72f),
                )
            }
        }
        }
        HripsDropdown(
            expanded = open,
            onDismissRequest = { open = false },
        ) {
            Text(
                "Искать через (только сейчас)",
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            SearchEngines.all.forEach { e ->
                val selected = e.name == current.name
                Surface(
                    onClick = { onPick(e); open = false },
                    shape = HripsShapes.M,
                    color = if (selected) cs.primaryContainer else Color.Transparent,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp).fillMaxWidth(),
                ) {
                    Row(
                        Modifier.widthIn(min = 220.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EngineLogo(e, 32.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(e.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        if (selected) Icon(HripsIcons.Check, null, Modifier.padding(start = 12.dp).size(20.dp), tint = cs.primary)
                    }
                }
            }
        }
    }
}

@Composable
fun EngineLogo(e: SearchEngine, size: Dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        Favicon("https://${e.host}", size, fill = true) {
            Box(Modifier.size(size).background(Color(e.color)), contentAlignment = Alignment.Center) {
                Text(e.name.first().uppercase(), color = Color.White, fontSize = with(LocalDensity.current) { (size * 0.5f).toSp() }, fontWeight = FontWeight.Bold)
            }
        }
    }
}
