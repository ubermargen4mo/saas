package com.hrips.browser

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Test

class HeaderGlassTest {
    @Test fun headerBlurHidesTextAndIsRenderedSmall() {
        assertEquals(HEADER_MIN_BLUR, headerGlassStyle(GlassStyle(enabled = true)).blurDp)
        assertEquals(24, headerGlassStyle(GlassStyle(enabled = true, blurDp = 24)).blurDp)
        for (density in listOf(1.5f, 2f, 2.5f, 3f)) assertTrue(FrostSpec.of(HEADER_MIN_BLUR * density)!!.scale <= 0.5f)
    }

    @Test fun oneFrostCoversTheWholeStrip() {
        val page = Rect(0f, 0f, 2400f, 1500f)
        val strip = Rect(0f, 0f, 2400f, 236f)
        val area = frostBounds(listOf(strip), page, 60f)!!
        assertEquals(Rect(0f, 0f, 2400f, 296f), area)
        // Страница начинается под шапкой: размывать нечего.
        assertNull(frostBounds(listOf(strip), Rect(0f, 600f, 2400f, 1500f), 60f))
    }

    /** Строка поиска по странице висит под шапкой: размытие должно дотянуться и до неё. */
    @Test fun frostReachesTheFindBarBelowTheStrip() {
        val page = Rect(0f, 0f, 2400f, 1500f)
        val strip = Rect(0f, 0f, 2400f, 236f)
        val find = Rect(800f, 250f, 1600f, 338f)
        assertEquals(Rect(0f, 0f, 2400f, 398f), frostBounds(listOf(find, strip), page, 60f))
    }

    /** Открытый поиск светлый ровно тогда, когда светлая сама строка адреса. */
    @Test fun searchFollowsTheBar() {
        val sites = listOf(0xFFFFFFFF, 0xFF15171C, 0xFFFFDD2D, 0xFF1F6FEB, 0xFF808080, 0xFFB00020).map { Color(it) }
        for (site in sites) {
            assertEquals(siteCapsule(site).second.luminance() < 0.1f, siteIsLight(site, glass = false, top = false))
        }
        assertTrue(siteIsLight(Color.White, glass = true, top = true))
        assertFalse(siteIsLight(Color(0xFF15171C), glass = false, top = true))
    }

    /** Кнопки внутри строки меньше неё, а поле вокруг них одинаковое. */
    @Test fun chipsFitTheirBar() {
        for (bar in listOf(36.dp, HeaderBar, HripsLayout.BarHeight, 70.dp)) {
            assertTrue(HripsLayout.chip(bar) < bar)
            assertEquals(bar.value, HripsLayout.chip(bar).value + 2 * HripsLayout.chipInset(bar).value, 0.01f)
        }
    }

    @Test fun devicesFitTheCardAtAnyWidth() {
        for (w in listOf(240f, 320f, 380f, 520f, 900f)) {
            val h = heroSizes(w)
            assertTrue(h.width <= w + 0.01f)
            assertEquals(h.width, h.phoneX + h.phoneW, 0.01f)
            assertTrue(h.tabletH < h.height && h.phoneH < h.tabletH)
            assertTrue(h.phoneX > h.tabletW / 2f)
        }
    }
}
