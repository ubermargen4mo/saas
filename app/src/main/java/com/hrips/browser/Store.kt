package com.hrips.browser

import android.content.Context
import android.net.Uri
import android.util.JsonWriter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject

/** [folder]: метка папки на главной, у истории и закладок пустая. */
data class Entry(val url: String, val title: String, val time: Long, val folder: String = "")

fun siteKey(url: String?): String? {
    val parsed = runCatching { url?.let(Uri::parse) }.getOrNull() ?: return null
    val scheme = parsed.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    return parsed.host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotBlank() }
}

fun plainHost(url: String?): String? =
    runCatching { url?.let(Uri::parse)?.host }.getOrNull()?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotBlank() }

class TabSnap(
    val url: String,
    val title: String,
    val state: String?,
    val id: String = java.util.UUID.randomUUID().toString(),
)

class TabRestore(val tabs: List<TabSnap>, val index: Int)

private const val TABS_FILE = "tabs.json"
private const val TAB_SCHEMA_VERSION = 1
private const val MAX_TAB_STATE_FILE_BYTES = 32L * 1024L * 1024L

private fun readTabRootFile(file: java.io.File): JSONObject? = runCatching {
    if (!file.isFile || file.length() !in 1L..MAX_TAB_STATE_FILE_BYTES) return@runCatching null
    JSONObject(file.readText(Charsets.UTF_8))
}.getOrNull()

private fun readBestTabRoot(dir: java.io.File): JSONObject? {
    fun valid(name: String) = readTabRootFile(java.io.File(dir, name))?.takeIf {
        it.optInt("schema", 0) in 1..TAB_SCHEMA_VERSION && it.optJSONArray("tabs") != null
    }
    // .bak создаётся только из предыдущего основного файла, и обычно весит почти столько же.
    // Не читаем и не разбираем его на каждом холодном старте. Незавершённую .tmp проверяем отдельно.
    val main = valid(TABS_FILE)
    val tmp = valid("$TABS_FILE.tmp")
    if (main == null) return tmp ?: valid("$TABS_FILE.bak")
    return if (tmp != null && tmp.optLong("savedAt") > main.optLong("savedAt")) tmp else main
}

internal object TabRootPrefetch {
    private var task: java.util.concurrent.FutureTask<JSONObject?>? = null

    @Synchronized
    fun start(dir: java.io.File) {
        if (task != null) return
        val t = java.util.concurrent.FutureTask<JSONObject?> { readBestTabRoot(dir) }
        task = t
        Thread(t, "hrips-tabs-prefetch").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }.start()
    }

    @Synchronized
    fun take(): java.util.concurrent.FutureTask<JSONObject?>? = task.also { task = null }
}

const val PUSH_VIA_GOOGLE = 0
const val PUSH_VIA_APP = 1

const val TABS_STYLE_STRIP = 0
const val TABS_STYLE_INLINE = 1
const val TABS_STYLE_CLASSIC = 2
const val TABS_BELOW = 0
const val TABS_ABOVE = 1
const val TABS_LEFT = 2
const val TABS_ALWAYS = 0
const val TABS_MORE_THAN_TWO = 1
const val TABS_NEVER = 2

const val THEME_AUTO = 0

const val THEME_MODE_SYSTEM = 0
const val THEME_MODE_LIGHT = 1
const val THEME_MODE_DARK = 2

class Store(context: Context) {
    private val prefs = context.getSharedPreferences("hrips", Context.MODE_PRIVATE)

    private fun put(key: String, value: Boolean) = prefs.edit { putBoolean(key, value) }
    private fun put(key: String, value: Int) = prefs.edit { putInt(key, value) }
    private fun put(key: String, value: Long) = prefs.edit { putLong(key, value) }
    private fun put(key: String, value: String) = prefs.edit { putString(key, value) }
    private fun removePref(key: String) = prefs.edit { remove(key) }
    private fun putStrings(key: String, list: List<String>) = put(key, JSONArray(list.toList()).toString())
    private fun readStrings(key: String): List<String> = runCatching {
        val arr = JSONArray(prefs.getString(key, "[]"))
        List(arr.length()) { arr.getString(it) }
    }.getOrDefault(emptyList())

