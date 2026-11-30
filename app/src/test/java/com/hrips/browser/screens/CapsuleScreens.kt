package com.hrips.browser.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.hrips.browser.Store
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.performTextInput
import com.hrips.browser.Entry
import com.hrips.browser.THEME_MODE_LIGHT
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ru-rRU-w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav")
class CapsuleScreens : Tour("review") {
    @Test fun settings() {
        start()
        click("Меню", desc = true)
        click("Настройки")
        click("Внешний вид")
        click("Матовое стекло")
        click("По сайту")
        assertTrue(app.store.glassCapsule)
        assertTrue(app.store.capsuleFollowsSite)
        click("Тёмная страница")
        compose.onNodeWithText("Тёмная страница").assertIsSelected()
        val blur = compose.onNodeWithContentDescription("Размытие")
        val opacity = compose.onNodeWithContentDescription("Непрозрачность")
        blur.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(24f) }
        opacity.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(74f) }
        compose.runOnIdle {
            assertEquals(24, app.store.capsuleBlur)
            assertEquals(74, app.store.capsuleOpacity)
            assertEquals(24, Store(app).capsuleBlur)
            assertEquals(74, Store(app).capsuleOpacity)
        }
        shot("01_settings")
    }

    @Test fun sitePaletteAndGlassFallback() {
        lateinit var tab: com.hrips.browser.Tab
        start { b ->
            b.store.updateThemeMode(THEME_MODE_LIGHT)
            b.store.updateCapsuleFollowsSite(true)
            tab = pageTab("https://example.com/demo", "Тестовая страница")
            setState(tab, "capsuleColor", Color.White)
        }
        shot("02_site_light")
        compose.runOnIdle { setState(tab, "capsuleColor", Color(0xFF121212)) }
        shot("03_site_dark")
        compose.runOnIdle { app.store.updateGlassCapsule(true) }
        shot("04_glass_fallback")
    }

    @Test fun historyBeyondOldCap() {
        start { b ->
            val now = System.currentTimeMillis()
            b.store.history.add(Entry("https://example.com/archive", "Архивная страница", now - 86_400_000L))
            repeat(540) { i -> b.store.history.add(Entry("https://example.com/articles/${i+1}", "Статья ${i+1}", now + i + 5000)) }
            b.store.history.flushBlocking()
        }
        click("Меню", desc = true)
        click("История")
        compose.waitUntil(15_000) { has("Статья 540") }
        shot("05_history")
        compose.onNode(hasSetTextAction()).performTextInput("Архивная")
        compose.waitUntil(15_000) { has("Архивная страница") }
        shot("06_history_search")
    }
}
