package com.hrips.browser.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import com.hrips.browser.ActionLine
import com.hrips.browser.ContextInfo
import com.hrips.browser.HripsDialog
import com.hrips.browser.HripsIcons
import com.hrips.browser.HripsTextButton
import com.hrips.browser.HripsTheme
import com.hrips.browser.PicturePreview
import com.hrips.browser.PictureWindow
import com.hrips.browser.THEME_MODE_DARK
import com.hrips.browser.GlassStyle
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession.ContentDelegate.ContextElement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "ru-rRU-w360dp-h720dp-normal-long-notround-any-240dpi-keyshidden-nonav")
class GlassScreens : Tour("glass") {
    @Test fun liveControlsAndReset() {
        start()
        click("Меню", desc = true)
        click("Настройки")
        click("Внешний вид")
        check(!has("Прозрачность"))
        click("Жидкое стекло")
        check(browser.store.glass.needsBackdrop)
        check(has("Прозрачность"))
        check(has("Размытие"))
        shot("glass_controls")
        compose.onNodeWithText("Панд становится больше").performScrollTo().assertIsDisplayed()
        shot("glass_article_end")
        compose.onNodeWithContentDescription("Прозрачность").performSemanticsAction(SemanticsActions.SetProgress) { it(31f) }
        settle()
        check(browser.store.glass.transparency == 31)
        compose.onNodeWithContentDescription("Размытие").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        settle()
        check(browser.store.glass.needsBackdrop && browser.store.glass.blurDp == 0)
        check(has("Дисперсия"))
        compose.onNodeWithContentDescription("Преломление").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
        settle()
        check(!browser.store.glass.needsBackdrop && browser.store.glass.refraction == 0)
        click("Световой контур")
        check(!browser.store.glass.shine)
        click("Не сворачивать при прокрутке")
        check(browser.store.glass.keepExpanded)
        click("Кнопка вкладок справа")
        check(browser.store.glass.tabsFirst)
        click("Сбросить")
        check(browser.store.glass == GlassStyle(enabled = true))
        click("Жидкое стекло")
        check(!browser.store.glass.enabled)
    }

    @Test fun siteSheetFooterAndSecondaryActions() {
        start { pageTab("https://example.org/album", "Альбом") }
        click("Меню сайта", desc = true)
        val reader = compose.onNodeWithText("Режим чтения").assertIsDisplayed()
        val toggle = compose.onNodeWithText("Без рекламы").assertIsDisplayed()
        check(reader.fetchSemanticsNode().boundsInWindow.bottom <= toggle.fetchSemanticsNode().boundsInWindow.top)
        val find = compose.onNodeWithContentDescription("Найти на странице").assertIsDisplayed()
        val y = find.fetchSemanticsNode().boundsInWindow.top
        check(y > toggle.fetchSemanticsNode().boundsInWindow.bottom)
        check(y > compose.activity.resources.displayMetrics.heightPixels * 0.77f)
        check(!has("Сохранить как PDF"))
        shot("site_sheet")
        click("Ещё действия")
        check(has("Сохранить как PDF") && has("Снимок страницы"))
        find.assertIsDisplayed()
        shot("site_more")
        click("Найти на странице", desc = true)
        check(!has("Без рекламы"))
    }

    @Test fun siteKeepsExplicitCollapseButNotAutoCollapse() {
        start { b ->
            pageTab("https://example.org/album", "Альбом")
            b.store.updateGlass(GlassStyle(enabled = true, keepExpanded = true))
        }
        compose.runOnIdle { browser.current.chromeHidden = true }
        settle()
        compose.onNodeWithContentDescription("Меню сайта").assertIsDisplayed()
        compose.runOnIdle { browser.current.collapseChrome() }
        settle()
        compose.onNodeWithContentDescription("Меню сайта").assertIsNotDisplayed()
        compose.runOnIdle { browser.current.expandChrome() }
        settle()
        compose.onNodeWithContentDescription("Меню сайта").assertIsDisplayed()
    }

