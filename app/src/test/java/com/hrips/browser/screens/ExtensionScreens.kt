package com.hrips.browser.screens

import com.hrips.browser.AdBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.gecko.util.GeckoBundle
import org.mozilla.geckoview.WebExtension
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Меню и страница расширений. Расширения настоящего класса движка, собранные из таких же данных. */
abstract class ExtensionScreens(device: String, private val wide: Boolean) : Tour(device) {
    private fun ext(id: String, name: String, enabled: Boolean = true, builtIn: Boolean = false, options: String? = null, flags: Array<String> = emptyArray()): WebExtension {
        val none = emptyArray<String>()
        val md = GeckoBundle().apply {
            putStringArray("requiredPermissions", arrayOf("tabs", "cookies", "storage"))
            putStringArray("requiredOrigins", arrayOf("<all_urls>"))
            putStringArray("requiredDataCollectionPermissions", none)
            putStringArray("optionalPermissions", arrayOf("clipboardRead"))
            putStringArray("optionalOrigins", none)
            putStringArray("optionalDataCollectionPermissions", none)
            putStringArray("grantedOptionalPermissions", none)
            putStringArray("grantedOptionalOrigins", none)
            putStringArray("grantedOptionalDataCollectionPermissions", none)
            putStringArray("disabledFlags", flags)
            putString("name", name); putString("version", "4.9.1"); putString("description", "Описание расширения $name")
            putBoolean("enabled", enabled); putString("optionsPageURL", options)
            putString("amoListingURL", "https://addons.mozilla.org/addon/x/")
            putBundle("icons", GeckoBundle())
        }
        val b = GeckoBundle().apply {
            putString("locationURI", "file:///x"); putString("webExtensionId", id); putBoolean("isBuiltIn", builtIn); putBundle("metaData", md)
        }
        val c = WebExtension::class.java.declaredConstructors.first { it.parameterCount == 2 }.apply { isAccessible = true }
        val provider = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(c.parameterTypes[0])) { _, _, _ -> null }
        return c.newInstance(provider, b) as WebExtension
    }

    private fun action(e: WebExtension, badge: String?): WebExtension.Action {
        val c = WebExtension.Action::class.java.declaredConstructors.first { it.parameterCount == 3 }.apply { isAccessible = true }
        val b = GeckoBundle().apply { putString("title", e.metaData.name); putString("badgeText", badge); putBoolean("enabled", true) }
        return c.newInstance(1, b, e) as WebExtension.Action
    }

    private fun seed(empty: Boolean = false, developer: Boolean = false, dark: Boolean = false) = start(dark = dark) { b ->
        pageTab("https://ru.wikipedia.org/wiki/Android", "Android — Википедия")
        val x = b.extensions
        val list = listOf(
            ext(AdBlock.EXTENSION_ID, "uBlock Origin", builtIn = true),
            ext("dark@x", "Dark Reader", options = "moz-extension://1/options.html"),
            ext("bit@x", "Bitwarden: менеджер паролей с очень длинным названием"),
            ext("old@x", "Моё расширение", enabled = false, flags = arrayOf("signatureDisabled")),
        )
        x.installed.addAll(if (empty) list.take(1) else list)
        list.take(3).forEachIndexed { i, e -> x.actions[e.id] = action(e, if (i == 0) "27" else null) }
        if (developer) b.store.updateExtDeveloperMode(true)
    }

    private fun openAll() {
        if (wide) { click("Расширения", desc = true); click("Управление расширениями") }
        else { click("Меню", desc = true); click("Расширения"); click("Все настройки расширений") }
    }

    @Test fun e01_menu() {
        seed()
        if (wide) click("Расширения", desc = true) else { click("Меню", desc = true); click("Расширения") }
        assertTrue(has("Dark Reader")); assertTrue(has("addons.mozilla.org"))
        shot("e01_menu")
    }

    @Test fun e02_commands_or_site_menu() {
        seed()
        if (wide) {
            click("Расширения", desc = true)
            click("Действия: Dark Reader", desc = true)
            assertTrue(has("Настройки расширения")); assertTrue(has("Экспорт в файл"))
            shot("e02_commands")
            click("Закрепить на панели")
            assertTrue(browser.extensions.isPinned("dark@x"))
            shot("e02_pinned")
        } else {
            click("Меню сайта", desc = true)
            assertTrue(has("uBlock Origin")); assertFalse(has("Моё расширение"))
            shot("e02_site_menu")
        }
    }

    @Test fun e03_manage() { seed(); openAll(); shot("e03_manage"); click("Dark Reader"); assertTrue(has("Разрешения")); shot("e03_details") }

    @Test fun e04_developer() {
        seed(developer = true); openAll()
        assertTrue(has("Моё расширение"))
        click("Режим разработчика")
        assertFalse(browser.store.extDeveloperMode)
        click("Режим разработчика")
        assertTrue(has("Включить режим разработчика?"))
        shot("e04_warning")
        click("Включить")
        assertTrue(browser.store.extDeveloperMode); assertTrue(has("Загрузить папку"))
        shot("e04_developer")
    }

    @Test fun e05_page_menu() { seed(); openAll(); click("Действия с расширениями", desc = true); shot("e05_page_menu") }

    @Test fun e06_empty_dark() {
        seed(dark = true)
        if (wide) click("Расширения", desc = true) else { click("Меню", desc = true); click("Расширения") }
        shot("e06_dark")
    }

    @Test fun e07_link_needs_gesture_and_store() {
        seed()
        val x = browser.extensions
        val amo = "https://addons.mozilla.org/firefox/downloads/file/1/a.xpi"
        assertFalse(x.handleLink(amo, false, "https://addons.mozilla.org/"))
        assertFalse(x.handleLink(amo, true, "https://evil.test/"))
        assertFalse(x.handleLink("https://evil.test/a.xpi", true, "https://evil.test/"))
        assertTrue(x.handleLink(amo, true, "https://addons.mozilla.org/ru/android/"))
        assertEquals(1, x.installing.count { it == amo })
    }
}

private const val PHONE = "ru-rRU-w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav"
private const val TABLET = "ru-rRU-w1280dp-h800dp-xlarge-long-notround-any-240dpi-keyshidden-nonav"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = PHONE)
class PhoneExtensionScreens : ExtensionScreens("phone", wide = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TABLET)
class TabletExtensionScreens : ExtensionScreens("tablet", wide = true)
