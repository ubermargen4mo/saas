package com.hrips.browser

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.layout.onSizeChanged
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.mozilla.geckoview.GeckoView

internal fun Tab.label() = when {
    home && isPrivate -> "Приватная вкладка"
    home -> "Начальная страница"
    else -> title.ifBlank { url }
}

private const val AUTO_CAPTURE_GAP_MS = 5_000L
private const val CAPTURE_SCROLL_IDLE_MS = 600L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun BrowserScreen(browser: Browser) {
    var showTabs by remember { mutableStateOf(false) }
    val pinnedTab = remember(showTabs) {
        if (showTabs) Snapshot.withoutReadObservation { browser.current } else null
    }
    val tab = pinnedTab ?: browser.current
    var pullPx by remember(tab) { mutableFloatStateOf(0f) }
    var pullRefreshing by remember(tab) { mutableStateOf(false) }
    val density = LocalDensity.current
    val pullThresholdPx = with(density) { 110.dp.toPx() }
    LaunchedEffect(pullRefreshing, tab) {
        if (!pullRefreshing) return@LaunchedEffect
        withTimeoutOrNull(3000) { snapshotFlow { tab.loading }.first { it } }
        withTimeoutOrNull(30000) { snapshotFlow { tab.loading }.first { !it } }
        pullRefreshing = false
    }
    LaunchedEffect(tab.id, tab.home) { tab.expandChrome() }
    LaunchedEffect(tab.id, tab.home, tab.textScale) { browser.syncTextScale(tab) }
    val store = browser.store
    val context = LocalContext.current
    val appContext = context.applicationContext
    val app = appContext as HripsApp
    val activity = context as? Activity
    val wide = isWideWindow()
    // Один снимок на переключение группы или изменение списка, а не 3–6 фильтраций на каждый кадр.
    val contextTabs by remember(browser, tab) { androidx.compose.runtime.derivedStateOf { browser.contextTabs(tab) } }
    val ctxTabs = contextTabs.size
    val tabsRule = when (store.tabsShow) {
        // Как в Safari: единственная вкладка с начальной страницей полосы не требует.
        TABS_ALWAYS -> ctxTabs > 1 || !tab.home
        TABS_MORE_THAN_TWO -> ctxTabs > 1
        else -> false
    }
    val tabsVisible = wide && (store.tabsOverride ?: tabsRule)
    val inlineTabs = wide && store.tabsStyle == TABS_STYLE_INLINE
    val classicTabs = wide && store.tabsStyle == TABS_STYLE_CLASSIC
    val stripTabs = wide && store.tabsStyle == TABS_STYLE_STRIP
    var showHistory by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    // Из меню выбора поиска настройки открываются сразу на «Поиске».
    var settingsStart by remember { mutableStateOf<SettingsPage?>(null) }
    var showSitePerms by remember { mutableStateOf(false) }
    var showPasswords by remember { mutableStateOf(false) }
    var showDownloads by remember { mutableStateOf(false) }
    var showRecentDownloads by remember { mutableStateOf(false) }
    var showExtManager by remember { mutableStateOf(false) }
    var showExtMenu by remember { mutableStateOf(false) }
    var showExtSheet by remember { mutableStateOf(false) }
    var extFocus by remember { mutableStateOf<String?>(null) }
    val extFiles = rememberExtFileActions(browser.extensions)
    val openExtStore = { showExtManager = false; browser.newTab(Extensions.STORE_URL); Unit }
    val extNav = ExtNavigation(
        manage = { extFocus = null; showExtManager = true },
        store = openExtStore,
        details = { extFocus = it.id; showExtManager = true },
    )
    var showSearch by remember { mutableStateOf(false) }
    var showTools by remember { mutableStateOf(false) }
    var showPageOptions by remember { mutableStateOf(false) }
    var showReaderSheet by remember { mutableStateOf(false) }
    var showPageQr by remember { mutableStateOf(false) }
    var showPageSecurity by remember { mutableStateOf(false) }
    var showQrScan by remember { mutableStateOf(false) }
    val clipboard = remember { appContext.getSystemService(ClipboardManager::class.java) }
    val imageRequest = remember { PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly) }
    var findOpen by remember { mutableStateOf(false) }
    var oneOff by remember { mutableStateOf<SearchEngine?>(null) }
    val destination = browser.requestedDestination
    LaunchedEffect(destination) {
        // Переход по внешней ссылке или уведомлению не должен остаться под переключателем,
        // даже если он закрепил старую вкладку. Обычный возврат в приложение ничего не закрывает.
        if (destination == null || destination != browser.requestedDestination) return@LaunchedEffect
        showTabs = false
        showSearch = false
        showSettings = false
        showTools = false
        showPageOptions = false
        showReaderSheet = false
        showQrScan = false
        showPageQr = false
        showPageSecurity = false
        showSitePerms = false
        showPasswords = false
        showHistory = false
        showBookmarks = false
        showExtManager = false
        showExtMenu = false
        showRecentDownloads = false
        showExtSheet = false
        findOpen = false
        oneOff = null
        browser.contextMenu = null
        showDownloads = destination == BrowserDestination.DOWNLOADS
        browser.requestedDestination = null
    }
    val parsed = remember(tab.url, tab.home, SearchEngines.all) { if (tab.home) null else parseSearch(tab.url) }
    // Источник могли удалить или изменить в настройках, пока он был выбран здесь.
    val picked = oneOff?.let { SearchEngines.byId(it.id) }
    val shownEngine = parsed?.first ?: picked ?: SearchEngines.current
    LaunchedEffect(tab, tab.home, parsed) {
        if (tab.home) tab.searchedWith = null else parsed?.let { tab.searchedWith = it.first }
    }
    // Картинка ищется там, где выбран поиск сейчас, а не в основном: в адресе, меню выбора или в поиске,
    // из которого открыта эта страница.
    fun imageEngine(): SearchEngine = parsed?.first ?: picked
        ?: generateSequence(tab) { browser.openerOf(it) }.take(8).firstNotNullOfOrNull { t -> t.searchedWith?.let { SearchEngines.byId(it.id) } }
        ?: SearchEngines.current
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) ImageSearch.start(appContext, uri, imageEngine(), tab) { browser.tabs.contains(tab) }
    }
    val pickEngine: (SearchEngine) -> Unit = { e ->
        if (parsed != null) tab.load(parsed.second, e) else oneOff = e
    }

    val searchByImage: () -> Unit = { pickImage.launch(imageRequest) }
    val openPageMenu: () -> Unit = { if (tab.readerActive) showReaderSheet = true else showPageOptions = true }
    val closeCurrentTab: () -> Unit = { browser.closeTab(browser.currentIndex) }
    val tabIndex = remember(contextTabs, tab) { contextTabs.indexOf(tab).coerceAtLeast(0) }

    val copyAddress: () -> Unit = {
        val copied = runCatching {
            clipboard?.setPrimaryClip(ClipData.newPlainText("", tab.url))
        }.isSuccess && clipboard != null
        Notices.show(if (copied) "Адрес скопирован" else "Не удалось скопировать")
    }
    val shareAddress: () -> Unit = { PageActions.share(activity ?: appContext, tab) }
    val pasteAndGo: () -> Unit = {
        val text = runCatching {
            clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(appContext)?.toString()?.trim()
        }.getOrNull().orEmpty()
        if (text.isEmpty()) {
            Notices.show("Буфер обмена пуст")
        } else {
            if (isSearch(text) && !tab.isPrivate) store.addSearch(text)
            tab.load(text, shownEngine)
            oneOff = null
        }
    }

    val canReturnToPage = tab.home && tab.hasReturn
    val opener = browser.openerOf(tab)
    val goBack: () -> Unit = {
        when {
            canReturnToPage -> tab.returnToPage()
            tab.canGoBack -> tab.goBack()
            tab.hasReturn -> tab.returnToPage()
            opener == null && tab.fromApp -> {
                val index = browser.tabs.indexOf(tab)
                if (index >= 0) browser.closeTab(index)
                activity?.moveTaskToBack(true)
            }
            else -> browser.returnToOpener(tab)
        }
    }
    val backEnabled = !tab.home && (tab.canGoBack || opener != null || tab.hasReturn)
    BackHandler(enabled = canReturnToPage || tab.canGoBack || tab.hasReturn || opener != null || tab.fromApp) { goBack() }
    BackHandler(enabled = tab.readerActive) { tab.closeReader() }

    DisposableEffect(tab) {
        if (browser.isAppVisible) browser.setTabActive(tab, true, true)
        onDispose { browser.setTabActive(tab, false, false) }
    }

    LaunchedEffect(tab.session) {
        if (browser.isAppVisible) browser.setTabActive(tab, true, true)
    }

    var immersive by remember { mutableStateOf(false) }
    LaunchedEffect(tab) { immersive = false }
    val fs = tab.fullscreen || immersive
    LaunchedEffect(wide, fs) { if (!wide || fs) showRecentDownloads = false }
    LaunchedEffect(fs) {
        val w = activity?.window ?: return@LaunchedEffect
        val c = WindowCompat.getInsetsController(w, w.decorView)
        if (fs) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    BackHandler(enabled = fs) { if (tab.fullscreen) tab.exitFullscreen() else immersive = false }

    val priv = tab.isPrivate
    LaunchedEffect(priv, store.allowPrivateShots) {
        val w = activity?.window ?: return@LaunchedEffect
        if (priv && !store.allowPrivateShots) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else w.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    val viewRef = remember { arrayOfNulls<GeckoView>(1) }
    val origins = remember { OriginTracker() }
    var tabsFade by remember { mutableStateOf(false) }
    val overlaysOpen by rememberUpdatedState(showTabs || showSearch || showHistory || showBookmarks)
    val requestTabs: () -> Unit = {
        val around = browser.thumbCandidates(radius = 8)
        TabThumbs.prefetch(appContext, around.take(12).map { it.second.id }, small = true)
        val center = browser.currentIndex
        TabThumbs.prefetch(appContext, around.filter { abs(it.first - center) <= 1 }.map { it.second.id }, small = false)
        // Захват кадра не блокирует переход. При опоздании он обновит только карточку,
        // а не откроет переключатель второй раз после «Назад».
        if (!tab.home && !TabThumbs.isFresh(tab.id)) {
            captureThumbnail(activity, viewRef[0], tab, allowPixelCopy = false, timeoutMs = 600) { }
        }
        tabsFade = !wide && tab.thumbnail != null && !tab.home
        origins.flight = null
        origins.heroFlight = tabsFade
        showTabs = true
    }
    val openSearch: () -> Unit = {
        if (!tab.home && !TabThumbs.isFresh(tab.id)) captureThumbnail(activity, viewRef[0], tab, allowPixelCopy = false) { }
        showSearch = true
    }

    val pickTab: (Tab) -> Unit = { target ->
        val i = browser.tabs.indexOf(target)
        if (i >= 0 && i != browser.currentIndex) {
            if (!tab.home && !TabThumbs.isFresh(tab.id)) {
                captureThumbnail(activity, viewRef[0], tab, allowPixelCopy = false, acceptAfterDeparture = true) { }
            }
            browser.currentIndex = i
        }
    }
    val swipeTab: (Int) -> Unit = { d ->
        contextTabs.getOrNull(tabIndex + d)?.let(pickTab)
    }
    // Как в Safari: смахивание адреса дальше последней вкладки открывает новую, в той же группе.
    val canAddTab = !tab.home && contextTabs.isNotEmpty() && tabIndex == contextTabs.lastIndex
    val swipeSide: (Int) -> Unit = { d ->
        if (d > 0 && canAddTab) {
            if (!TabThumbs.isFresh(tab.id)) {
                captureThumbnail(activity, viewRef[0], tab, allowPixelCopy = false, acceptAfterDeparture = true) { }
            }
            val group = store.groupOf(tab.id)
            val fresh = browser.newTab(incognito = tab.isPrivate, returnToPrevious = false)
            if (!tab.isPrivate && group.isNotEmpty()) store.assignTab(fresh.id, group)
        } else {
            swipeTab(d)
        }
    }

    LaunchedEffect(tab, tab.url, tab.home) {
        if (tab.home) return@LaunchedEffect
        snapshotFlow { tab.loading }
            .distinctUntilChanged()
            .collectLatest { loading ->
                if (loading) return@collectLatest
                // Снимок страницы (чтение кадра с GPU и два JPEG) дорог: при цепочках редиректов и быстрых переходах
                // не чаще раза в AUTO_CAPTURE_GAP_MS; при открытии вкладок свежий снимок всё равно делается отдельно.
                val since = TabThumbs.capturedAgoMs(tab.id) ?: Long.MAX_VALUE
                delay(maxOf(700L, AUTO_CAPTURE_GAP_MS - since))
                // Чтение кадра с GPU посреди прокрутки даёт заметный рывок: ждём, пока страница остановится.
                while (tab.scrollIdleMs() < CAPTURE_SCROLL_IDLE_MS) delay(CAPTURE_SCROLL_IDLE_MS)
                if (!tab.loading && !overlaysOpen && browser.isAppVisible && !TabThumbs.isFresh(tab.id)) {
                    captureThumbnail(activity, viewRef[0], tab) { }
                }
            }
    }

    LaunchedEffect(Unit) {
        val ids = browser.tabs.filter { !it.isPrivate && !it.home }.map { it.id }
        if (ids.isNotEmpty()) TabThumbs.prune(appContext, ids.toSet())
    }
    LaunchedEffect(browser.tabs.size, browser.currentIndex, showTabs) {
        if (showTabs) return@LaunchedEffect
        val ids = browser.thumbCandidates(radius = 10)
            .filter { it.second.thumbnail == null }
            .take(12)
            .map { it.second.id }
        TabThumbs.prefetch(appContext, ids, small = true)
    }

    val findPhone = findOpen && !wide && !tab.home && !fs
    val keepBar = store.glass.enabled && store.glass.keepExpanded
    val compact = tab.chromeHidden && (!keepBar || tab.chromePinned)
    val collapsed = !wide && !tab.home && (compact || findPhone) && !showTools && !showPageOptions && !showReaderSheet
    val findLiftTarget = if (findPhone) HripsLayout.BarHeight + HripsLayout.FindGap * 2 - HripsLayout.BarGap else 0.dp
    val findLift by animateDpAsState(
        findLiftTarget,
        HripsMotion.barCollapse(),
        label = "findLift",
    )
    val expandBar: () -> Unit = {
        if (findOpen) findOpen = false
        tab.expandChrome()
    }

    val homeArt = app.wallpaper.current()
    // Планшет: обои главной лежат под всем окном, вместе со строкой состояния, вкладками и панелью адреса.
    val windowArt = if (wide && tab.home && !tab.isPrivate) homeArt else null
    val glass = rememberBarGlass(if (fs) null else if (wide) headerGlassStyle(store.glass) else store.glass)
    // Планшет со стеклом: страница лежит под шапкой. PDF, ошибки и приложения без прокрутки остаются под ней по-старому.
    val glassTop = wide && !fs && glass?.scene != null
    val pageUnder = glassTop && if (tab.home) !tab.isPrivate
        else !tab.errorPage && (tab.underHeader ?: tab.url.startsWith("http"))
    var headerPx by remember { mutableIntStateOf(0) }
    var pageWidthPx by remember { mutableIntStateOf(0) }
    var homeScrolled by remember(tab.id) { mutableStateOf(false) }
    LaunchedEffect(glassTop, tab.home, tab.session, density) {
        var first = true
        snapshotFlow { headerPx to pageWidthPx }.collectLatest { (h, w) ->
            // Пока полоса вкладок выезжает, странице не нужен каждый промежуточный размер.
            if (!first) delay(160)
            first = false
            ThemeColor.setTop(tab.sessionIfCreated, if (glassTop && !tab.home) h / density.density else 0f, w / density.density)
        }
    }
    val pageClip = remember { IntArray(1) }
    val barTargetDp = if (collapsed) HripsLayout.BarCompactHeight else HripsLayout.BarHeight
    val barClipDp = animateDpAsState(
        barTargetDp,
        HripsMotion.barCollapse(),
        label = "pageClip",
    )
    val navBottomPx = WindowInsets.navigationBars.getBottom(density)
    val imeShown = WindowInsets.isImeVisible
    val imeInsets = WindowInsets.ime
    val clipActive = !fs && !wide && !tab.home && (!imeShown || findPhone)
    val bottomBase = { if (findPhone) maxOf(imeInsets.getBottom(density), navBottomPx) else if (imeShown) 0 else navBottomPx }
    val clipPx = { h: Dp -> if (clipActive) bottomBase() + with(density) { (HripsLayout.BarGap + h + 6.dp).roundToPx() } else 0 }
    // The page script lifts the site's own bottom bars with a CSS transition and re-measures at most every 250 ms,
    // so it only needs where the bar ends up. Sending every animation frame crossed into the content process
    // ~20 times per collapse and made its first pass measure a half-way inset.
    LaunchedEffect(clipActive, navBottomPx, density, tab.session, imeShown, findPhone, glass != null, barTargetDp) {
        ThemeColor.setInset(tab.sessionIfCreated, clipPx(barTargetDp + findLiftTarget) / density.density, glass != null)
    }
    // Gecko's fixed-bottom offset is a cheap compositor call and has to follow the bar frame by frame.
    LaunchedEffect(clipActive, navBottomPx, density, tab.session, imeShown, findPhone, glass != null) {
        snapshotFlow { barClipDp.value + findLift }.collectLatest { h ->
            val px = clipPx(h)
            if (pageClip[0] == px) return@collectLatest
            pageClip[0] = px
            runCatching { viewRef[0]?.setVerticalClipping(px) }
        }
    }
    val overlayOpen = showSearch || findOpen || showTabs || showTools || showPageOptions || showReaderSheet || showHistory || showBookmarks ||
        showSettings || showSitePerms || showPasswords || showDownloads || showExtManager || showQrScan
    val shortcuts: (KeyEvent) -> Boolean = h@{ ev ->
        if (ev.action != KeyEvent.ACTION_DOWN || fs) return@h false
        val k = ev.keyCode
        if (k == KeyEvent.KEYCODE_FORWARD) {
            if (overlayOpen || ev.repeatCount > 0) return@h false
            if (tab.canGoForward && !tab.home) tab.goForward()
            return@h true
        }
        val ctrl = ev.isCtrlPressed
        val alt = ev.isAltPressed
        val shift = ev.isShiftPressed
        if (!ctrl && !alt && k != KeyEvent.KEYCODE_F5 && k != KeyEvent.KEYCODE_F6) return@h false
        if (overlayOpen && !(ctrl && (k == KeyEvent.KEYCODE_T || k == KeyEvent.KEYCODE_N))) return@h false
        if (ev.repeatCount > 0) return@h true
        when {
            ctrl && shift && k == KeyEvent.KEYCODE_T -> browser.reopenLast()
            ctrl && shift && k == KeyEvent.KEYCODE_N -> browser.newTab(incognito = true)
            ctrl && k == KeyEvent.KEYCODE_T -> browser.newTab(incognito = browser.current.isPrivate)
            ctrl && k == KeyEvent.KEYCODE_W -> browser.closeTab(browser.currentIndex)
            ctrl && (k == KeyEvent.KEYCODE_L || k == KeyEvent.KEYCODE_K) -> openSearch()
            alt && k == KeyEvent.KEYCODE_D -> openSearch()
            k == KeyEvent.KEYCODE_F6 -> openSearch()
            (ctrl && k == KeyEvent.KEYCODE_R) || k == KeyEvent.KEYCODE_F5 -> if (!tab.home) tab.reload()
            ctrl && k == KeyEvent.KEYCODE_F -> if (!tab.home) findOpen = true
            ctrl && k == KeyEvent.KEYCODE_D -> if (!tab.home) toggleBookmarkWithNotice(store, tab.url, tab.title)
            ctrl && k == KeyEvent.KEYCODE_H -> showHistory = true
            ctrl && k == KeyEvent.KEYCODE_J -> showDownloads = true
            ctrl && (k == KeyEvent.KEYCODE_TAB || k == KeyEvent.KEYCODE_PAGE_DOWN || k == KeyEvent.KEYCODE_PAGE_UP) ->
                swipeTab(if (k == KeyEvent.KEYCODE_PAGE_UP || (k == KeyEvent.KEYCODE_TAB && shift)) -1 else 1)
            ctrl && k in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> {
                val list = contextTabs
                val n = k - KeyEvent.KEYCODE_1
                (if (n == 8) list.lastOrNull() else list.getOrNull(n))?.let { pickTab(it) }
            }
            alt && k == KeyEvent.KEYCODE_DPAD_LEFT -> goBack()
            alt && k == KeyEvent.KEYCODE_DPAD_RIGHT -> if (tab.canGoForward && !tab.home) tab.goForward()
            else -> return@h false
        }
        true
    }
    val shortcutsNow by rememberUpdatedState(shortcuts)
    DisposableEffect(Unit) {
        KeyShortcuts.handler = { ev -> shortcutsNow(ev) }
        onDispose { KeyShortcuts.handler = null }
    }
    val noticeLift by animateDpAsState(
        if (collapsed) HripsLayout.BarHeight - HripsLayout.BarCompactHeight else 0.dp,
        MaterialTheme.motionScheme.defaultSpatialSpec<Dp>(),
        label = "noticeLift",
    )
    val barText = remember(tab.url, tab.home, parsed) {
        when {
            tab.home -> ""
            parsed != null -> parsed.second
            else -> tab.siteHost() ?: tab.url.removePrefix("https://")
        }
    }
    val statusColor = MaterialTheme.colorScheme.surface
    // Читается в шапке и в эффекте ниже, а не здесь: сайт меняет цвет при прокрутке, весь экран от этого не пересобирается.
    val appDark = isAppDark()
    val siteColor = { if (wide && !tab.home && !tab.isPrivate && !tab.errorPage) pageColor(tab, top = true, appDark) else null }
    // Читалка на весь экран: полоса строки состояния телефона и значки системы тоже на её листе.
    val paper = { if (tab.readerActive && !tab.home && !tab.isPrivate && !tab.errorPage) pageColor(tab, top = true, appDark) else null }
    val siteOnTop = wide && (!overlayOpen || showSearch) && !fs && store.firstRunDone
    // Маленькие меню обои не закрывают, полноэкранные страницы закрывают.
    val pageCovers = (showSearch && !wide) || showTabs || showHistory || showBookmarks || showSettings || showSitePerms ||
        showPasswords || showDownloads || showExtManager || showQrScan || !store.firstRunDone
    val artBright = if (pageCovers) null else windowArt?.bright
    LaunchedEffect(activity, statusColor) {
        activity?.window?.setBackgroundDrawable(statusColor.toArgb().toDrawable())
    }
    val searchCovers = showSearch && !wide
    LaunchedEffect(activity, statusColor, appDark, siteOnTop, fs, artBright, tab, searchCovers, pageCovers, store.glass.enabled) {
        val window = activity?.window ?: return@LaunchedEffect
        // На фоне L≈0.18 контраст чёрного и белого равен, не L=0.5.
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        snapshotFlow {
            val sheet = if (pageCovers || fs) null else paper()
            val top = (if (siteOnTop) siteColor() else null) ?: sheet ?: statusColor
            // Открытый поиск телефона закрывает весь экран и бывает светлым при тёмной теме.
            val search = if (searchCovers) siteSearchLight(tab, store.glass.enabled, top = false, dark = appDark) else null
            (search ?: artBright ?: (top.luminance() > 0.179f)) to (search ?: artBright ?: ((sheet ?: statusColor).luminance() > 0.179f))
        }.collect { (top, bottom) ->
            controller.isAppearanceLightStatusBars = top
            controller.isAppearanceLightNavigationBars = bottom
        }
    }

    CompositionLocalProvider(
        LocalOrigins provides origins,
        LocalEngineSettings provides { showSearch = false; settingsStart = SettingsPage.SEARCH; showSettings = true },
    ) {
    val sideInsets = rememberStableInsets(
        WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal),
        "боковые",
    )
    val statusInsets = rememberStableInsets(WindowInsets.statusBars, "строка состояния")
    val navInsets = rememberStableInsets(WindowInsets.navigationBars, "навигация")
    val headerFill = windowArt?.let {
        MaterialTheme.colorScheme.surfaceContainerHigh.let { c -> if (store.glass.enabled) c.copy(alpha = 0.72f) else c }
    }
    Box(Modifier.fillMaxSize()) {
    // Под открытой страницей настроек, вкладок или истории главная не видна, и рисовать её незачем. Боковые полосы
    // у выреза страница не закрывает, там обои остаются. Страницы сайтов не трогаем: ими управляет движок.
    val homeHidden = tab.home && !fs
    if (windowArt != null) key("window-art") {
        FadeInBox(glassUnder(if (glassTop) glass else null).skipDrawWhen {
            homeHidden && origins.covered && sideInsets.getLeft(this, layoutDirection) == 0 && sideInsets.getRight(this, layoutDirection) == 0
        }) { WallpaperBackdrop(windowArt) }
    }
    Box(Modifier.fillMaxSize().then(if (fs) Modifier else Modifier.windowInsetsPadding(sideInsets)).trackTouches(origins)) {
    Column(Modifier.fillMaxSize().skipDrawWhen { homeHidden && origins.covered }.pageImePadding(overlayOpen)) {
        if (!fs) {
        CompositionLocalProvider(LocalHeaderFill provides headerFill) {
        Box(Modifier.floatOverPage(glassTop) { if (headerPx != it) headerPx = it }) {
        SiteHeaderTheme(siteColor, glass = pageUnder) {
        CompositionLocalProvider(LocalHeaderGlass provides if (pageUnder) glass else null) {
        HeaderFrame(if (glassTop) glass else null, scrolled = pageUnder && if (tab.home) homeScrolled else tab.scrolled) {
        Column(Modifier.fillMaxWidth()) {
        val classic = if (classicTabs) rememberClassicHeader(tabsVisible) else null
        Column(Modifier.fillMaxWidth().then(if (wide) Modifier else Modifier.background(paper() ?: statusColor)).classicTrack(classic).windowInsetsPadding(statusInsets)) {
            if (classic != null) {
                AnimatedVisibility(visible = tabsVisible) { TabStrip(browser, classic = classic) }
            }
            if (stripTabs && store.tabsPos == TABS_ABOVE) {
                AnimatedVisibility(visible = tabsVisible) { TabStrip(browser, above = true) }
            }
            // Под классическими вкладками панель сплошная: у кнопок лёгкая подложка вместо своего стекла.
            ClassicControls(classic != null) {
            AnimatedVisibility(
                visible = wide,
                enter = fadeIn(tween(HripsMotion.ChromeMs)),
                exit = ExitTransition.None,
            ) {
            val roomy = LocalWindowInfo.current.containerDpSize.width >= 840.dp
            val bs = if (roomy) 40.dp else 36.dp
            val ic = Modifier.size(22.dp)
            val haptic = LocalHapticFeedback.current
            TabletToolbar(
                fill = inlineTabs,
                modifier = Modifier.fillMaxWidth().classicPaper(classic).padding(horizontal = 12.dp, vertical = 6.dp),
                leading = { Row(verticalAlignment = Alignment.CenterVertically) {
                ToolbarGroup {
                    BarButton(modifier = Modifier.size(bs), onClick = { store.overrideTabs(!tabsVisible) }) {
                        Icon(HripsIcons.Sidebar, if (tabsVisible) "Скрыть вкладки" else "Показать вкладки", ic)
                    }
                    if (!tab.home) BarButton(modifier = Modifier.size(bs), onClick = { tab.goHome() }) { Icon(HripsIcons.Home, "Домой", ic) }
                }
                Spacer(Modifier.width(8.dp))
                var quickBehind by remember { mutableStateOf(false) }
                var quickAhead by remember { mutableStateOf(false) }
                Box {
                    PageTrailList(quickBehind, { quickBehind = false }, tab, forward = false, below = true)
                    PageTrailList(quickAhead, { quickAhead = false }, tab, forward = true, below = true)
                    ToolbarGroup {
                        BarButton(
                            modifier = Modifier.size(bs),
                            onClick = goBack,
                            enabled = backEnabled,
                            onLongClick = if (tab.canGoBack && !tab.home) ({
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                quickBehind = true
                            }) else null,
                            longClickLabel = "История вкладки",
                        ) { Icon(HripsIcons.ChevronBack.variant(2.2f), "Назад", Modifier.size(24.dp)) }
                        BarButton(
                            modifier = Modifier.size(bs),
                            onClick = { tab.goForward() },
                            enabled = tab.canGoForward && !tab.home,
                            onLongClick = if (tab.canGoForward && !tab.home) ({
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                quickAhead = true
                            }) else null,
                            longClickLabel = "Страницы впереди",
                        ) {
                            Icon(HripsIcons.ChevronForward.variant(2.2f), "Вперёд", Modifier.size(24.dp))
                        }
                    }
                }
                } },
                center = { Box(if (inlineTabs) Modifier.originAnchor("tabs") else Modifier, contentAlignment = Alignment.Center) {
                    val addressBar: @Composable (Boolean) -> Unit = { inTrack ->
                        AddressBar(
                            tab = tab,
                            browser = browser,
                            onSearch = openSearch,
                            engine = shownEngine,
                            query = parsed?.second,
                            onPickEngine = pickEngine,
                            modifier = Modifier.fillMaxWidth(),
                            wide = wide,
                            inline = inlineTabs,
                            inTrack = inTrack,
                            onSwipeDown = { requestTabs() },
                            onSwipeSide = swipeSide,
                            tabIndex = tabIndex,
                            canPrev = tabIndex > 0,
                            canNext = tabIndex < ctxTabs - 1 || canAddTab,
                            onPageOptions = openPageMenu,
                            homeExtras = if (tab.isPrivate) null else ({
                                BarButton(modifier = Modifier.size(bs), onClick = searchByImage) { Icon(HripsIcons.ImageSearch, "Поиск по фото", ic) }
                                BarButton(modifier = Modifier.size(bs), onClick = { showQrScan = true }) { Icon(HripsIcons.QrScan, "Сканировать QR-код", ic) }
                            }),
                            onCopy = copyAddress,
                            onShare = shareAddress,
                            onPasteGo = pasteAndGo,
                            onCloseTab = closeCurrentTab,
                            onCloseAll = browser::closeAllTabs,
                        )
                    }
                    if (inlineTabs) InlineTabsRow(browser, showTabs = tabsVisible, modifier = Modifier.fillMaxWidth(), address = addressBar) else addressBar(false)
                } },
                trailing = { Row(verticalAlignment = Alignment.CenterVertically) {
                ToolbarGroup {
                    if (roomy && !tab.home) BarButton(modifier = Modifier.size(bs), onClick = shareAddress) { Icon(HripsIcons.Share, "Поделиться", ic) }
                    // У классических вкладок «+» стоит за последней вкладкой.
                    if (!(classicTabs && tabsVisible)) NewTabButton(browser, Modifier.size(bs))
                    if (!inlineTabs) BarButton(modifier = Modifier.size(bs).originAnchor("tabs"), onClick = requestTabs) {
                        TabsIcon(browser.tabs.size, "Вкладки: ${browser.tabs.size}")
                    }
                }
                Spacer(Modifier.width(8.dp))
                var pinMenu by remember { mutableStateOf(false) }
                ToolbarGroup {
                    Box {
                        BarButton(
                            modifier = Modifier.size(bs),
                            onClick = { showExtMenu = true },
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                pinMenu = true
                            },
                        ) { Icon(HripsIcons.Puzzle, "Расширения", ic) }
                        ToolbarPinMenu(pinMenu, { pinMenu = false }, store.toolbarPins) { store.toggleToolbarPin(it.id) }
                        ExtensionsDropdown(showExtMenu, { showExtMenu = false }, browser.extensions, tab, extFiles, extNav)
                    }
                    PinnedExtensions(browser.extensions, tab, bs, if (roomy) 4 else 2, extNav)
                    ToolbarPin.entries.filter { it.id in store.toolbarPins }.forEach { pin ->
                        BarButton(
                            modifier = Modifier.size(bs),
                            enabled = pin != ToolbarPin.FIND || !tab.home,
                            onClick = {
                                when (pin) {
                                    ToolbarPin.BOOKMARKS -> showBookmarks = true
                                    ToolbarPin.HISTORY -> showHistory = true
                                    ToolbarPin.FIND -> findOpen = true
                                    ToolbarPin.SETTINGS -> { settingsStart = null; showSettings = true }
                                }
                            },
                        ) { Icon(pin.icon(), pin.title, ic) }
                    }
                    ToolbarDownloads(
                        browser.downloads, bs, open = showRecentDownloads, onOpen = { showRecentDownloads = it },
                        onAll = { showDownloads = true },
                    )
                    BarButton(modifier = Modifier.size(bs), onClick = { showTools = true }) { Icon(HripsIcons.More, "Инструменты", Modifier.size(24.dp)) }
                }
                } },
            )
            }
            }
            if (stripTabs && store.tabsPos == TABS_BELOW) {
                AnimatedVisibility(visible = tabsVisible) { TabStrip(browser) }
            }
        }
        }
        }
        }
        }
        }
        }

        if (wide) {
            TabletFindOverlay(tab, visible = findOpen && !tab.home, siteColor, glass = if (pageUnder) glass else null, gap = { if (glassTop) headerPx else 0 }, onClose = { findOpen = false })
        }

        }

        Row(Modifier.weight(1f).fillMaxWidth()) {
        if (wide) {
            AnimatedVisibility(
                visible = tabsVisible && stripTabs && store.tabsPos == TABS_LEFT,
                enter = fadeIn() + expandHorizontally(),
                exit = fadeOut() + shrinkHorizontally(),
            ) { CompositionLocalProvider(LocalHeaderFill provides headerFill) { VerticalTabs(browser, Modifier.topGap { if (glassTop) headerPx else 0 }) } }
        }
        val covered = { if (pageUnder) headerPx else 0 }
        Box(
            Modifier.weight(1f).fillMaxHeight().topGap { if (glassTop && !pageUnder) headerPx else 0 }
                .onSizeChanged { if (pageWidthPx != it.width) pageWidthPx = it.width }.glassSource(glass),
        ) {
            if (tab.home && tab.isPrivate) key("private-start") { FadeInBox {
                PrivateStartPage(
                    privateCount = browser.privateCount,
                    screenshotsBlocked = !store.allowPrivateShots,
                    onSearch = openSearch,
                    onCloseAll = { browser.closePrivateTabs() },
                    engine = if (wide) null else shownEngine,
                    onPickEngine = pickEngine,
                    showSearch = false,
                )
            } } else if (tab.home) key("start") { FadeInBox {
                StartPage(store = store, wallpaper = homeArt, onOpen = { tab.load(it) }, onSearch = openSearch, onScanQr = { showQrScan = true }, onSearchImage = searchByImage, engine = if (wide) null else shownEngine, onPickEngine = pickEngine, showSearch = false, backdrop = !wide, headerPx = covered, onScrolled = { homeScrolled = it })
            } } else {
                AndroidView(
                    // Own layer: with glass the page is a TextureView, and each of its frames invalidates the layer that
                    // holds the AndroidView. Without this that was the enclosing screen, redrawn on the UI thread per frame.
                    modifier = Modifier.fillMaxSize().graphicsLayer(),
                    factory = { ctx -> HripsGeckoView(ctx).also { viewRef[0] = it } },
                    update = {
                        it.useGlassBackend(glass?.scene != null)
                        it.incognito = tab.isPrivate
                        it.coveredTop = covered()
                        it.onSearchText = { text ->
                            browser.newTab(SearchEngines.current.searchUrl(text), incognito = tab.isPrivate)
                        }
                        it.pullEnabled = !fs
                        it.onPull = { px -> pullPx = px }
                        it.onPullRelease = { px ->
                            if (px >= pullThresholdPx) {
                                tab.reload()
                                pullRefreshing = true
                            }
                        }
                        it.setAutofillEnabled(!tab.isPrivate && app.passwords.mode == PasswordMode.SYSTEM)
                        if (it.session !== tab.session) {
                            it.release()
                            it.setSession(tab.session)
                            runCatching { it.setVerticalClipping(pageClip[0]) }
                        }
                    },
                    onRelease = { if (viewRef[0] === it) viewRef[0] = null; it.release() },
                )
                TabSwapCover(tab, Modifier.topGap(covered))
                RestoreCover(tab, Modifier.topGap(covered))
                PullIndicator({ pullPx }, pullThresholdPx, pullRefreshing, Modifier.align(Alignment.TopCenter).topGap(covered))
            }
        }
        }

        if (wide && !fs) Spacer(Modifier.windowInsetsPadding(navInsets))
    }

    val onYoutube = remember(tab.url) { runCatching { tab.url.toUri().host?.lowercase() }.getOrNull() == "m.youtube.com" }
    val stubOn = glass == null && clipActive && !tab.errorPage && onYoutube
    val stubAlpha by animateFloatAsState(if (stubOn) 1f else 0f, tween(HripsMotion.ChromeMs), label = "pageStub")
    if (!fs && !wide && !tab.home) {
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    val h = bottomBase() + (HripsLayout.BarGap + barClipDp.value + findLift + 6.dp).roundToPx()
                    val placeable = measurable.measure(constraints.copy(minHeight = h, maxHeight = h))
                    layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
                }
                .drawBehind { if (stubAlpha > 0.01f) drawRect(statusColor, alpha = stubAlpha) },
        )
    }

    AnimatedVisibility(
        visible = findPhone,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(bottom = HripsLayout.FindGap),
        enter = fadeIn(tween(HripsMotion.ChromeMs)) + slideInVertically(tween(HripsMotion.ChromeMs)) { it },
        exit = fadeOut(tween(120)) + slideOutVertically(tween(160)) { it },
    ) {
        SiteBarTheme(tab, glass = glass != null) { key(tab.id) { FindBottomBar(tab, onClose = { findOpen = false }, glass = glass) } }
    }

    if (!fs && !wide) SiteBarTheme(tab, glass = glass != null) {
        BottomBar(
            tab = tab,
            glass = glass,
            browser = browser,
            shown = barText,
            collapsed = collapsed,
            backEnabled = backEnabled,
            tabCount = ctxTabs,
            tabIndex = tabIndex,
            engine = shownEngine,
            onPickEngine = pickEngine,
            onSearchImage = searchByImage,
            onScanQr = { showQrScan = true },
            downloads = browser.downloads,
            onBack = goBack,
            onForward = { tab.goForward() },
            onAddress = openSearch,
            onPageOptions = openPageMenu,
            onMore = { showTools = true },
            onDownloads = { showDownloads = true },
            onExpand = expandBar,
            onSwipeUp = { if (collapsed) expandBar() else requestTabs() },
            onSwipeDown = { if (!tab.home) tab.collapseChrome() },
            onCopy = copyAddress,
            onShare = shareAddress,
            onPasteGo = pasteAndGo,
            onCloseTab = closeCurrentTab,
            onCloseAll = browser::closeAllTabs,
            canAddTab = canAddTab,
            onSwipeSide = swipeSide,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .then(
                    if (findPhone) Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    else Modifier.navigationBarsPadding(),
                )
                .padding(bottom = HripsLayout.BarGap)
                .offset { IntOffset(0, -findLift.roundToPx()) },
        )
    }

    LaunchedEffect(tab.id) { showExtManager = false }
    LaunchedEffect(browser.extensions.popup) { if (browser.extensions.popup != null) showExtManager = false }
    RevealHost(visible = showExtManager, group = null, onDismiss = { showExtManager = false }) {
        ExtensionsScreen(
            browser.extensions, tab.isPrivate, startOnStore = false, onBack = { showExtManager = false },
            files = extFiles, onOpenStore = openExtStore, focus = extFocus,
        )
    }
    if (showExtSheet) {
        ExtensionsSheet(onDismiss = { showExtSheet = false }, browser.extensions, tab, extNav)
    }
    browser.extensions.removing?.let { ExtensionRemoveDialog(it, browser.extensions) }
    browser.extensions.prompt?.let { p ->
        ExtensionPromptDialog(p) { allow, priv -> browser.extensions.answerPrompt(allow, priv) }
    }
    browser.extensions.popup?.let { p ->
        ExtensionPopupWindow(p, wide, onClose = { browser.extensions.closePopup() })
    }
    browser.extensions.error?.let { msg ->
        ExtensionErrorDialog(msg) { browser.extensions.error = null }
    }

    RevealHost(visible = showDownloads, group = null, onDismiss = { showDownloads = false }) {
        DownloadsScreen(browser.downloads, onBack = { showDownloads = false })
    }
    RevealHost(visible = showHistory, group = null, onDismiss = { showHistory = false }) {
        HistoryScreen(store, onOpen = { tab.load(it); showHistory = false }, onBack = { showHistory = false })
    }
    RevealHost(visible = showBookmarks, group = null, onDismiss = { showBookmarks = false }) {
        BookmarksScreen(store, onOpen = { tab.load(it); showBookmarks = false }, onBack = { showBookmarks = false })
    }
    RevealHost(visible = showQrScan, group = null, onDismiss = { showQrScan = false }) {
        QrScannerScreen(
            onOpen = { url -> showQrScan = false; browser.newTab(url, incognito = tab.isPrivate) },
            onClose = { showQrScan = false },
        )
    }
    RevealHost(visible = showSettings, group = null, onDismiss = { showSettings = false }) {
        SettingsScreen(
            browser = browser,
            app = app,
            onBack = { showSettings = false },
            onSitePermissions = { showSitePerms = true },
            onPasswords = { showPasswords = true },
            start = settingsStart,
        )
    }
    RevealHost(visible = showTabs, group = "tabs", startColor = MaterialTheme.colorScheme.surfaceContainer, onDismiss = {
        if (!wide) origins.flyToPage(browser.current, origins.currentCardRect)
        showTabs = false
    }, fadeOnly = !wide, selfAnimated = !wide) {
        TabSwitcher(
            browser = browser,
            onClose = { showTabs = false },
            onHistory = { showTabs = false; showHistory = true },
        )
    }
    if (showTabs && tabsFade) {
        tab.thumbnail?.let { TabsCollapseOverlay(it) }
    }
    TabsExpandOverlay()
    val searchContent: @Composable () -> Unit = {
        SearchPanel(
            store = store,
            floating = wide,
            page = tab.takeIf { !it.home },
            openTabs = { browser.tabs.filter { it !== tab && !it.home && it.isPrivate == tab.isPrivate } },
            onPickTab = { showSearch = false; pickTab(it) },
            onCopyPage = { showSearch = false; copyAddress() },
            onSharePage = { showSearch = false; shareAddress() },
            initial = if (tab.home) "" else parsed?.second ?: tab.url,
            initialEngine = shownEngine,
            onPickEngine = { if (parsed == null) oneOff = it },
            onSubmit = { text, engine ->
                if (isSearch(text) && !tab.isPrivate) store.addSearch(text)
                tab.load(text, engine)
                oneOff = null
                showSearch = false
            },
            incognito = tab.isPrivate,
        )
    }
    // Планшет: карточка на месте адреса, страница остаётся видна. Телефон: поиск на весь экран.
    // Открытый поиск светлый или тёмный вместе со строкой адреса, из которой раскрылся.
    AddressSearchTheme(tab, glass = store.glass.enabled, top = wide, seed = store.themeSeed) { if (wide) {
        SearchDropdown(visible = showSearch, onDismiss = { showSearch = false }, content = searchContent)
    } else {
        RevealHost(
            visible = showSearch, group = "search", startColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            onDismiss = { showSearch = false }, content = searchContent,
        )
    } }
    DownloadPrompt(browser.downloads)
    DownloadFlightOverlay(browser.downloads.fx)

    RevealHost(visible = showSitePerms, group = null, onDismiss = { showSitePerms = false }) {
        SitePermissionsScreen(browser.runtime, browser.permissions.sites, onBack = { showSitePerms = false })
    }
    RevealHost(visible = showPasswords, group = null, onDismiss = { showPasswords = false }) {
        PasswordsScreen(app.passwords, onOpenSite = { url -> showPasswords = false; showSettings = false; browser.newTab(url, incognito = tab.isPrivate) }, onBack = { showPasswords = false })
    }

    if (!store.firstRunDone) FirstRunScreen(store, browser.permissions)

    Box(
        if (wide) Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 100.dp, end = 12.dp)
        else Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(bottom = HripsLayout.BarGap + HripsLayout.BarHeight + 8.dp, end = HripsLayout.BarMargin),
    ) {
        if (showTools) ToolsSheet(
            onDismiss = { showTools = false },
            browser = browser,
            tab = tab,
            onLibrary = { page -> if (page == 0) showBookmarks = true else showHistory = true },
            onDownloads = { showDownloads = true },
            onSettings = { settingsStart = null; showSettings = true },
            onScanQr = { showQrScan = true },
            onFullscreen = { immersive = true },
            onTabs = { requestTabs() },
            onExtensions = { if (wide) extNav.manage() else showExtSheet = true },
        )
    }

    if (showPageOptions) {
        PageOptionsMenu(
            onDismiss = { showPageOptions = false },
            browser = browser,
            tab = tab,
            onFind = { findOpen = true },
            onScreenshot = { PageActions.screenshot(activity, viewRef[0], tab, browser.downloads) },
            onQr = { showPageQr = true },
            onSecurity = { showPageSecurity = true },
            extNav = ExtNavigation(manage = { showExtSheet = true }, store = extNav.store, details = extNav.details),
        )
    }
    if (showReaderSheet && tab.readerActive) {
        ReaderSheet(
            onDismiss = { showReaderSheet = false },
            browser = browser,
            tab = tab,
            onFind = { findOpen = true },
        )
    }
    if (showPageQr) QrDialog(tab.url) { showPageQr = false }
    if (showPageSecurity) SecurityDialog(tab) { showPageSecurity = false }

    if (immersive && !tab.fullscreen) {
        FilledTonalIconButton(
            onClick = { immersive = false },
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(8.dp).size(48.dp).alpha(0.7f),
        ) { Icon(HripsIcons.Close, "Выйти из полноэкранного режима") }
    }

    NoticeHost(
        Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .imePadding()
            .padding(bottom = if (wide) 96.dp else HripsLayout.BarGap + HripsLayout.BarHeight + 16.dp)
            .offset { IntOffset(0, noticeLift.roundToPx()) },
    )
    }
    }
    }

    browser.contextMenu?.let { info ->
        if (info.tabId == null || (info.tabId == tab.id && info.document == tab.url)) {
            key(info) { ContextMenuSheet(info, browser, imageEngine()) { browser.contextMenu = null } }
        } else {
            LaunchedEffect(info) { if (browser.contextMenu === info) browser.contextMenu = null }
        }
    }

    PromptHost(browser.prompts, tab.session)
    Box(Modifier.fillMaxSize()) { LoginSuggestBar(browser.prompts, tab.session, Modifier.align(Alignment.BottomCenter)) }

    browser.external.pending?.let { ExternalOpenDialog(browser, tab, it) }
    browser.translatePrompt?.let { TranslateDialog(browser, it) }
    browser.permissions.firstFor(tab.session)?.let { PermissionDialog(browser.permissions, it) }
}

