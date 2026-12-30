package com.hrips.browser.screens
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp

import androidx.compose.ui.test.performScrollTo
import com.hrips.browser.ContextInfo
import com.hrips.browser.DlStatus
import androidx.compose.ui.test.performScrollToNode
import com.hrips.browser.DownloadItem
import com.hrips.browser.GlassStyle
import com.hrips.browser.TABS_STYLE_CLASSIC
import com.hrips.browser.PendingDownload
import com.hrips.browser.PermissionRequest
import org.junit.Test
import org.mozilla.geckoview.GeckoSession.ContentDelegate.ContextElement
import java.io.ByteArrayInputStream
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Сценарии: каждый открывает экран так же, как пользователь, и снимает его. */
abstract class Screens(device: String, private val wide: Boolean) : Tour(device) {
    private fun menu() = if (wide) click("Инструменты", desc = true) else click("Меню", desc = true)

    private fun openTabs() = if (wide) click("Вкладки", desc = true, substring = true) else { menu(); click("Вкладки") }

    private fun settings(page: String? = null) {
        start()
        menu()
        click("Настройки")
        if (page != null) click(page)
    }

    @Test fun s01_onboarding() {
        start(firstRun = true)
        compose.onNodeWithText("Разрешить").assertIsDisplayed()
        compose.onNodeWithText("Не сейчас").assertIsDisplayed()
        shot("01_onboarding")
    }

    @Test fun s02_start() { start(); shot("02_start") }

    @Test fun s03_start_dark() { start(dark = true); shot("03_start_dark") }

    @Test fun s04_search_panel() {
        start()
        if (wide) click("Искать или задать вопрос") else click("Поиск")
        shot("04_search_panel")
    }

