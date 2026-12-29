package com.hrips.browser.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.hrips.browser.DialItem
import com.hrips.browser.HripsTheme
import com.hrips.browser.ScannerFrame
import com.hrips.browser.ScannerTopBar
import com.hrips.browser.Store
import com.hrips.browser.THEME_AUTO
import com.hrips.browser.THEME_MODE_DARK
import com.hrips.browser.THEME_MODE_LIGHT
import com.hrips.browser.dialItems
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Папки на главной, кнопки сканера и галочка выбора поисковика. */
abstract class FolderScreens(device: String) : Tour(device) {
    private fun items() = dialItems(browser.store.speedDial.toList(), browser.store.dialFolders)
    private fun titles() = items().map { it.title }
    private fun folder() = items().filterIsInstance<DialItem.Folder>().single()

    private fun seedDial(s: Store) {
        listOf("habr.com" to "Хабр", "wikipedia.org" to "Википедия", "kinopoisk.ru" to "Кинопоиск", "ozon.ru" to "Ozon")
            .forEach { (h, t) -> s.addDial("https://$h", t) }
    }

    private fun label(text: String): SemanticsNode =
        compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().last()

    /** Середина значка: подпись стоит сразу под ним. */
    private fun icon(text: String): Offset = label(text).let { n ->
        Offset(n.boundsInRoot.center.x, n.boundsInRoot.top - 34 * n.layoutInfo.density.density)
    }

    private fun drag(from: String, to: Offset, hold: Long = 0, name: String? = null) {
        val a = icon(from)
        fun touch(block: androidx.compose.ui.test.TouchInjectionScope.() -> Unit) { compose.onRoot().performTouchInput(block); compose.waitForIdle() }
        compose.mainClock.autoAdvance = true
        touch { down(a); advanceEventTime(700); move() }
        repeat(12) { i -> touch { moveTo(a + (to - a) * ((i + 1) / 12f), 12) } }
        if (hold > 0) { compose.mainClock.advanceTimeBy(hold); compose.waitForIdle() }
        if (name != null) shot(name)
        touch { up() }
        settle()
    }

    @Test fun f01_drag_makes_folder() {
        start { seedDial(it.store) }
        shot("f01_before")
        drag("Кинопоиск", icon("YouTube"), name = "f01_hover")
        check(titles() == listOf("Яндекс", "Папка", "GitHub", "Хабр", "Википедия", "Ozon")) { titles() }
        drag("GitHub", icon("Папка"))
        drag("Ozon", icon("Папка"))
        check(folder().entries.map { it.title } == listOf("YouTube", "Кинопоиск", "GitHub", "Ozon"))
        shot("f01_folder")

        click("Папка")
        shot("f01_open")
        // Окна с полем ввода (и «Новая плитка» тоже) не дают Robolectric дождаться покоя: имя задаём через хранилище.
        compose.runOnIdle { browser.store.renameDialFolder(folder().id, "Развлечения") }
        settle()
        check(folder().title == "Развлечения")
        shot("f01_renamed")
        // Перезапуск: порядок и имя читаются с диска.
        Thread.sleep(300)
        val again = Store(app)
        check(dialItems(again.speedDial.toList(), again.dialFolders) == items())
    }

    @Test fun f02_drag_still_reorders() {
        start { seedDial(it.store) }
        val d = label("Яндекс").layoutInfo.density.density
        // Левый край «Хабра»: ярлык встаёт перед ним, папка не создаётся.
        drag("Яндекс", icon("Хабр") - Offset(27 * d, 0f), hold = 400)
        check(titles() == listOf("YouTube", "GitHub", "Яндекс", "Хабр", "Википедия", "Кинопоиск", "Ozon")) { titles() }
    }

    @Test fun f03_menus() {
        start { seedDial(it.store) }
        val at = icon("Хабр")
        compose.onRoot().performTouchInput { down(at); advanceEventTime(700); move(); up() }
        settle()
        shot("f03_menu")
        click("Объединить в папку")
        shot("f03_merge")
        click("Ozon")
        check(folder().entries.map { it.title } == listOf("Ozon", "Хабр"))
        compose.runOnIdle { browser.store.takeFromFolder(folder().entries.first()) }
        settle()
        check(items().none { it is DialItem.Folder })
    }

    @Test fun f04_dark() {
        start(dark = true) { seedDial(it.store) }
        drag("Кинопоиск", icon("YouTube"))
        drag("GitHub", icon("Папка"))
        shot("f04_dark")
        click("Папка")
        shot("f04_dark_open")
    }

    @Test fun f05_engine_check() { start(); click("Поисковая система", desc = true); shot("f05_engine_light") }
    @Test fun f06_engine_check_dark() { start(dark = true); click("Поисковая система", desc = true); shot("f06_engine_dark") }

    private fun scanner(dark: Boolean, torch: Boolean) {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/glass-cover.jpg")).readBytes()
        val photo = BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()
        compose.setContent {
            HripsTheme(seed = THEME_AUTO, mode = if (dark) THEME_MODE_DARK else THEME_MODE_LIGHT) {
                Box(Modifier.fillMaxSize()) {
                    Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    ScannerFrame(Modifier.align(Alignment.Center))
                    ScannerTopBar(torch = torch, onTorch = {}, onClose = {}, Modifier.align(Alignment.TopCenter))
                }
            }
        }
        shot("f07_qr_" + (if (dark) "dark" else "light") + (if (torch) "_torch" else ""))
    }

    @Test fun f07_qr_light() = scanner(dark = false, torch = false)
    @Test fun f08_qr_dark() = scanner(dark = true, torch = false)
    @Test fun f09_qr_light_torch() = scanner(dark = false, torch = true)
}

private const val PHONE = "ru-rRU-w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav"
private const val TABLET = "ru-rRU-w1280dp-h800dp-xlarge-long-notround-any-240dpi-keyshidden-nonav"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = PHONE)
class PhoneFolderScreens : FolderScreens("phone")

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TABLET)
class TabletFolderScreens : FolderScreens("tablet")