@Composable
private fun ExternalOpenDialog(browser: Browser, tab: Tab, r: ExternalRequest) {
    val decline: () -> Unit = { browser.external.dismiss(); if (r.web) tab.load(r.uri) }
    HripsDialog(
        icon = HripsIcons.Open,
        onDismissRequest = decline,
        title = { Text(if (r.appLabel != null) "Открыть в «${r.appLabel}»?" else "Открыть в другом приложении?") },
        text = { Text(r.uri.take(200)) },
        confirmButton = {
            HripsTextButton(onClick = { browser.external.open(r) { fallback -> tab.load(fallback) } }) { Text("Открыть") }
        },
        dismissButton = { HripsTextButton(onClick = decline) { Text(if (r.web) "Остаться в браузере" else "Отмена") } },
    )
}

@Composable
private fun TranslateDialog(browser: Browser, p: TranslatePrompt) {
    HripsDialog(
        icon = HripsIcons.Translate,
        onDismissRequest = { browser.translatePrompt = null },
        title = { Text("Перевести страницу?") },
        text = {
            Text(
                "С языка «${PageActions.languageName(p.from)}» на «${PageActions.languageName(p.to)}». " +
                    "Для этой пары нужно один раз скачать языковые модели (около ${maxOf(1L, p.bytes / 1_048_576L)} МБ). " +
                    "Перевод идёт на устройстве: страница никуда не отправляется.",
            )
        },
        confirmButton = {
            HripsTextButton(onClick = {
                browser.translatePrompt = null
                PageActions.startTranslate(p.tab, p.from, p.to)
            }) { Text("Скачать и перевести") }
        },
        dismissButton = { HripsTextButton(onClick = { browser.translatePrompt = null }) { Text("Отмена") } },
    )
}

