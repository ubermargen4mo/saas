package com.hrips.browser

import androidx.compose.ui.geometry.Rect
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

    @Test fun startPageBlockNeverOverflows() {
        assertEquals(0f, startDrop(400f, 500f), 0f)
        assertTrue(startDrop(700f, 300f) in 100f..180f)
        assertEquals(180f, startDrop(4000f, 300f), 0f)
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
