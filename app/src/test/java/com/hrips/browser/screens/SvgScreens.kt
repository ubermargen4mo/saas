package com.hrips.browser.screens

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hrips.browser.Browser
import com.hrips.browser.ContextInfo
import io.mockk.every
import io.mockk.mockk
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.ContentDelegate.ContextElement
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Удержание SVG: сеть подменена файлом из ресурсов, загрузка, декодер и меню настоящие. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "ru-rRU-w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav")
class SvgScreens : Tour("phone") {
    private val icon = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M14.5 4h-5L7 7H4a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2h-3l-2.5-3z"/><circle cx="12" cy="13" r="3"/></svg>"""

    private fun field(target: Any, name: String) = target.javaClass.getDeclaredField(name).apply { isAccessible = true }

    private fun serve(b: Browser, bytes: ByteArray, type: String, signedIn: Boolean = false) {
        val executor = mockk<GeckoWebExecutor>(relaxed = true)
        every { executor.fetch(any<WebRequest>(), any()) } answers {
            val request = firstArg<WebRequest>()
            val anonymous = secondArg<Int>() == GeckoWebExecutor.FETCH_FLAGS_ANONYMOUS
            val status = if (signedIn && anonymous) 403 else 200
            GeckoResult.fromValue(WebResponse.Builder(request.uri).statusCode(status).header("Content-Type", type).body(bytes.inputStream()).build())
        }
        val engine = field(b, "engine").get(b)!!
        field(engine, "executor\$delegate").set(engine, lazyOf(executor))
    }

    private fun hold(b: Browser, page: String, src: String, alt: String) {
        val tab = pageTab(page, alt)
        setState(tab, "boundSession", mockk<GeckoSession>(relaxed = true))
        b.contextMenu = ContextInfo(null, src, ContextElement.TYPE_IMAGE, null, alt, page)
    }

    private fun loaded(text: String) {
        repeat(60) { if (!has(text)) { Thread.sleep(100); settle() } }
        check(has(text)) { "нет «$text»" }
    }

    @Test fun svgFromSite() {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/picture.svg")).use { it.readBytes() }
        start { b ->
            serve(b, bytes, "image/svg+xml")
            hold(b, "https://example.org/pandas", "https://example.org/panda.svg", "Панда в бамбуке")
        }
        loaded("SVG · 640 × 480")
        check(has("Сохранить") && has("Копировать"))
        shot("svg_menu")
        compose.onNodeWithContentDescription("Панда в бамбуке", substring = true).performClick()
        settle()
        compose.onNodeWithContentDescription("К действиям").assertIsDisplayed()
        shot("svg_viewer")
    }

    @Test fun svgBehindSignInAndWrongType() {
        val bytes = requireNotNull(javaClass.getResourceAsStream("/picture.svg")).use { it.readBytes() }
        start { b ->
            serve(b, bytes, "text/plain", signedIn = true)
            hold(b, "https://example.org/private", "https://example.org/panda.svg", "Панда")
        }
        loaded("SVG · 640 × 480")
    }

    @Test fun blackInlineIconStaysVisibleInDarkTheme() {
        start(dark = true) { b -> hold(b, "https://example.org/icons", "data:image/svg+xml," + Uri.encode(icon), "Камера") }
        loaded("SVG · 24 × 24")
        check(has("Сохранить") && !has("Адрес"))
        shot("svg_icon_dark")
        click("Сохранить")
        settle()
        compose.runOnIdle {
            val p = browser.downloads.pending.single()
            check(p.name.endsWith(".svg") && p.mime == "image/svg+xml") { "${p.name} ${p.mime}" }
        }
    }
}
