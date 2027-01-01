@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.Alignment
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.Arrangement
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

private class PageGroup(val title: String, val tone: Int, val pages: List<SettingsPage>)

private val groups = listOf(
    PageGroup("Браузер", 3, listOf(SettingsPage.SEARCH, SettingsPage.HOME, SettingsPage.DOWNLOADS)),
    PageGroup("Защита и сайты", 2, listOf(SettingsPage.PRIVACY, SettingsPage.PASSWORDS, SettingsPage.SITES)),
    PageGroup("Приложение", 1, listOf(SettingsPage.PERFORMANCE, SettingsPage.ABOUT)),
)

private fun toneOfPage(p: SettingsPage) = groups.first { p in it.pages }.tone

private fun SettingsPage.icon(): ImageVector = when (this) {
    SettingsPage.SEARCH -> HripsIcons.Search
    SettingsPage.HOME -> HripsIcons.Palette
    SettingsPage.DOWNLOADS -> HripsIcons.Download
    SettingsPage.PRIVACY -> HripsIcons.ShieldCheck
    SettingsPage.PASSWORDS -> HripsIcons.Key
    SettingsPage.SITES -> HripsIcons.Globe
    SettingsPage.PERFORMANCE -> HripsIcons.Gauge
    SettingsPage.ABOUT -> HripsIcons.Info
}

/** Что сейчас выбрано в разделе: ответ часто виден без захода внутрь. */
private fun SettingsPage.summary(app: HripsApp): String {
    val store = app.store
    return when (this) {
        SettingsPage.SEARCH -> SearchEngines.current.name + if (store.suggestionsOn) ", с подсказками" else ", без подсказок"
        SettingsPage.HOME -> when (store.themeMode) {
            THEME_MODE_LIGHT -> "Светлая тема"
            THEME_MODE_DARK -> "Тёмная тема"
            else -> "Тема как в системе"
        } + if (store.glass.enabled) ", жидкое стекло" else ""
        SettingsPage.DOWNLOADS -> if (store.dlTree == null) "Папка «Загрузки»" else "Своя папка"
        SettingsPage.PRIVACY -> missingGuards(store).size.let { n ->
            if (n == 0) "Вся защита включена" else "Включено ${Guard.entries.size - n} из ${Guard.entries.size}"
        }
        SettingsPage.PASSWORDS -> when (app.passwords.mode) {
            PasswordMode.BUILTIN -> "Хранит Panda"
            PasswordMode.SYSTEM -> "Системный менеджер"
            PasswordMode.OFF -> "Выключено"
        }
        SettingsPage.SITES -> "Доступы, уведомления, версия для ПК"
        SettingsPage.PERFORMANCE -> "Память и работа в фоне"
        SettingsPage.ABOUT -> Updater.info?.let { "Доступна версия ${it.versionName}" } ?: "Версия, обновления, журнал"
    }
}

internal val LocalSettingsPane = compositionLocalOf { false }

@Composable
private fun SearchResults(query: String, onPick: (SettingEntry) -> Unit) {
    val wide = isWideWindow()
    // На телефоне раздела с планшетными вкладками нет, вести туда некуда.
    val found = remember(query, wide) { findSettings(query).filter { wide || it.title != TABLET_TABS } }
    if (found.isEmpty()) {
        EmptyState(HripsIcons.Search, "Ничего не найдено", "Попробуйте другое слово, например «реклама» или «тема».")
    } else {
        GroupOf(found) { e, sh -> SettingsRow(e.page.icon(), e.title, e.page.title, sh, { onPick(e) }, tone = toneOfPage(e.page)) }
    }
}

@Composable
fun SettingsScreen(
    browser: Browser,
    app: HripsApp,
    onBack: () -> Unit,
    onSitePermissions: () -> Unit,
    onPasswords: () -> Unit,
    /** Раздел, с которого открыть. «Назад» из него ведёт туда, откуда пришли, а не в список. */
    start: SettingsPage? = null,
) {
    // Раздел и запрос живут здесь: поворот и складной экран меняют вид настроек, а не место в них.
    var page by rememberSaveable { mutableStateOf(start) }
    var query by rememberSaveable { mutableStateOf("") }
    val jump = remember { SettingJump() }
    val open: (SettingsPage) -> Unit = { jump.title = null; page = it }
    val list: @Composable (SettingsPage?) -> Unit = { selected ->
        PageSearchField("Поиск настроек", query) { query = it }
        Spacer(Modifier.height(16.dp))
        if (query.isNotBlank()) SearchResults(query) { page = it.page; jump.title = it.title } else Sections(app, selected, open)
    }
    val detail: @Composable (SettingsPage, () -> Unit) -> Unit = { p, back ->
        when (p) {
            SettingsPage.SEARCH -> SearchPage(browser.store, back)
            SettingsPage.HOME -> HomePage(app, back)
            SettingsPage.DOWNLOADS -> DownloadsPage(browser.store, back)
            SettingsPage.PRIVACY -> PrivacyPage(browser, app, back)
            SettingsPage.PASSWORDS -> PasswordsSettingsPage(app, onPasswords, back)
            SettingsPage.SITES -> SitesPage(browser, app, onSitePermissions, back)
            SettingsPage.PERFORMANCE -> PerformancePage(browser, back)
            SettingsPage.ABOUT -> AboutPage(app, back)
        }
    }
    CompositionLocalProvider(LocalSettingJump provides jump) {
        if (isWideWindow()) TwoPane(page ?: SettingsPage.SEARCH, onBack, list, detail)
        else SinglePane(page, onBack, { jump.title = null; if (start != null && page == start) onBack() else page = null }, list, detail)
    }
}