    @Test fun quickActionsAndDock() {
        start { pageTab("https://example.org", "Фото") }
        click("Меню", desc = true)
        val bookmarks = compose.onNodeWithText("Закладки").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val tabs = compose.onNodeWithText("Вкладки").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        check(bookmarks.right < tabs.left && bookmarks.top < tabs.bottom)
        // Share and bookmark live in the address long-press and site menus, not here.
        check(!has("Поделиться") && !has("Добавить в закладки"))
        check(has("Новая вкладка") && has("Настройки"))
        shot("quick_actions")
    }

    @Test fun coverCanBeViewedAloneAndReturnedToActions() {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/glass-cover.jpg")).use { it.readBytes() }
        val art = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val ready = PicturePreview.Ready("local", art.asImageBitmap(), art.width, art.height)
        var saved = false
        compose.setContent {
            HripsTheme(mode = THEME_MODE_DARK) {
                PictureWindow(ready, "Tide", {}) {
                    androidx.compose.foundation.layout.Column(Modifier.padding(vertical = 10.dp)) {
                        ActionLine(HripsIcons.Download, "Сохранить ${ready.resolution}") { saved = true }
                        ActionLine(HripsIcons.Add, "Открыть в новой вкладке", onClick = {})
                        ActionLine(HripsIcons.Copy, "Скопировать изображение", onClick = {})
                        ActionLine(HripsIcons.Share, "Поделиться адресом", onClick = {})
                    }
                }
            }
        }
        settle()
        val image = compose.onNodeWithContentDescription("Tide", substring = true).assertIsDisplayed()
        val save = compose.onNodeWithText("Сохранить 1280 × 1280").assertIsDisplayed()
        check(image.fetchSemanticsNode().boundsInRoot.bottom <= save.fetchSemanticsNode().boundsInRoot.top)
        shot("album_fixture")
        image.performClick()
        settle()
        save.assertDoesNotExist()
        compose.onNodeWithContentDescription("К действиям").assertIsDisplayed().performClick()
        settle()
        save.assertIsDisplayed().performClick()
        check(saved)
    }

    @Test fun darkMenuAndNewTab() {
        start(dark = true) { b ->
            pageTab("https://example.org", "Музыка")
            b.store.updateGlass(GlassStyle(true))
        }
        click("Меню", desc = true)
        compose.onNodeWithText("Новая вкладка").assertIsDisplayed()
        shot("dark_tools")
        val count = browser.tabs.size
        click("Новая вкладка")
        check(browser.tabs.size == count + 1)
    }

    @Test fun linkedPhotoKeepsBothActionGroupsInPrivateMode() {
        start { b ->
            pageTab("https://example.org", "Фото", private = true)
            b.contextMenu = ContextInfo("https://example.org/photo", "https://example.org/tiny.jpg", ContextElement.TYPE_IMAGE, null, "Волна", null)
        }
        compose.onNodeWithText("Приватная вкладка · без сетевого превью").assertIsDisplayed()
        check(has("Сохранить") && has("Копировать адрес изображения"))
        shot("private_picture")
        click("Ссылка")
        check(has("Скачать по ссылке") && !has("Приватно"))
        shot("private_picture_link")
        click("Открыть")
        check(browser.current.isPrivate)
        check(browser.contextMenu == null)
    }

    @Test fun stalePictureDoesNotOverlayNewPage() {
        start { b ->
            val tab = pageTab("https://example.org/article", "Новости")
            b.contextMenu = ContextInfo(null, "https://example.org/tiny.jpg", ContextElement.TYPE_IMAGE, null, "Волна", null, tab.id, "https://example.org/previous")
        }
        check(browser.contextMenu == null)
        check(!has("Копировать адрес изображения"))
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "ru-rRU-w320dp-h568dp-normal-long-notround-any-160dpi-keyshidden-nonav")
class GlassLayoutScreens : Tour("glass") {
    @Test fun compactSiteMenu() {
        start(dark = true) { pageTab("https://example.org", "Музыка") }
        click("Меню сайта", desc = true)
        compose.onNodeWithText("Без рекламы").assertIsDisplayed()
        compose.onNodeWithText("Режим чтения").assertIsDisplayed()
        shot("compact_sheet")
    }