    // Закладки и плитки лежат отдельно от настроек: SharedPreferences переписывает файл целиком,
    // а из старого файла также один раз переносится история в SQLite.
    private val listPrefs = context.getSharedPreferences("hrips_lists", Context.MODE_PRIVATE)
    private val tabsFile = java.io.File(context.filesDir, TABS_FILE)
    private val tabsTmpFile = java.io.File(context.filesDir, "$TABS_FILE.tmp")
    private val tabsBackupFile = java.io.File(context.filesDir, "$TABS_FILE.bak")
    private val io: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "hrips-store").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }
    private class TabSaveJob(val build: () -> List<TabSnap>, val index: Int)
    private val pendingTabSave = AtomicReference<TabSaveJob?>(null)
    private val tabSaveWorkerRunning = AtomicBoolean(false)
    private val entrySaveLock = Any()
    private val pendingEntrySaves = LinkedHashMap<String, List<Entry>>()
    private val entrySaveWorkerRunning = AtomicBoolean(false)

    val desktopSites = mutableStateListOf<String>().apply { addAll(readStrings("desktopSites")) }

    fun isDesktopSite(host: String?) = host != null && host in desktopSites

    fun setDesktopSite(host: String, on: Boolean) {
        if (on) { if (host !in desktopSites) desktopSites.add(0, host) } else desktopSites.remove(host)
        putStrings("desktopSites", desktopSites)
    }

    fun clearDesktopSites() {
        desktopSites.clear()
        removePref("desktopSites")
    }

    val bookmarks = mutableStateListOf<Entry>()
    internal val history = HistoryDatabase(context, listPrefs, prefs) { load("history", listPrefs.getString("history", null) ?: prefs.getString("history", "[]")) }
    val speedDial = mutableStateListOf<Entry>()

    /** Названия папок на главной по их меткам, см. [DialItem]. */
    internal val dialFolders = androidx.compose.runtime.mutableStateMapOf<String, String>()
    val searches = mutableStateListOf<String>()

    var suggestionsOn by mutableStateOf(prefs.getBoolean("suggest", true))
        private set

    internal var glass by mutableStateOf(
        GlassStyle(
            enabled = prefs.getBoolean("bar_glass", false),
            // New keys in 1.0.4: the refracting glass starts from its own defaults, not the old frosted ones.
            transparency = prefs.getInt("bar_clear2", GlassStyle().transparency),
            blurDp = prefs.getInt("bar_blur2", GlassStyle().blurDp),
            shine = prefs.getBoolean("bar_shine", true),
            tabsFirst = prefs.getBoolean("bar_tabs_first", false),
            keepExpanded = prefs.getBoolean("bar_keep_expanded", false),
            refraction = prefs.getInt("bar_refraction", GlassStyle().refraction),
            dispersion = prefs.getInt("bar_dispersion", GlassStyle().dispersion),
            panels = prefs.getBoolean("bar_panels", false),
        ).normalized().also { PanelGlass.on = it.glassPanels },
    )
        private set

    internal fun updateGlass(style: GlassStyle) {
        val value = style.normalized()
        if (glass == value) return
        glass = value
        PanelGlass.on = value.glassPanels
        prefs.edit {
            putBoolean("bar_glass", value.enabled)
            putInt("bar_clear2", value.transparency)
            putInt("bar_blur2", value.blurDp)
            putInt("bar_refraction", value.refraction)
            putInt("bar_dispersion", value.dispersion)
            putBoolean("bar_panels", value.panels)
            putBoolean("bar_shine", value.shine)
            putBoolean("bar_tabs_first", value.tabsFirst)
            putBoolean("bar_keep_expanded", value.keepExpanded)
        }
    }

    var themeSeed by mutableIntStateOf(prefs.getInt("theme_seed", THEME_AUTO))
        private set

    fun updateThemeSeed(argb: Int) {
        if (argb == themeSeed) return
        themeSeed = argb
        put("theme_seed", argb)
    }

    var themeMode by mutableIntStateOf(prefs.getInt("theme_mode", THEME_MODE_SYSTEM))
        private set

    fun updateThemeMode(mode: Int) {
        if (mode == themeMode) return
        themeMode = mode
        put("theme_mode", mode)
    }

    var keepPageInBackground by mutableStateOf(prefs.getBoolean("keep_page_bg", true))
        private set

    fun updateKeepPageInBackground(on: Boolean) {
        keepPageInBackground = on
        put("keep_page_bg", on)
    }

    /** Сколько минут после сворачивания страница держится в памяти с высоким приоритетом; 0 = пока системе хватает памяти. */
    var keepAliveMinutes by mutableIntStateOf(prefs.getInt("keep_page_minutes", 60))
        private set

    fun updateKeepAliveMinutes(minutes: Int) {
        keepAliveMinutes = minutes
        put("keep_page_minutes", minutes)
    }

    var suspendTabsOnMemoryPressure by mutableStateOf(prefs.getBoolean("suspend_tabs_pressure", false))
        private set

    fun updateSuspendTabsOnMemoryPressure(on: Boolean) {
        suspendTabsOnMemoryPressure = on
        put("suspend_tabs_pressure", on)
    }

    fun updateSuggestions(on: Boolean) {
        suggestionsOn = on
        put("suggest", on)
    }

    fun addSearch(q: String) {
        val t = q.trim()
        if (t.isEmpty()) return
        searches.removeAll { it.equals(t, ignoreCase = true) }
        searches.add(0, t)
        while (searches.size > 50) searches.removeAt(searches.lastIndex)
        putStrings("searches", searches)
    }

    fun removeSearch(text: String) {
        if (!searches.removeAll { it.equals(text, ignoreCase = true) }) return
        if (searches.isEmpty()) removePref("searches")
        else putStrings("searches", searches)
    }

    fun clearSearches() {
        searches.clear()
        removePref("searches")
    }

    var firstRunDone by mutableStateOf(prefs.getBoolean("firstrun", false))
        private set

    fun finishFirstRun() {
        firstRunDone = true
        put("firstrun", true)
    }

    var pipEnabled by mutableStateOf(prefs.getBoolean("pip", true))
        private set

    fun updatePip(on: Boolean) {
        pipEnabled = on
        put("pip", on)
    }

    var mediaControls by mutableStateOf(prefs.getBoolean("mediactl", true))
        private set

    fun updateMediaControls(on: Boolean) {
        mediaControls = on
        put("mediactl", on)
    }

    var askBeforeDownload by mutableStateOf(prefs.getBoolean("dlask", true))
        private set

    fun updateAskBeforeDownload(on: Boolean) {
        askBeforeDownload = on
        put("dlask", on)
    }

    var dlTree by mutableStateOf(prefs.getString("dl_tree", null))
        private set

    fun updateDlTree(uri: String?) {
        dlTree = uri
        prefs.edit { if (uri == null) remove("dl_tree") else putString("dl_tree", uri) }
    }

    var tabsStyle by mutableIntStateOf(prefs.getInt("tabs_style", TABS_STYLE_STRIP).coerceIn(TABS_STYLE_STRIP, TABS_STYLE_CLASSIC))
        private set

    fun updateTabsStyle(v: Int) {
        tabsStyle = v
        tabsOverride = null
        put("tabs_style", v)
    }

    var tabsPos by mutableIntStateOf(prefs.getInt("tabs_pos", TABS_BELOW).coerceIn(TABS_BELOW, TABS_LEFT))
        private set

    var tabsShow by mutableIntStateOf(prefs.getInt("tabs_show", TABS_MORE_THAN_TWO).coerceIn(TABS_ALWAYS, TABS_NEVER))
        private set

    var tabsOverride by mutableStateOf<Boolean?>(null)
        private set

    // Сетка ярлыков главной, отдельно для узкого окна (телефон) и широкого (планшет).
    var dialPhoneCols by mutableIntStateOf(dialColsOrDefault(prefs.getInt("dial_phone_cols", DIAL_PHONE_DEFAULT_COLS), tablet = false))
        private set
    var dialPhoneSize by mutableIntStateOf(prefs.getInt("dial_phone_size", DIAL_MEDIUM).coerceIn(DIAL_SMALL, DIAL_LARGE))
        private set
    var dialTabletCols by mutableIntStateOf(dialColsOrDefault(prefs.getInt("dial_tablet_cols", DIAL_AUTO), tablet = true))
        private set
    var dialTabletSize by mutableIntStateOf(prefs.getInt("dial_tablet_size", DIAL_MEDIUM).coerceIn(DIAL_SMALL, DIAL_LARGE))
        private set

    fun updateDialCols(tablet: Boolean, cols: Int) {
        val v = dialColsOrDefault(cols, tablet)
        if (tablet) dialTabletCols = v else dialPhoneCols = v
        put(if (tablet) "dial_tablet_cols" else "dial_phone_cols", v)
    }

    fun updateDialSize(tablet: Boolean, size: Int) {
        val v = size.coerceIn(DIAL_SMALL, DIAL_LARGE)
        if (tablet) dialTabletSize = v else dialPhoneSize = v
        put(if (tablet) "dial_tablet_size" else "dial_phone_size", v)
    }

    fun updateTabsPos(v: Int) {
        tabsPos = v
        put("tabs_pos", v)
    }

    fun updateTabsShow(v: Int) {
        tabsShow = v
        tabsOverride = null
        put("tabs_show", v)
    }

    fun overrideTabs(visible: Boolean?) {
        tabsOverride = visible
    }

    var allowPrivateShots by mutableStateOf(prefs.getBoolean("pshots", false))
        private set

    fun updatePrivateShots(on: Boolean) {
        allowPrivateShots = on
        put("pshots", on)
    }

    var trackingProtection by mutableStateOf(prefs.getBoolean("tp", true))
        private set

    fun updateTracking(on: Boolean) {
        trackingProtection = on
        put("tp", on)
    }

    /** Строгая защита: действует только при включённой защите от трекеров (см. [applyTrackingProtection]). */
    var strictProtection by mutableStateOf(prefs.getBoolean("tp_strict", false))
        private set

    fun updateStrictProtection(on: Boolean) {
        strictProtection = on
        put("tp_strict", on)
    }

    /** Удалять данные при выходе через «Выйти» в меню. Что именно удалять, задаёт [clearOnExitMask] (биты [ExitClear]). */
    var clearOnExit by mutableStateOf(prefs.getBoolean("exit_clear", false))
        private set
    var clearOnExitMask by mutableIntStateOf(prefs.getInt("exit_clear_mask", ExitClear.DEFAULT))
        private set

    fun updateClearOnExit(on: Boolean) {
        clearOnExit = on
        put("exit_clear", on)
    }

    fun updateClearOnExitMask(mask: Int) {
        clearOnExitMask = ExitClear.sanitize(mask)
        put("exit_clear_mask", clearOnExitMask)
    }

    /** Очистка при выходе, которая началась, но не успела закончиться (процесс убили или он упал). 0, если такой нет. */
    val pendingExitClear: Int get() = prefs.getInt("exit_clear_pending", 0)

    // commit, а не apply: отметка должна лечь на диск до того, как процесс завершится.
    @android.annotation.SuppressLint("ApplySharedPref")
    fun markExitClearPending(mask: Int) {
        prefs.edit(commit = true) { putInt("exit_clear_pending", mask) }
    }

    @android.annotation.SuppressLint("ApplySharedPref")
    fun finishExitClear() {
        prefs.edit(commit = true) { remove("exit_clear_pending") }
    }

    /** Главный выключатель уведомлений сайтов: выключен — сайты не спрашивают разрешение, уведомления и push не показываются. */
    var siteNotifications by mutableStateOf(prefs.getBoolean("site_notifications", true))
        private set

    fun updateSiteNotifications(on: Boolean) {
        siteNotifications = on
        put("site_notifications", on)
    }

    /** Веб-push. По умолчанию включён: доставка через Google (FCM), если на телефоне есть сервисы Google. */
    var webPush by mutableStateOf(prefs.getBoolean("webpush", true))
        private set

    /** Через что доставлять push: [PUSH_VIA_GOOGLE] (встроенный FCM) или [PUSH_VIA_APP] (приложение UnifiedPush, например ntfy). */
    var pushVia by mutableIntStateOf(prefs.getInt("push_via", PUSH_VIA_GOOGLE))
        private set

    fun updatePushVia(mode: Int) {
        pushVia = mode
        put("push_via", mode)
    }

    fun updateWebPush(on: Boolean) {
        webPush = on
        put("webpush", on)
    }

    val toolbarPins = mutableStateListOf<String>().apply {
        addAll(prefs.getString("toolbar_pins", "").orEmpty().split(',').filter { it.isNotBlank() })
    }

    fun toggleToolbarPin(id: String) {
        if (!toolbarPins.remove(id)) toolbarPins.add(id)
        put("toolbar_pins", toolbarPins.joinToString(","))
    }

    /** Расширения, чьи значки вынесены на панель планшета. */
    val extPins = mutableStateListOf<String>().apply { addAll(readStrings("ext_pins")) }

    fun toggleExtPin(id: String) {
        if (!extPins.remove(id)) extPins.add(id)
        putStrings("ext_pins", extPins)
    }

    var extDeveloperMode by mutableStateOf(prefs.getBoolean("ext_developer", false))
        private set

    fun updateExtDeveloperMode(on: Boolean) {
        extDeveloperMode = on
        put("ext_developer", on)
    }

    var extUsbDebug by mutableStateOf(prefs.getBoolean("ext_usb_debug", false))
        private set

    fun updateExtUsbDebug(on: Boolean) {
        extUsbDebug = on
        put("ext_usb_debug", on)
    }

    var extUpdatedAt: Long = prefs.getLong("ext_updated_at", 0L)
        private set

    fun markExtUpdated(now: Long) {
        extUpdatedAt = now
        put("ext_updated_at", now)
    }

    fun extSource(id: String): ExtSource? =
        prefs.getString("ext_source_$id", null)?.let { ExtSource(it.drop(1), it.startsWith("d")) }

    fun setExtSource(id: String, source: ExtSource?) {
        if (source == null) removePref("ext_source_$id") else put("ext_source_$id", (if (source.tree) "d" else "f") + source.uri)
    }

    fun forgetExt(id: String) {
        if (id in extPins) toggleExtPin(id)
        setExtSource(id, null)
    }

    var autoUpdate by mutableStateOf(prefs.getBoolean("auto_update", true))
        private set

    fun updateAutoUpdate(on: Boolean) {
        autoUpdate = on
        put("auto_update", on)
    }

    var logging by mutableStateOf(prefs.getBoolean("logging", false))
        private set

    fun updateLogging(on: Boolean) {
        logging = on
        put("logging", on)
    }

    val startupFailures: Int = prefs.getInt("startup_failures", 0)

    fun markStartupBegin() {
        // SharedPreferences меняет значение в памяти немедленно, запись не тормозит первый кадр.
        put("startup_failures", startupFailures + 1)
    }

    fun markStartupStable() {
        put("startup_failures", 0)
    }

    var lastUpdateCheck: Long = prefs.getLong("last_update_check", 0L)
        private set

    fun markUpdateChecked() {
        lastUpdateCheck = System.currentTimeMillis()
        put("last_update_check", lastUpdateCheck)
    }

    var gpc by mutableStateOf(prefs.getBoolean("gpc", true))
        private set

    fun updateGpc(on: Boolean) {
        gpc = on
        put("gpc", on)
    }

    var openInApps by mutableIntStateOf(prefs.getInt("open_in_apps", ExternalLinks.MODE_ASK))
        private set

    fun updateOpenInApps(mode: Int) {
        openInApps = mode
        put("open_in_apps", mode)
    }

    var stripTrackingParams by mutableStateOf(prefs.getBoolean("strip_tracking_params", true))
        private set

    fun updateStripTrackingParams(on: Boolean) {
        stripTrackingParams = on
        put("strip_tracking_params", on)
    }

    var httpsMode by mutableIntStateOf(prefs.getInt("https", PrivacyEngine.HTTPS_OFF))
        private set

    fun updateHttpsMode(mode: Int) {
        httpsMode = mode
        put("https", mode)
    }

    var dohMode by mutableIntStateOf(prefs.getInt("doh", PrivacyEngine.DOH_OFF))
        private set
    var dohProvider by mutableStateOf(prefs.getString("doh_provider", "cloudflare") ?: "cloudflare")
        private set
    var dohCustom by mutableStateOf(prefs.getString("doh_custom", "") ?: "")
        private set

    fun updateDohMode(mode: Int) {
        dohMode = mode
        put("doh", mode)
    }

    fun updateDohProvider(id: String) {
        dohProvider = id
        put("doh_provider", id)
    }

    fun updateDohCustom(uri: String) {
        dohCustom = uri
        put("doh_custom", uri)
    }

    fun dohUri(): String? =
        if (dohProvider == PrivacyEngine.CUSTOM) dohCustom.takeIf { PrivacyEngine.isValidDoh(it) }
        else PrivacyEngine.dohProviders.firstOrNull { it.id == dohProvider }?.uri

    var pageImages by mutableStateOf(prefs.getBoolean("page_images", true))
        private set

    var tabsView by mutableIntStateOf(prefs.getInt("tabs_view", 1).coerceIn(0, 2))
        private set

    fun updateTabsView(v: Int) {
        tabsView = v.coerceIn(0, 2)
        put("tabs_view", tabsView)
    }

    class TabGroup(val id: String, name: String, icon: Int) {
        var name by mutableStateOf(name)
        var icon by mutableIntStateOf(icon)
    }

    var personalName by mutableStateOf(prefs.getString("tab_group_personal_name", null) ?: "Личные")
        private set
    var personalIcon by mutableIntStateOf(prefs.getInt("tab_group_personal_icon", 6))
        private set
    val tabGroups = mutableStateListOf<TabGroup>().also { list ->
        runCatching {
            val arr = JSONArray(prefs.getString("tab_groups", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(TabGroup(o.getString("id"), o.getString("name"), o.optInt("icon", 1)))
            }
        }
    }
    val tabGroupOf = androidx.compose.runtime.mutableStateMapOf<String, String>().also { map ->
        runCatching {
            val o = JSONObject(prefs.getString("tab_group_of", "{}") ?: "{}")
            o.keys().forEach { k -> map[k] = o.getString(k) }
        }
    }
    var activeTabGroup by mutableStateOf("")

    private fun saveGroups() {
        val arr = JSONArray()
        tabGroups.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("icon", it.icon)) }
        val of = JSONObject()
        tabGroupOf.forEach { (k, v) -> of.put(k, v) }
        prefs.edit {
            putString("tab_groups", arr.toString())
            putString("tab_group_of", of.toString())
            putString("tab_group_personal_name", personalName)
            putInt("tab_group_personal_icon", personalIcon)
        }
    }

    val pinnedTabs = mutableStateListOf<String>().apply { addAll(readStrings("tabs_pinned")) }

    fun isPinned(tabId: String): Boolean = tabId in pinnedTabs

    fun setPinned(tabId: String, on: Boolean) {
        if (on) {
            if (tabId !in pinnedTabs) pinnedTabs.add(tabId)
        } else {
            pinnedTabs.remove(tabId)
        }
        putStrings("tabs_pinned", pinnedTabs)
    }

    fun groupOf(tabId: String): String = tabGroupOf[tabId]?.takeIf { id -> tabGroups.any { it.id == id } } ?: ""

    fun assignTab(tabId: String, group: String) {
        if (group.isEmpty()) tabGroupOf.remove(tabId) else tabGroupOf[tabId] = group
        saveGroups()
    }

    fun addTabGroup(name: String, icon: Int): TabGroup {
        val g = TabGroup(java.util.UUID.randomUUID().toString(), name.trim().ifEmpty { "Группа" }, icon)
        tabGroups.add(g)
        saveGroups()
        return g
    }

    fun editTabGroup(id: String, name: String, icon: Int) {
        val n = name.trim()
        if (id.isEmpty()) {
            if (n.isNotEmpty()) personalName = n
            personalIcon = icon
        } else tabGroups.firstOrNull { it.id == id }?.let { if (n.isNotEmpty()) it.name = n; it.icon = icon }
        saveGroups()
    }

    fun deleteTabGroup(id: String) {
        if (id.isEmpty()) return
        tabGroups.removeAll { it.id == id }
        tabGroupOf.entries.removeAll { it.value == id }
        if (activeTabGroup == id) activeTabGroup = ""
        saveGroups()
    }

    fun updatePageImages(on: Boolean) {
        pageImages = on
        PageImages.enabled = on
        put("page_images", on)
    }

    init {
        PageImages.enabled = pageImages
        SearchEngines.all = enginesFromJson(prefs.getString("engines", null))
        val chosen = prefs.getString("engine", null)
        // Выбранный до обновления поиск мог выйти из начального списка: он остаётся, пока его не удалят.
        if (!prefs.contains("engines")) chosen?.let(SearchEngines::ready)?.let(::addEngine)
        SearchEngines.current = chosen?.let(SearchEngines::byId) ?: SearchEngines.all[0]
        searches.addAll(readStrings("searches"))
        migrateLists()
        bookmarks.addAll(load("bookmarks"))
        if (listPrefs.contains("dial")) {
            speedDial.addAll(load("dial"))
            runCatching {
                val names = JSONObject(listPrefs.getString("dial_folders", null) ?: "{}")
                names.keys().forEach { dialFolders[it] = names.getString(it) }
            }
        } else {
            speedDial.addAll(
                listOf(
                    Entry("https://ya.ru", "Яндекс", 0),
                    Entry("https://www.youtube.com", "YouTube", 0),
                    Entry("https://github.com", "GitHub", 0),
                )
            )
            save("dial", speedDial)
        }
    }

    private fun migrateLists() {
        val keys = listOf("bookmarks", "dial").filter { prefs.contains(it) }
        if (keys.isEmpty()) return
        val toLists = listPrefs.edit()
        keys.forEach { k -> if (!listPrefs.contains(k)) toLists.putString(k, prefs.getString(k, "[]")) }
        if (!toLists.commit()) return
        prefs.edit { keys.forEach { remove(it) } }
    }

    private fun load(key: String, json: String? = listPrefs.getString(key, "[]")): List<Entry> = runCatching {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull {
            runCatching {
                val o = arr.getJSONObject(it)
                val url = o.optString("u").trim().takeIf { it.isNotBlank() } ?: return@runCatching null
                Entry(url, o.optString("t"), o.optLong("d"), o.optString("f"))
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    private fun save(key: String, list: List<Entry>) {
        synchronized(entrySaveLock) { pendingEntrySaves[key] = list.toList() }
        if (entrySaveWorkerRunning.compareAndSet(false, true)) {
            io.execute { drainEntrySaves() }
        }
    }

    private fun drainEntrySaves() {
        try {
            while (true) {
                val batch = synchronized(entrySaveLock) {
                    if (pendingEntrySaves.isEmpty()) null
                    else pendingEntrySaves.toMap().also { pendingEntrySaves.clear() }
                } ?: break
                listPrefs.edit {
                    batch.forEach { (key, safe) ->
                        val arr = JSONArray()
                        safe.forEach { arr.put(JSONObject().put("u", it.url).put("t", it.title).put("d", it.time).apply { if (it.folder.isNotEmpty()) put("f", it.folder) }) }
                        putString(key, arr.toString())
                    }
                }
            }
        } catch (e: Exception) {
            AppLog.w("Store", "не удалось сохранить списки", e)
        } finally {
            entrySaveWorkerRunning.set(false)
            synchronized(entrySaveLock) {
                if (pendingEntrySaves.isNotEmpty() && entrySaveWorkerRunning.compareAndSet(false, true)) {
                    io.execute { drainEntrySaves() }
                }
            }
        }
    }

    fun setSearchEngine(e: SearchEngine) {
        SearchEngines.current = e
        put("engine", e.id)
    }

    private fun saveEngines(list: List<SearchEngine>) {
        SearchEngines.all = list
        put("engines", enginesToJson(list))
    }

    /** Новый поиск встаёт в конец списка, выбор основного не меняется. */
    fun addEngine(e: SearchEngine) {
        if (SearchEngines.byId(e.id) == null) saveEngines(SearchEngines.all + e)
    }

    fun addEngine(name: String, template: String): SearchEngine =
        customEngine("custom:" + java.util.UUID.randomUUID(), name, template).also(::addEngine)

    fun editEngine(old: SearchEngine, name: String, template: String) {
        val fresh = customEngine(old.id, name, template)
        saveEngines(SearchEngines.all.map { if (it.id == old.id) fresh else it })
        if (SearchEngines.current.id == old.id) SearchEngines.current = fresh
    }

    /** Возвращает отмену или null, если источник последний: искать было бы нечем. */
    fun removeEngine(e: SearchEngine): (() -> Unit)? {
        val list = SearchEngines.all
        val index = list.indexOfFirst { it.id == e.id }
        if (index < 0 || list.size < 2) return null
        val wasCurrent = SearchEngines.current.id == e.id
        saveEngines(list.filterIndexed { i, _ -> i != index })
        if (wasCurrent) setSearchEngine(SearchEngines.all[0])
        return {
            if (SearchEngines.byId(e.id) == null) {
                saveEngines(SearchEngines.all.toMutableList().apply { add(index.coerceAtMost(size), e) })
                if (wasCurrent) setSearchEngine(e)
            }
        }
    }

    fun isBookmarked(url: String) = bookmarks.any { it.url == url }

    fun toggleBookmark(url: String, title: String) {
        if (url.isBlank() || url.startsWith("about:", ignoreCase = true)) return
        val i = bookmarks.indexOfFirst { it.url == url }
        if (i >= 0) bookmarks.removeAt(i) else bookmarks.add(0, Entry(url, title, System.currentTimeMillis()))
        save("bookmarks", bookmarks)
    }

    fun importBookmarks(entries: List<Entry>): Int {
        val known = bookmarks.mapTo(HashSet()) { it.url }
        val fresh = entries.filter { known.add(it.url) }
        if (fresh.isEmpty()) return 0
        bookmarks.addAll(fresh)
        save("bookmarks", bookmarks)
        return fresh.size
    }

    fun removeBookmark(e: Entry) {
        bookmarks.remove(e)
        save("bookmarks", bookmarks)
    }

    /** Возвращает удалённую закладку на прежнее место. */
    fun restoreBookmark(e: Entry, index: Int) {
        if (isBookmarked(e.url)) return
        bookmarks.add(index.coerceIn(0, bookmarks.size), e)
        save("bookmarks", bookmarks)
    }

    fun addHistory(url: String, title: String) {
        if (siteKey(url) != null) history.add(Entry(url, title, System.currentTimeMillis()))
    }

    fun clearHistory(onDone: ((Boolean) -> Unit)? = null) = history.clear(onDone)

    fun addDial(url: String, title: String) {
        speedDial.add(Entry(url, title, System.currentTimeMillis()))
        save("dial", speedDial)
    }

    fun removeDial(e: Entry) {
        if (e in speedDial) setDial(tidyDial(speedDial - e))
    }

    /** Меняет список целиком одним снимком: главная не видит промежуточных состояний. */
    private fun setDial(list: List<Entry>, persist: Boolean = true) {
        if (list == speedDial.toList()) return
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            speedDial.clear()
            speedDial.addAll(list)
        }
        if (persist) saveDial()
    }

    internal fun mergeDial(item: DialItem.Site, target: DialItem) {
        setDial(mergeDial(speedDial.toList(), item.key, target.key, java.util.UUID.randomUUID().toString()))
    }

    internal fun takeFromFolder(e: Entry) = setDial(takeFromFolder(speedDial.toList(), e))

    internal fun renameDialFolder(id: String, name: String) {
        dialFolders[id] = name
        saveDialFolders()
    }

    internal fun ungroupDial(id: String) = setDial(speedDial.map { if (it.folder == id) it.copy(folder = "") else it })

    internal fun removeDialFolder(id: String) = setDial(speedDial.filter { it.folder != id })

    private fun saveDialFolders() {
        val used = speedDial.mapTo(HashSet()) { it.folder }
        dialFolders.keys.toList().forEach { if (it !in used) dialFolders.remove(it) }
        listPrefs.edit { putString("dial_folders", JSONObject(dialFolders.toMap()).toString()) }
    }

    fun updateDial(old: Entry, url: String, title: String) {
        val i = speedDial.indexOf(old)
        if (i < 0) return
        speedDial[i] = old.copy(url = url, title = title)
        save("dial", speedDial)
    }

    /** Порядок во время перетаскивания. На диск он попадает в [saveDial], когда палец отпущен. */
    internal fun moveDial(key: String, target: String, after: Boolean) =
        setDial(moveDialItem(speedDial.toList(), key, target, after), persist = false)

    fun saveDial() {
        save("dial", speedDial)
        if (dialFolders.isNotEmpty()) saveDialFolders()
    }

    @Volatile
    private var tabSavesBlocked = false

    /**
     * Удаляет сохранённые вкладки и запрещает новые сохранения до конца жизни процесса: иначе onStop
     * при выходе успел бы записать вкладки заново. Удаление идёт в той же очереди, что и запись, то есть после неё.
     */
    fun deleteSavedTabs() {
        tabSavesBlocked = true
        TabRootPrefetch.take()?.cancel(true)
        pendingTabSave.set(null)
        io.execute {
            listOf(tabsFile, tabsTmpFile, tabsBackupFile).forEach { runCatching { it.delete() } }
        }
        prefs.edit { remove("tabs"); remove("tabIndex") }
    }

    /** Удаляет сохранённые вкладки сразу, в этом потоке (при запуске, до чтения вкладок). Дальше вкладки сохраняются как обычно. */
    fun deleteSavedTabsKeepSaving() {
        TabRootPrefetch.take()?.cancel(true)
        pendingTabSave.set(null)
        listOf(tabsFile, tabsTmpFile, tabsBackupFile).forEach { runCatching { it.delete() } }
        prefs.edit { remove("tabs"); remove("tabIndex") }
    }

    /**
     * Дожидается, пока все отложенные записи (вкладки, история, настройки) лягут на диск. Блокирует поток,
     * поэтому вызывать только вне главного. Пустой commit ждёт и все ранее поставленные apply этого файла.
     */
    @android.annotation.SuppressLint("ApplySharedPref")
    fun flushToDiskBlocking() {
        history.flushBlocking()
        runCatching { io.submit {}.get(10, java.util.concurrent.TimeUnit.SECONDS) }
        prefs.edit(commit = true) { }
        listPrefs.edit(commit = true) { }
    }

    fun saveTabSnapsDeferred(build: () -> List<TabSnap>, index: Int) {
        if (tabSavesBlocked) return
        // Запись делает предзагруженный при старте снимок устаревшим, даже если тогда файла ещё не было.
        TabRootPrefetch.take()?.cancel(true)
        pendingTabSave.set(TabSaveJob(build, index))
        if (tabSaveWorkerRunning.compareAndSet(false, true)) {
            io.execute { drainTabSaves() }
        }
    }

    private fun drainTabSaves() {
        try {
            while (true) {
                val job = pendingTabSave.getAndSet(null) ?: return
                writeTabSnaps(job.build(), job.index)
            }
        } finally {
            tabSaveWorkerRunning.set(false)
            if (pendingTabSave.get() != null && tabSaveWorkerRunning.compareAndSet(false, true)) {
                io.execute { drainTabSaves() }
            }
        }
    }

    // Только io. Слабая ссылка не удерживает закрытые страницы в памяти.
    private var previousWrite: java.lang.ref.WeakReference<List<TabSnap>>? = null
    private var previousIndex = -1

    private fun writeTabSnaps(list: List<TabSnap>, index: Int) {
        runCatching {
            val prev = previousWrite?.get()
            if (prev != null && index == previousIndex && prev.size == list.size &&
                list.indices.all { i ->
                    val a = prev[i]; val b = list[i]
                    a.id == b.id && a.url == b.url && a.title == b.title && a.state == b.state
                } && tabsFile.isFile
            ) return
            val states = fitTabStates(list, index, MAX_TAB_STATE_FILE_BYTES)
            FileOutputStream(tabsTmpFile).use { out ->
                val w = JsonWriter(out.bufferedWriter(Charsets.UTF_8))
                w.beginObject()
                w.name("schema").value(TAB_SCHEMA_VERSION.toLong())
                w.name("savedAt").value(System.currentTimeMillis())
                w.name("index").value(index.toLong())
                w.name("tabs").beginArray()
                list.forEachIndexed { i, t ->
                    w.beginObject()
                    w.name("u").value(t.url)
                    w.name("t").value(t.title.take(200))
                    states[i]?.let { w.name("s").value(it) }
                    w.name("id").value(t.id)
                    w.endObject()
                }
                w.endArray()
                w.endObject()
                w.flush()
                out.fd.sync()
            }
            if (tabsTmpFile.length() > MAX_TAB_STATE_FILE_BYTES) {
                tabsTmpFile.delete()
                error("Даже без состояния страниц список вкладок превышает лимит файла")
            }
            if (tabsFile.exists()) Files.move(tabsFile.toPath(), tabsBackupFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
            Files.move(tabsTmpFile.toPath(), tabsFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
            previousWrite = java.lang.ref.WeakReference(list)
            previousIndex = index
        }.onFailure { AppLog.w("Store", "не удалось сохранить вкладки", it) }
    }

    private val filesDir = context.filesDir

    private fun loadBestTabRoot(): JSONObject? {
        TabRootPrefetch.take()?.let { task ->
            try {
                return task.get() // null означает, что файлов не было: второй проход на UI не нужен.
            } catch (_: Exception) {
                // Не удалось получить результат потока — попробуем локально.
            }
        }
        return readBestTabRoot(filesDir)
    }

    private fun parseTabs(root: JSONObject): List<TabSnap> {
        val arr = root.optJSONArray("tabs") ?: throw IllegalStateException("missing tabs")
        val seen = HashSet<String>()
        return (0 until arr.length()).mapNotNull {
            runCatching {
                val o = arr.getJSONObject(it)
                val url = o.optString("u")
                val title = o.optString("t").take(200)
                // Один id — один ключ Compose. Повтор в старом файле не должен ломать переключатель вкладок.
                val id = o.optString("id").takeIf { it.isNotBlank() && seen.add(it) }
                    ?: java.util.UUID.randomUUID().toString().also { seen.add(it) }
                val state = if (o.has("s") && !o.isNull("s")) o.optString("s").takeIf { it.isNotBlank() } else null
                TabSnap(url, title, state, id)
            }.getOrNull()
        }
    }

    fun loadTabRestore(): TabRestore {
        runCatching {
            val root = loadBestTabRoot()
            if (root != null) {
                return TabRestore(parseTabs(root), root.optInt("index", 0))
            }
        }
        val (urls, index) = loadTabs()
        return TabRestore(urls.map { TabSnap(it, "", null) }, index)
    }

    fun loadTabs(): Pair<List<String>, Int> = try {
        val arr = JSONArray(prefs.getString("tabs", "[]"))
        (0 until arr.length()).map { arr.getString(it) } to prefs.getInt("tabIndex", 0)
    } catch (e: Exception) {
        emptyList<String>() to 0
    }

}
