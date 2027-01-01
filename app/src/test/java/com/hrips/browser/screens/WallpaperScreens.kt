package com.hrips.browser.screens

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollTo
import com.hrips.browser.WALLPAPER_CUSTOM
import com.hrips.browser.WallpaperArt
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Карточка «Обои» во «Внешнем виде»: без фото, со своим фото, светлая и тёмная тема. */
abstract class WallpaperScreens(device: String, private val wide: Boolean) : Tour(device) {
    private fun look(dark: Boolean, photo: Boolean = false, seed: Int? = null) {
        start(dark = dark) { b -> seed?.let(b.store::updateThemeSeed) }
        if (photo) {
            val bytes = requireNotNull(javaClass.getResourceAsStream("/glass-cover.jpg")).use { it.readBytes() }
            setState(app.wallpaper, "custom", WallpaperArt(BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap(), bright = false))
            app.wallpaper.select(WALLPAPER_CUSTOM)
        }
        if (wide) click("Инструменты", desc = true) else click("Меню", desc = true)
        click("Настройки")
        click("Внешний вид")
        check(!has("Без обоев"))
        // Прокрутка чуть дальше карточки, чтобы она была на экране целиком.
        compose.onAllNodesWithText("Размер значков", useUnmergedTree = true)[0].performScrollTo()
        Thread.sleep(1500)
        settle()
    }

    @Test fun light() { look(dark = false); shot("wallpaper_light") }
    @Test fun dark() { look(dark = true); shot("wallpaper_dark") }
    /** Плитка «Своё фото» следует за цветом темы. */
    @Test fun green() { look(dark = false, seed = 0xFF3C7A3F.toInt()); shot("wallpaper_green") }
    @Test fun orangeDark() { look(dark = true, seed = 0xFFC9622A.toInt()); shot("wallpaper_orange_dark") }
    @Test fun photo() { look(dark = false, photo = true); shot("wallpaper_photo") }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "ru-rRU-w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav")
class PhoneWallpaperScreens : WallpaperScreens("phone", wide = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "ru-rRU-w1280dp-h800dp-xlarge-long-notround-any-240dpi-keyshidden-nonav")
class TabletWallpaperScreens : WallpaperScreens("tablet", wide = true)