    @Test fun shortDialogIsReadableAndCancelable() {
        var dismissed = false
        compose.setContent {
            HripsTheme(mode = THEME_MODE_DARK) {
                HripsDialog(
                    onDismissRequest = { dismissed = true },
                    icon = HripsIcons.Trash,
                    title = { Text("Удалить закладку?") },
                    text = { Text("Страница исчезнет из сохранённых.") },
                    confirmButton = { HripsTextButton(onClick = {}) { Text("Удалить") } },
                    dismissButton = { HripsTextButton(onClick = { dismissed = true }) { Text("Отмена") } },
                )
            }
        }
        settle()
        compose.onNodeWithText("Удалить").assertIsDisplayed()
        compose.onNodeWithText("Отмена").assertIsDisplayed()
        shot("dark_confirm")
        click("Отмена")
        check(dismissed)
    }

    @Test fun tinyPhotoIsEnlargedForViewing() {
        val image = Bitmap.createBitmap(56, 40, Bitmap.Config.ARGB_8888)
        image.eraseColor(0xff356bde.toInt())
        compose.setContent {
            HripsTheme {
                PictureWindow(PicturePreview.Ready("local", image.asImageBitmap(), 56, 40), "Лето", {}) {
                    ActionLine(HripsIcons.Download, "Сохранить изображение…", onClick = {})
                }
            }
        }
        settle()
        val photo = compose.onNodeWithContentDescription("Лето", substring = true).assertIsDisplayed()
        val bounds = photo.fetchSemanticsNode().boundsInRoot
        // Up to 3× on screen, drawn with smooth filtering, never more.
        check(bounds.width > 56f && bounds.width <= 168f && bounds.height <= 120f)
        compose.onNodeWithText("Сохранить изображение…").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "ru-rRU-w720dp-h360dp-normal-long-notround-land-any-240dpi-keyshidden-nonav")
    fun horizontalPhotoAndActionsDoNotOverlap() {
        val image = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        image.eraseColor(0xff583cac.toInt())
        compose.setContent {
            HripsTheme {
                PictureWindow(PicturePreview.Ready("local", image.asImageBitmap(), 1280, 720), "Лето", {}) {
                    ActionLine(HripsIcons.Download, "Сохранить 1280 × 720", onClick = {})
                }
            }
        }
        settle()
        val photo = compose.onNodeWithContentDescription("Лето", substring = true).assertIsDisplayed()
        val action = compose.onNodeWithText("Сохранить 1280 × 720").assertIsDisplayed()
        check(photo.fetchSemanticsNode().boundsInRoot.right <= action.fetchSemanticsNode().boundsInRoot.left)
        photo.performClick()
        settle()
        compose.onNodeWithContentDescription("К действиям").assertIsDisplayed().performClick()
        settle()
        action.assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "ru-rRU-w1280dp-h800dp-xlarge-long-notround-land-any-240dpi-keyshidden-nonav")
    fun smallPhotoFillsTabletPreview() {
        val image = Bitmap.createBitmap(480, 306, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(image)
        canvas.drawColor(0xffe6a04a.toInt())
        val paint = android.graphics.Paint().apply { color = 0xff2f5d3a.toInt(); isAntiAlias = true }
        canvas.drawCircle(150f, 200f, 90f, paint)
        paint.color = 0xfff7f1e3.toInt()
        canvas.drawRect(260f, 40f, 440f, 150f, paint)
        compose.setContent {
            HripsTheme(mode = THEME_MODE_DARK) {
                PictureWindow(PicturePreview.Ready("local", image.asImageBitmap(), 480, 306), "Осень", {}) {
                    ActionLine(HripsIcons.Download, "Сохранить", onClick = {})
                }
            }
        }
        settle()
        val photo = compose.onNodeWithContentDescription("Осень", substring = true).assertIsDisplayed()
        check(photo.fetchSemanticsNode().boundsInRoot.width > 480f * 1.5f)
        shot("tablet_small_photo")
        photo.performClick()
        settle()
        shot("tablet_viewer")
    }
}
