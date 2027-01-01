package com.hrips.browser.screens

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.hrips.browser.ContextInfo
import com.hrips.browser.SearchEngines
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession.ContentDelegate.ContextElement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Источники поиска: меню выбора, настройки, добавление, правка, удаление и поиск картинки в выбранном сейчас поиске. */
abstract class SearchEngineScreens(device: String, private val wide: Boolean) : Tour(device) {
    @After fun forget() {
        SearchEngines.all = SearchEngines.standard
        SearchEngines.current = SearchEngines.standard[0]
    }

    /** Значки сайтов догружаются из сети; без неё остаются буквы на цветном круге. */
    private fun icons() { repeat(12) { Thread.sleep(500); settle() } }

    private fun picker() { click("Поисковая система", desc = true) }

    private fun openPicker() {
        // На планшете выбор живёт в открытом поиске, на телефоне виден сразу в нижней панели.
        if (!has("Поисковая система", desc = true)) click(if (wide) "Искать или задать вопрос" else "Поиск")
        picker()
    }

    private fun settings() {
        openPicker()
        click("Настроить поиск")
        check(has("Готовые поиски") && has("Свой поиск"))
    }

    private fun type(field: Int, text: String) {
        val nodes = compose.onAllNodes(hasSetTextAction())
        val count = nodes.fetchSemanticsNodes().size
        nodes[count - 2 + field].performTextReplacement(text)
        settle()
    }

    private fun holdPicture() {
        val tab = browser.current
        browser.contextMenu = ContextInfo(null, "https://habrastorage.org/cover.png", ContextElement.TYPE_IMAGE, null, "Обложка статьи", tab.url)
        settle()
    }

    @Test fun menu() { start(); openPicker(); icons(); shot("engines_menu") }

    @Test fun menuDark() {
        start(dark = true) { b -> listOf("YouTube", "Википедия").forEach { b.store.addEngine(SearchEngines.ready(it)!!) } }
        openPicker(); icons(); shot("engines_menu_dark")
    }

    @Test fun page() { start(); settings(); icons(); shot("engines_settings") }

    @Test fun pageDark() { start(dark = true); settings(); icons(); shot("engines_settings_dark") }

    @Test fun addReady() {
        start()
        settings()
        click("Готовые поиски")
        check(!has("Qwant") && !has("Ответы Mail.ru"))
        click("YouTube")
        click("Википедия")
        check(SearchEngines.byId("YouTube") != null && SearchEngines.byId("Википедия") != null)
        icons()
        shot("engines_add")
        click("Википедия")
        check(SearchEngines.byId("Википедия") == null)
    }

    @Test fun addReadyDark() { start(dark = true); settings(); click("Готовые поиски"); click("YouTube"); icons(); shot("engines_add_dark") }

    @Test fun addCustomThenEditAndRemove() {
        start()
        settings()
        click("Свой поиск")
        shot("engines_guide")
        click("Не получается?")
        compose.onNodeWithText("Такой сайт не передаёт", substring = true).performScrollTo()
        shot("engines_guide_help")
        click("Не получается?")
        type(0, "https://eda.ru/recepty")
        check(has("Не видно, куда подставлять запрос"))
        shot("engines_guide_error")
        click("Стереть адрес", desc = true)
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", "https://eda.ru/recipesearch?q=борщ"))
        click("Вставить")
        type(1, "Рецепты")
        check(has("ваш запрос"))
        shot("engines_guide_done")
        click("Добавить")
        val mine = SearchEngines.all.last()
        check(mine.name == "Рецепты" && mine.template == "https://eda.ru/recipesearch?q=%s") { mine.template }
        click("Сделать основным")
        check(SearchEngines.current.id == mine.id)
        check(has("поиска по фото нет"))

        icons()
        click("Действия: Рецепты", desc = true)
        shot("engines_actions")
        click("Изменить")
        type(1, "Кулинария")
        shot("engines_edit")
        click("Сохранить")
        check(SearchEngines.byId(mine.id)!!.name == "Кулинария")

        click("Действия: Bing", desc = true)
        click("Удалить")
        check(SearchEngines.byId("Bing") == null)
        click("Отменить")
        check(SearchEngines.byId("Bing") != null)
        click("Действия: Кулинария", desc = true)
        click("Удалить")
        check(SearchEngines.byId(mine.id) == null)
    }

    @Test fun guideDark() { start(dark = true); settings(); click("Свой поиск"); shot("engines_guide_dark") }

    /** Запросы удаляются только после подтверждения, и в настройках, и в строке поиска. */
    @Test fun clearingSearchesAsksFirst() {
        start()
        settings()
        click("Очистить историю поиска")
        check(has("Очистить историю поиска?") && app.store.searches.size == 3)
        icons()
        shot("searches_clear")
        click("Отмена")
        check(app.store.searches.size == 3)
        click("Очистить историю поиска")
        click("Очистить")
        check(app.store.searches.isEmpty())
    }

    @Test fun clearingSearchesFromPanelAsksFirst() {
        start()
        click(if (wide) "Искать или задать вопрос" else "Поиск")
        click("Очистить все")
        check(app.store.searches.size == 3)
        icons()
        shot("searches_clear_panel")
        click("Отмена")
        check(app.store.searches.size == 3)
        click("Очистить все")
        click("Очистить")
        check(app.store.searches.isEmpty())
    }

    /** Основной поиск Яндекс, а картинка ищется там, где выбрано сейчас. */
    @Test fun pictureUsesChosenEngine() {
        start()
        check(SearchEngines.current.name == "Яндекс")
        openPicker()
        click("Bing")
        pickedPicture("Bing", "https://www.bing.com/images/")
    }

    @Test fun pictureFollowsTheSearchThePageCameFrom() {
        start { pageTab("https://www.google.com/search?q=panda", "panda - Google") }
        compose.runOnIdle { browser.current.apply { url = "https://habr.com/ru/articles/"; title = "Статьи / Хабр" } }
        settle()
        holdPicture()
        check(has("Lens"))
        icons()
        shot("engines_picture")
        click("Lens")
        check(browser.tabs.any { it.url.startsWith("https://lens.google.com/") }) { browser.tabs.map { it.url } }
    }

    private fun pickedPicture(label: String, prefix: String) {
        compose.runOnIdle { browser.current.apply { home = false; url = "https://habr.com/ru/articles/"; title = "Статьи / Хабр" } }
        settle()
        holdPicture()
        check(has(label))
        click(label)
        check(browser.tabs.any { it.url.startsWith(prefix) }) { browser.tabs.map { it.url } }
        check(SearchEngines.current.name == "Яндекс")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "ru-rRU-w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav")
class PhoneSearchEngineScreens : SearchEngineScreens("phone", wide = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "ru-rRU-w1280dp-h800dp-xlarge-long-notround-any-240dpi-keyshidden-nonav")
class TabletSearchEngineScreens : SearchEngineScreens("tablet", wide = true)