    @Test fun s05_page() {
        start { b -> pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия") }
        shot("05_page")
    }

    @Test fun s06_tools() { start(); menu(); shot("06_tools") }

    @Test fun s07_tools_page() {
        start { pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия") }
        menu()
        shot("07_tools_page")
    }

    @Test fun s08_tabs() {
        start { b ->
            pageTab("https://github.com/mozilla/gecko-dev", "mozilla/gecko-dev: Read-only Git mirror")
            pageTab("https://habr.com/ru/articles/", "Статьи / Хабр")
            pageTab("https://www.youtube.com/watch?v=1", "Lo-fi beats to relax/study to")
            pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия")
        }
        openTabs()
        shot("08_tabs")
    }

    @Test fun s09_tabs_private() {
        start { b ->
            pageTab("https://duckduckgo.com/", "DuckDuckGo", private = true)
        }
        openTabs()
        shot("09_tabs_private")
    }

    @Test fun s10_private_start() {
        start { b -> b.newTab(incognito = true) }
        shot("10_private_start")
    }

    @Test fun s11b_page_security() {
        start { pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия") }
        click("Меню сайта", desc = true)
        click("Безопасность соединения", desc = true)
        shot("11b_page_security")
    }

    @Test fun s11_page_options() {
        start { pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия") }
        click("Меню сайта", desc = true)
        shot("11_page_options")
    }

    @Test fun s16_find() {
        start { pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия") }
        click("Меню сайта", desc = true)
        click("Найти на странице", desc = true)
        shot("16_find")
    }

    @Test fun s17_context_link() {
        start { b ->
            pageTab("https://habr.com/ru/articles/", "Статьи / Хабр")
            b.contextMenu = ContextInfo("https://habr.com/ru/articles/912345/", null, ContextElement.TYPE_NONE, "Как устроен GeckoView", null, "https://habr.com/ru/articles/")
        }
        shot("17_context_link")
    }

    @Test fun s18_context_image() {
        start { b ->
            pageTab("https://habr.com/ru/articles/", "Статьи / Хабр")
            b.contextMenu = ContextInfo(null, "https://habrastorage.org/cover.png", ContextElement.TYPE_IMAGE, null, "Обложка статьи", "https://habr.com/ru/articles/")
        }
        shot("18_context_image")
    }

    @Test fun s18b_context_linked_image() {
        start { b ->
            pageTab("https://yandex.ru/images/search?text=sakura", "Сакура — Яндекс Картинки")
            b.contextMenu = ContextInfo(
                "https://yandex.ru/images/search?img_url=https%3A%2F%2Fphoto.example%2Fsakura.jpg", "https://avatars.mds.yandex.net/i?id=1",
                ContextElement.TYPE_IMAGE, null, "Сакура у горы", "https://yandex.ru/images/",
            )
        }
        shot("18b_context_linked_image")
        click("Ссылка")
        shot("18c_context_linked_image_link")
    }

    @Test fun s19_download_prompt() {
        start { b ->
            pageTab("https://example.com/files", "Файлы")
            b.downloads.pending.add(PendingDownload(ByteArrayInputStream(ByteArray(0)), "Отчёт за 2026 год.pdf", "application/pdf", 2_450_000, "example.com", null))
        }
        shot("19_download_prompt")
    }

    @Test fun s32_permission_dialog() {
        start { b ->
            pageTab("https://meet.jit.si/hrips", "Jitsi Meet")
            b.permissions.queue.add(PermissionRequest("meet.jit.si", "камеру и микрофон", listOf("camera", "microphone"), true, null) { })
        }
        shot("32_permission_dialog")
    }

    @Test fun s33_site_permissions() { settings("Сайты и разрешения"); click("Разрешения сайтов"); shot("33_site_permissions") }

    @Test fun s34_passwords() { settings("Пароли и автозаполнение"); click("Открыть сохранённые пароли"); shot("34_passwords") }

    @Test fun s35_clear_data() { settings("Конфиденциальность"); click("Очистить данные"); shot("35_clear_data") }

    @Test fun s36_tabs_list() {
        start { b ->
            b.store.updateTabsView(0)
            pageTab("https://github.com/mozilla/gecko-dev", "mozilla/gecko-dev: Read-only Git mirror")
            pageTab("https://habr.com/ru/articles/", "Статьи / Хабр")
            pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия")
        }
        openTabs()
        shot("36_tabs_list")
    }

    @Test fun s37_tabs_cards() {
        start { b ->
            b.store.updateTabsView(2)
            pageTab("https://github.com/mozilla/gecko-dev", "mozilla/gecko-dev: Read-only Git mirror")
            pageTab("https://habr.com/ru/articles/", "Статьи / Хабр")
            pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия")
        }
        openTabs()
        shot("37_tabs_cards")
    }

    private fun someTabs() {
        pageTab("https://github.com/mozilla/gecko-dev", "mozilla/gecko-dev: Read-only Git mirror")
        pageTab("https://habr.com/ru/articles/", "Статьи / Хабр")
        pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия")
        pageTab("https://www.youtube.com/watch?v=1", "Lo-fi beats to relax/study to")
        browser.currentIndex = browser.tabs.size - 2
    }

    @Test fun s41_classic_tabs() {
        if (!wide) return
        start { b -> b.store.updateTabsStyle(TABS_STYLE_CLASSIC); someTabs() }
        shot("41_classic_tabs")
        click("Новая вкладка", desc = true)
        check(browser.current.home && browser.tabs.size == 6)
        shot("41b_classic_home")
        click("Закрыть вкладку: Начальная страница", desc = true)
        check(browser.tabs.size == 5)
    }

    @Test fun s42_classic_many_dark() {
        if (!wide) return
        start(dark = true) { b ->
            b.store.updateTabsStyle(TABS_STYLE_CLASSIC)
            repeat(4) { someTabs() }
        }
        shot("42_classic_many_dark")
    }

    @Test fun s43_classic_glass() {
        if (!wide) return
        start { b ->
            b.store.updateTabsStyle(TABS_STYLE_CLASSIC)
            b.store.updateGlass(GlassStyle(enabled = true))
            someTabs()
        }
        shot("43_classic_glass")
    }

    @Test fun s44_classic_site_color() {
        if (!wide) return
        start { b -> b.store.updateTabsStyle(TABS_STYLE_CLASSIC); someTabs() }
        compose.runOnIdle { setState(browser.current, "themeColor", androidx.compose.ui.graphics.Color(0xFF1F6FEB)) }
        shot("44_classic_site_color")
    }

    @Test fun s45_settings_tabs() {
        if (!wide) return
        settings("Внешний вид")
        compose.onNodeWithText("Классические").performScrollTo()
        click("Классические")
        check(browser.store.tabsStyle == TABS_STYLE_CLASSIC)
        shot("45_settings_tabs")
    }

    @Test fun s46_home_with_tabs() {
        start { someTabs(); it.newTab() }
        shot("46_home_with_tabs")
    }

    /** Число в кнопке вкладок, книга режима чтения и полоска под значком загрузки. */
    @Test fun s47_bar_icons() {
        start { b ->
            someTabs()
            repeat(8) { pageTab("https://example.com/$it", "Страница $it") }
            setState(b.current, "readerActive", true)
            b.store.updateGlass(b.store.glass.copy(enabled = true, tabsFirst = true))
            b.downloads.items.add(DownloadItem(1, "Отчёт.pdf", "application/pdf").apply { total = 100; done = 60; status = DlStatus.RUNNING })
        }
        check(has("Вкладки: ${browser.tabs.size}", desc = true))
        shot("47_bar_icons")
        browser.newTab()
        shot("47b_bar_icons_home")
    }

    private fun file(id: Int, name: String, mime: String, status: DlStatus, done: Long, total: Long = done) = DownloadItem(id, name, mime).apply {
        this.total = total; this.done = done; this.status = status; url = "https://example.com/$id"
        if (status == DlStatus.RUNNING) speed = 3_400_000
        if (status == DlStatus.DONE) finishedAt = 1_798_600_000_000 - id * 3_600_000L
        if (status == DlStatus.FAILED) error = "нет соединения"
    }

    private fun someFiles() = listOf(
        file(1, "Отчёт за 2026 год.pdf", "application/pdf", DlStatus.DONE, 2_450_000),
        file(2, "Отпуск в горах, все дни подряд, без монтажа.mp4", "video/mp4", DlStatus.RUNNING, 412_000_000, 980_000_000),
        file(3, "wallpaper.jpg", "image/jpeg", DlStatus.DONE, 5_100_000),
        file(4, "архив.zip", "application/zip", DlStatus.PAUSED, 18_000_000, 64_000_000),
        file(5, "песня.mp3", "audio/mpeg", DlStatus.FAILED, 900_000, 7_000_000),
        file(6, "старый файл.docx", "application/msword", DlStatus.DONE, 80_000),
    )

    /** Планшет: значок открывает окошко с последними загрузками, полный список открывается из него. */
    @Test fun s49_recent_downloads() {
        if (!wide) return
        start { b ->
            pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия")
            b.downloads.items.addAll(someFiles())
        }
        click("Загрузки", desc = true)
        check(has("Показать все загрузки") && has("Отпуск в горах") && !has("старый файл"))
        shot("49_recent_downloads")
        click("Ещё", desc = true)
        check(has("Удалить файл"))
        shot("49b_recent_row_menu")
        click("Убрать из списка")
        check(browser.downloads.items.size == 5 && has("старый файл"))
        // Последняя загрузка закончилась, окошко остаётся на месте.
        compose.runOnIdle { browser.downloads.items.filter { browser.downloads.isOngoing(it) }.forEach { it.status = DlStatus.DONE } }
        compose.mainClock.advanceTimeBy(5000)
        settle()
        check(has("Показать все загрузки"))
        shot("49c_recent_finished")
        click("Показать все загрузки")
        check(!has("Показать все загрузки") && has("Поиск в загрузках"))
        shot("49d_all_downloads")
    }

    @Test fun s50_recent_downloads_dark() {
        if (!wide) return
        start(dark = true) { b ->
            pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия")
            b.downloads.items.addAll(someFiles())
        }
        click("Загрузки", desc = true)
        shot("50_recent_downloads_dark")
    }

    /** Телефон открывает прежнюю страницу загрузок. */
    @Test fun s51_downloads_filled() {
        if (wide) return
        start { b -> b.downloads.items.addAll(someFiles()) }
        click("Загрузки", desc = true)
        check(has("Поиск в загрузках") && has("Очистить список", desc = true) && !has("Показать все загрузки"))
        shot("51_downloads_filled")
    }

    /** Значок уходит с панели через 1,5 с после последней загрузки, на телефоне и на планшете. */
    @Test fun s53_downloads_icon_leaves() {
        start { b ->
            pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия")
            b.downloads.items.add(file(2, "Отпуск в горах.mp4", "video/mp4", DlStatus.RUNNING, 412_000_000, 980_000_000))
        }
        fun iconWidth() = compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Загрузки"), useUnmergedTree = true)
            .fetchSemanticsNodes().maxOfOrNull { it.boundsInRoot.width } ?: 0f
        check(iconWidth() > 0f)
        shot("53_downloads_icon_running")
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { browser.downloads.items.single().status = DlStatus.DONE }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(1300)
        check(iconWidth() > 0f) { "значок ушёл раньше времени" }
        compose.mainClock.advanceTimeBy(1200)
        check(iconWidth() == 0f) { "значок остался: ${iconWidth()}" }
        compose.mainClock.autoAdvance = true
        shot("53b_downloads_icon_gone")
    }

    /** Все виды файлов со своими значками и фильтрами. */
    @Test fun s54_download_kinds() {
        val names = listOf(
            "Закат.heic", "Поход.mkv", "Песня.flac", "Серия 1.srt", "Договор.pdf", "Письмо.docx", "Смета.xlsx", "Доклад.pptx", "Роман.fb2", "Panda.apk",
            "setup.exe", "ublock.xpi", "Фото за год.zip", "ubuntu.iso", "ubuntu.torrent", "data.json", "Inter.ttf", "Логотип.psd", "Деталь.stl", "Без типа",
        )
        start { b -> names.forEachIndexed { i, n -> b.downloads.items.add(file(i + 1, n, "application/octet-stream", DlStatus.DONE, 2_450_000)) } }
        menu(); click("Загрузки")
        shot("54_download_kinds")
        listOf("Panda.apk", "Без типа").forEachIndexed { i, n ->
            // Под страницей загрузок лежат другие списки, на планшете рядом дни: нужный тот, где есть сам файл.
            val lists = compose.onAllNodes(androidx.compose.ui.test.hasScrollToNodeAction(), useUnmergedTree = true)
            check(lists.fetchSemanticsNodes().indices.any { runCatching { lists[it].performScrollToNode(androidx.compose.ui.test.hasText(n)) }.isSuccess })
            shot("54${'b' + i}_download_kinds")
        }
    }

    /** Готовые загрузки по дням, самый частый вид файлов первым в фильтрах, пауза и пуск линией. */
    @Test fun s57_downloads_by_day() {
        val now = java.time.ZonedDateTime.now().withHour(0).withMinute(5)
        fun ago(id: Int, name: String, days: Long, hour: Long) = file(id, name, "application/octet-stream", DlStatus.DONE, 2_450_000)
            .apply { finishedAt = now.minusDays(days).plusHours(hour).toInstant().toEpochMilli() }
        val files = listOf(
            file(1, "Отпуск в горах.mp4", "video/mp4", DlStatus.RUNNING, 412_000_000, 980_000_000),
            file(2, "Фото за год.zip", "application/zip", DlStatus.PAUSED, 18_000_000, 64_000_000),
            file(3, "Песня.mp3", "audio/mpeg", DlStatus.FAILED, 900_000, 7_000_000),
            ago(4, "Договор.pdf", 0, 0), ago(5, "Роман.fb2", 1, 9), ago(6, "Смета.xlsx", 1, 14), ago(7, "Повесть.epub", 2, 10), ago(8, "Рассказы.epub", 5, 18),
        )
        listOf(false, true).forEach { dark ->
            if (!dark) start { b -> b.downloads.items.addAll(files) } else compose.runOnIdle { app.store.updateThemeMode(com.hrips.browser.THEME_MODE_DARK) }
            if (!dark) { menu(); click("Загрузки") }
            check(has("Сегодня") && has("Вчера") && !has("Завершено"))
            shot(if (dark) "57b_downloads_by_day_dark" else "57_downloads_by_day")
        }
        fun left(label: String) = compose.onAllNodes(androidx.compose.ui.test.hasText(label), useUnmergedTree = true).fetchSemanticsNodes().last().positionInRoot.x
        check(left("Книги") < left("Видео")) { "книг больше всего, фильтр должен быть первым" }
    }

    /** Дни загрузок как в истории: на планшете сбоку, на телефоне в шторке. */
    @Test fun s58_downloads_pick_day() {
        val now = java.time.ZonedDateTime.now().withHour(0).withMinute(5)
        fun ago(id: Int, name: String, days: Long, hour: Long) = file(id, name, "application/octet-stream", DlStatus.DONE, 2_450_000)
            .apply { finishedAt = now.minusDays(days).plusHours(hour).toInstant().toEpochMilli() }
        start { b ->
            b.downloads.items.addAll(listOf(
                file(1, "Отпуск в горах.mp4", "video/mp4", DlStatus.RUNNING, 412_000_000, 980_000_000),
                ago(4, "Договор.pdf", 0, 0), ago(5, "Роман.fb2", 1, 9), ago(6, "Смета.xlsx", 1, 14), ago(7, "Повесть.epub", 2, 10),
                ago(8, "Рассказы.epub", 5, 18), ago(9, "Закат.heic", 9, 20), ago(10, "Песня.flac", 9, 21), ago(11, "Доклад.pptx", 38, 11), ago(12, "Panda.apk", 38, 12),
            ))
        }
        menu(); click("Загрузки")
        shot("58_downloads_days")
        if (!wide) {
            click("Выбрать день", desc = true)
            check(has("Загрузки по дням") && has("Вчера, 2 файла", desc = true))
            shot("58b_downloads_days_sheet")
        } else check(!has("Выбрать день", desc = true) && has("Все дни"))
        if (wide) compose.onAllNodes(androidx.compose.ui.test.hasText("Вчера"), useUnmergedTree = true)[0].performClick() else click("Вчера, 2 файла", desc = true)
        settle()
        check(has("Роман.fb2") && has("Смета.xlsx") && !has("Договор.pdf") && !has("Отпуск в горах") && !has("Повесть.epub"))
        shot("58c_downloads_day_picked")
        // Последний файл дня убран: снова видны все дни.
        compose.runOnIdle { browser.downloads.items.removeAll { it.id == 5 || it.id == 6 } }
        settle()
        check(has("Договор.pdf") && has("Отпуск в горах") && !has("Показать все дни", desc = true))
    }

    private fun someDays(b: com.hrips.browser.Browser) {
        val now = java.time.ZonedDateTime.now().withHour(0).withMinute(5)
        val sites = listOf("https://habr.com/ru/" to "Хабр", "https://github.com/" to "GitHub", "https://ru.wikipedia.org/" to "Википедия", "https://kotlinlang.org/" to "Kotlin")
        listOf(1L, 2L, 3L, 5L, 6L, 8L, 12L, 20L, 33L, 36L, 41L, 48L, 370L).forEach { ago ->
            repeat((ago % 4).toInt() + 1) { i ->
                b.store.history.add(com.hrips.browser.Entry(sites[i].first, sites[i].second, now.minusDays(ago).plusHours(9L + i).toInstant().toEpochMilli()))
            }
        }
    }

    /** Телефон: дни истории в шторке, выбранный день пилюлей над списком. На планшете дни сбоку. */
    @Test fun s55_history_days() {
        start(seed = ::someDays)
        menu(); click("История")
        app.store.history.flushBlocking(); settle()
        shot("55_history_days_all")
        if (wide) { check(!has("Выбрать день", desc = true) && has("Все дни")); return }
        click("Выбрать день", desc = true)
        check(has("История по дням") && has("Вчера"))
        shot("55b_history_days_sheet")
        click("Вчера, 2 страницы", desc = true)
        app.store.history.flushBlocking(); settle()
        check(!has("История по дням") && has("Показать все дни", desc = true) && has("Хабр") && !has("Hacker News"))
        shot("55c_history_day_picked")
        click("Показать все дни", desc = true)
        app.store.history.flushBlocking(); settle()
        check(!has("Показать все дни", desc = true) && has("Hacker News"))
    }

    @Test fun s56_history_days_dark() {
        if (wide) return
        start(dark = true, seed = ::someDays)
        menu(); click("История")
        app.store.history.flushBlocking(); settle()
        click("Выбрать день", desc = true)
        shot("56_history_days_dark")
    }

    @Test fun s52_text_size() {
        start(dark = true) { pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия") }
        listOf(50, 150, 200).forEach { v ->
            compose.runOnIdle { browser.updateTextScale(browser.current, v) }
            if (v == 50) click("Меню сайта", desc = true)
            shot("52_text_size_$v")
        }
    }

    @Test fun s48_group_icons() {
        start { someTabs() }
        openTabs()
        click(app.store.personalName)
        shot("48_group_menu")
        check(has("Новая группа"))
    }

    @Test fun s38_tools_dark() { start(dark = true); menu(); shot("38_tools_dark") }

    @Test fun s39_tabs_dark() {
        start(dark = true) { b ->
            pageTab("https://habr.com/ru/articles/", "Статьи / Хабр")
            pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия")
        }
        openTabs()
        shot("39_tabs_dark")
    }

    @Test fun s40_page_dark() {
        start(dark = true) { pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия") }
        shot("40_page_dark")
    }

    @Test fun externalLinkRevealsPageOverSwitcher() {
        start()
        openTabs()
        check(has("Поиск по вкладкам", desc = true))
        val url = "https://example.org/arrived"
        compose.runOnIdle { browser.openIncoming(url, fromApp = true) }
        settle()
        check(!has("Поиск по вкладкам", desc = true))
        check(browser.current.url == url && browser.current.fromApp)
        check(browser.requestedDestination == null)
        // Обычный повторный вызов переключателя не закрывается прошлым событием.
        openTabs()
        check(has("Поиск по вкладкам", desc = true))
        compose.runOnIdle { browser.requestedDestination = com.hrips.browser.BrowserDestination.DOWNLOADS }
        settle()
        check(!has("Поиск по вкладкам", desc = true) && has("Загрузки"))
        check(browser.requestedDestination == null)
    }

    @Test fun tapCaptionSelectsTab() {
        start { b ->
            b.store.updateTabsView(1)
            pageTab("https://example.org/title", "Выбрать по подписи")
            pageTab("https://example.org/other", "Другая страница")
        }
        openTabs()
        click("Выбрать по подписи")
        check(!has("Поиск по вкладкам", desc = true))
        check(browser.current.url == "https://example.org/title")
    }

    @Test fun s12_history() { start(); menu(); click("История"); shot("12_history") }

    @Test fun s13_bookmarks() { start(); menu(); click("Закладки"); shot("13_bookmarks") }

    @Test fun s14_downloads() { start(); menu(); click("Загрузки"); shot("14_downloads") }

    @Test fun s15_extensions() { start(); menu(); click("Расширения"); shot("15_extensions") }

    @Test fun s20_settings() { settings(); shot("20_settings") }
    @Test fun s21_settings_search() { settings("Поиск"); shot("21_settings_search") }
    @Test fun s22_settings_look() { settings("Внешний вид"); shot("22_settings_look") }
    @Test fun s23_settings_privacy() { settings("Конфиденциальность"); shot("23_settings_privacy") }
    @Test fun s24_settings_passwords() { settings("Пароли и автозаполнение"); shot("24_settings_passwords") }
    @Test fun s25_settings_permissions() { settings("Сайты и разрешения"); shot("25_settings_permissions") }
    @Test fun s28_settings_downloads() { settings("Загрузки и медиа"); shot("28_settings_downloads") }
    @Test fun s29_settings_performance() { settings("Производительность"); shot("29_settings_performance") }
    @Test fun s30_settings_about() { settings("О программе"); shot("30_settings_about") }
    @Test fun s23b_settings_privacy_dark() {
        start(dark = true); menu(); click("Настройки"); click("Конфиденциальность")
        shot("23b_privacy_dark_1")
        repeat(5) { i ->
            compose.onAllNodes(hasScrollAction()).let { it[it.fetchSemanticsNodes().size - 1] }
                .performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.4f) }
            settle()
            shot("23b_privacy_dark_${i + 2}")
        }
    }

    @Test fun s31_settings_dark() { start(dark = true); menu(); click("Настройки"); shot("31_settings_dark") }
}

private const val PHONE = "ru-rRU-w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav"
private const val TABLET = "ru-rRU-w1280dp-h800dp-xlarge-long-notround-any-240dpi-keyshidden-nonav"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = PHONE)
class PhoneScreens : Screens("phone", wide = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TABLET)
class TabletScreens : Screens("tablet", wide = true)

/** Небольшое окно с увеличенным шрифтом: обе кнопки не должны уехать под нижнюю панель. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "ru-rRU-w320dp-h568dp-normal-long-notround-any-240dpi-keyshidden-nonav")
class CompactScreens : Tour("compact") {
    @Test fun compactOnboarding() {
        val activity = compose.activity
        val old = activity.resources.configuration
        val largeText = android.content.res.Configuration(old).apply { fontScale = 1.35f }
        @Suppress("DEPRECATION")
        activity.resources.updateConfiguration(largeText, activity.resources.displayMetrics)
        start(firstRun = true)
        compose.onNodeWithText("Разрешить").assertIsDisplayed()
        compose.onNodeWithText("Не сейчас").assertIsDisplayed()
        shot("01_large_text_first_run")
        click("Не сейчас")
        check(browser.store.firstRunDone)
        shot("02_start")
    }
}