@Composable
private fun TwoPane(
    page: SettingsPage,
    onBack: () -> Unit,
    list: @Composable (SettingsPage?) -> Unit,
    detail: @Composable (SettingsPage, () -> Unit) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val paneIn = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val paneOut = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    BackHandler(onBack = onBack)
    Row(Modifier.fillMaxSize().background(cs.surface).consumeTaps()) {
        Column(Modifier.fillMaxHeight().fillMaxWidth(0.36f).widthIn(min = 320.dp, max = 440.dp).statusBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconButton(
                    onClick = onBack, colors = IconButtonDefaults.iconButtonColors(containerColor = cs.surfaceContainerHigh),
                ) { Icon(HripsIcons.ChevronBack.variant(2.2f), "Закрыть настройки") }
                Text("Настройки", style = MaterialTheme.typography.headlineSmall)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 32.dp)) { list(page) }
        }
        Box(Modifier.weight(1f).fillMaxHeight().background(cs.surfaceContainerLow)) {
            CompositionLocalProvider(LocalSettingsPane provides true) {
                AnimatedContent(page, transitionSpec = { fadeIn(paneIn) togetherWith fadeOut(paneOut) }, label = "settings-pane") { detail(it, onBack) }
            }
        }
    }
}

@Composable
private fun SinglePane(
    page: SettingsPage?,
    onBack: () -> Unit,
    onHome: () -> Unit,
    list: @Composable (SettingsPage?) -> Unit,
    detail: @Composable (SettingsPage, () -> Unit) -> Unit,
) {
    BackHandler(enabled = page != null, onBack = onHome)
    // Список помнит место, пока открыт раздел.
    val scroll = rememberPageScroll()
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val fadeInSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            val side = if (targetState != null) 1 else -1
            (slideInHorizontally(spatial) { side * it / 6 } + fadeIn(fadeInSpec)) togetherWith
                (slideOutHorizontally(spatial) { -side * it / 8 } + fadeOut(fadeOutSpec))
        },
        label = "settings-pages",
    ) { p ->
        if (p == null) PageScaffold("Настройки", onBack, scroll) { list(null) } else detail(p, onHome)
    }
}

@Composable
private fun Sections(app: HripsApp, selected: SettingsPage?, onOpen: (SettingsPage) -> Unit) {
    val default = rememberDefaultBrowser()
    Column {
        if (!default.isDefault) HeroBanner(
            title = "Браузер по умолчанию",
            subtitle = "Ссылки из других приложений будут открываться в Panda",
            icon = HripsIcons.Compass,
            tone = 3,
            badgeSize = 48.dp,
            action = {
                Button(onClick = default.request, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("Сделать по умолчанию", style = MaterialTheme.typography.titleSmall)
                }
            },
        )
        groups.forEach { g ->
            SectionTitle(g.title)
            GroupOf(g.pages) { p, sh -> SettingsRow(p.icon(), p.title, p.summary(app), sh, { onOpen(p) }, g.tone, p == selected) }
        }
    }
}

internal class DefaultBrowserState(val isDefault: Boolean, val request: () -> Unit)

/** Проверяется заново после системного окна и при каждом возвращении в приложение. */
@Composable
internal fun rememberDefaultBrowser(): DefaultBrowserState {
    val context = LocalContext.current
    var isDefault by remember { mutableStateOf(DefaultBrowser.isDefault(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        isDefault = DefaultBrowser.isDefault(context)
    }
    LifecycleResumeEffect(Unit) {
        isDefault = DefaultBrowser.isDefault(context)
        onPauseOrDispose { }
    }
    val now = isDefault
    return remember(now, launcher, context) {
        DefaultBrowserState(now) {
            val intent = if (now) DefaultBrowser.settingsIntent() else DefaultBrowser.requestIntent(context)
            runCatching { launcher.launch(intent) }.onFailure { runCatching { context.startActivity(DefaultBrowser.settingsIntent()) } }
        }
    }
}