@Composable
@androidx.annotation.OptIn(markerClass = [org.mozilla.geckoview.ExperimentalGeckoViewApi::class])
private fun PermissionDialog(permissions: Permissions, req: PermissionRequest) {
    req.contentPermission?.let { permission -> LaunchedEffect(req) { permission.notifyShown() } }
    HripsDialog(
        icon = HripsIcons.Shield,
        onDismissRequest = { permissions.answer(req, false) },
        title = { Text(req.origin) },
        text = {
            Column {
                Text("Сайт хочет ${req.what}.")
                if (req.canRemember) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp).clickable { req.remember = !req.remember },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = req.remember, onCheckedChange = null)
                        Spacer(Modifier.width(12.dp))
                        Text("Запомнить для этого сайта")
                    }
                } else if (req.note != null) {
                    Text(
                        req.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = { HripsTextButton(onClick = { permissions.answer(req, true) }) { Text("Разрешить") } },
        dismissButton = { HripsTextButton(onClick = { permissions.answer(req, false) }) { Text("Запретить") } },
    )
}

fun openAutofillSettings(context: Context) {
    val intents = listOf(
        Intent(Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).setData("package:".toUri()),
        Intent(Settings.ACTION_SETTINGS),
    )
    if (intents.none { runCatching { context.startActivity(it) }.isSuccess }) {
        Notices.show("Откройте: Настройки → Пароли и аккаунты → Автозаполнение")
    }
}

