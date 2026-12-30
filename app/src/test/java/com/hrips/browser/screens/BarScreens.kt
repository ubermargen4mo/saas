package com.hrips.browser.screens

import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import com.hrips.browser.GlassStyle
import com.hrips.browser.ReaderPrefs
import com.hrips.browser.TABS_STYLE_CLASSIC
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoView
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** Адрес, выбор поисковика, поиск по странице: размеры и общий вид на цвете сайта и со стеклом. */
abstract class BarScreens(device: String, private val wide: Boolean) : Tour(device) {
    private val white = Color(0xFFFFFFFF)
    private val night = Color(0xFF15171C)

    private fun site(url: String, color: Color?) {
        pageTab(url, "Страница")
        setState(browser.current, "themeColor", color)
        setState(browser.current, "bottomColor", color)
    }

    /** Движок в тестах пустой: под панели кладём лист цвета сайта, чтобы стеклу было что показывать. */
    private fun paint(color: Color) = compose.runOnIdle {
        fun walk(v: View): Boolean {
            if (v is GeckoView) { v.foreground = ColorDrawable(color.toArgb()); return true }
            return v is ViewGroup && (0 until v.childCount).any { walk(v.getChildAt(it)) }
        }
        check(walk(compose.activity.window.decorView))
    }

    private fun height(desc: String): Float =
        compose.onAllNodes(hasContentDescription(desc), useUnmergedTree = true).fetchSemanticsNodes().last()
            .let { generateSequence(it) { n -> n.parent }.first { n -> SemanticsActions.OnClick in n.config } }
            .let { it.size.height / it.layoutInfo.density.density }

    private fun find() {
        click("Меню сайта", desc = true)
        click("Найти на странице", desc = true)
    }

    private fun openSearch() = if (wide) click("Искать или задать вопрос") else click("Поиск")

    @Test fun b01_home() { start(); shot("bar_01_home"); openSearch(); shot("bar_01b_search") }

    @Test fun b02_home_glass() {
        start(dark = true) { it.store.updateGlass(GlassStyle(enabled = true)) }
        shot("bar_02_home_glass")
        openSearch()
        shot("bar_02b_search_glass")
    }

    /** Выбор поисковика одного размера в покое и в открытом поиске. */
    @Test fun pickerKeepsItsSize() {
        start()
        val rest = height("Поисковая система")
        openSearch()
        check(abs(rest - height("Поисковая система")) < 0.6f && abs(rest - height("Найти")) < 0.6f) { "$rest" }
        check(rest <= if (wide) 32.6f else 36.6f)
    }

    @Test fun b03_query() {
        start { site("https://www.google.com/search?q=%D0%BF%D0%BE%D0%B3%D0%BE%D0%B4%D0%B0", null) }
        shot("bar_03_query")
    }

    @Test fun b04_find_light_site_dark_theme() {
        start(dark = true) { site("https://ru.wikipedia.org/wiki/Android", white) }
        paint(white)
        shot("bar_04_page")
        find()
        shot("bar_04b_find")
        click("Готово", desc = true)
        check(!has("Готово", desc = true))
        click(if (wide) "ru.wikipedia.org/wiki/Android" else "ru.wikipedia.org")
        shot("bar_04c_search")
    }

    @Test fun b05_find_dark_site_light_theme() {
        start { site("https://ru.wikipedia.org/wiki/Android", night) }
        paint(night)
        find()
        shot("bar_05_find")
    }

    @Test fun b06_find_glass() {
        start(dark = true) { it.store.updateGlass(GlassStyle(enabled = true)); site("https://ru.wikipedia.org/wiki/Android", white) }
        paint(white)
        shot("bar_06_page")
        find()
        compose.onNode(hasSetTextAction()).performTextInput("андроид")
        shot("bar_06b_find")
    }

    private fun reader(theme: String) = compose.runOnIdle {
        setState(browser.current, "readerPrefs", ReaderPrefs("serif", theme))
        setState(browser.current, "readerActive", true)
    }

    /** Шапка и строка адреса цвета читалки, а не сайта под ней. После выхода цвет сайта возвращается. */
    @Test fun b08_reader_colors() {
        val blue = Color(0xFF1F6FEB)
        start { site("https://ru.wikipedia.org/wiki/Android", blue) }
        paint(blue)
        shot("bar_08_site")
        listOf("sepia" to Color(0xFFF4ECD8), "dark" to Color(0xFF16161A), "auto" to Color.White).forEach { (theme, sheet) ->
            reader(theme)
            paint(sheet)
            shot("bar_08_reader_$theme")
            if (wide) check(near(topPixel("bar_08_reader_$theme"), sheet)) { theme }
        }
        compose.runOnIdle { setState(browser.current, "readerActive", false) }
        paint(blue)
        shot("bar_08_site_again")
        if (wide) check(near(topPixel("bar_08_site_again"), blue))
    }

    @Test fun b09_reader_glass() {
        start(dark = true) { it.store.updateGlass(GlassStyle(enabled = true)); site("https://ru.wikipedia.org/wiki/Android", Color(0xFF1F6FEB)) }
        reader("sepia")
        paint(Color(0xFFF4ECD8))
        shot("bar_09_reader_glass")
    }

    /** Точка у самого верха снимка планшета, на шапке. */
    private fun topPixel(name: String): Color = android.graphics.BitmapFactory.decodeFile(file(name).path).let { Color(it.getPixel(it.width / 2, 2)) }

    private fun near(a: Color, b: Color) = abs(a.red - b.red) < 0.02f && abs(a.green - b.green) < 0.02f && abs(a.blue - b.blue) < 0.02f

    @Test fun b07_find_classic() {
        if (!wide) return
        start(dark = true) {
            it.store.updateGlass(GlassStyle(enabled = true))
            it.store.updateTabsStyle(TABS_STYLE_CLASSIC)
            site("https://ru.wikipedia.org/wiki/Android", white)
        }
        paint(white)
        find()
        shot("bar_07_find")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = PHONE)
class PhoneBarScreens : BarScreens("phone", wide = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TABLET)
class TabletBarScreens : BarScreens("tablet", wide = true)

/** Узкий телефон, есть «Назад» и «Вперёд»: адресу всё ещё хватает места. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "ru-rRU-w360dp-h720dp-normal-long-notround-any-320dpi-keyshidden-nonav")
class NarrowBarScreens : Tour("compact") {
    @Test fun addressBetweenButtons() {
        start {
            pageTab("https://habr.com/ru/articles/", "Хабр")
            setState(it.current, "canGoBack", true)
            setState(it.current, "canGoForward", true)
        }
        check(has("Вперёд", desc = true))
        shot("bar_narrow")
    }
}

private const val PHONE = "ru-rRU-w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav"
private const val TABLET = "ru-rRU-w1280dp-h800dp-xlarge-long-notround-any-240dpi-keyshidden-nonav"