private fun Browser.thumbCandidates(radius: Int): List<Pair<Int, Tab>> {
    val center = currentIndex
    return tabs.indices
        .filter { abs(it - center) <= radius && !tabs[it].isPrivate && !tabs[it].home }
        .sortedBy { abs(it - center) }
        .map { it to tabs[it] }
}

@Composable
private fun TabletFindOverlay(tab: Tab, visible: Boolean, siteColor: () -> Color?, glass: BarGlass?, gap: () -> Int, onClose: () -> Unit) {
    // zIndex снаружи темы: иначе строка окажется под страницей.
    Box(Modifier.fillMaxWidth().height(0.dp).zIndex(1f)) { SiteHeaderTheme(siteColor, glass = glass != null, paint = false) {
        Box(Modifier.fillMaxWidth().wrapContentHeight(align = Alignment.Top, unbounded = true).topGap(gap)) {
            AnimatedVisibility(
                visible = visible,
                enter = fadeIn(tween(HripsMotion.ChromeMs)) + slideInVertically(tween(HripsMotion.ChromeMs)) { -it },
                exit = fadeOut(tween(120)) + slideOutVertically(tween(160)) { -it },
            ) {
                key(tab.id) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                        FindBottomBar(
                            tab, onClose = onClose, glass = glass,
                            height = HeaderBar * LocalDensity.current.fontScale.coerceIn(1f, 1.6f),
                            modifier = Modifier.padding(top = HripsLayout.BarGap).widthIn(max = HripsLayout.FindMaxWidth),
                        )
                    }
                }
            }
        }
    } }
}
