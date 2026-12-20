package com.hrips.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperAndPromptsTest {
    @Test fun phonePortraitKeepsFullHeightStripLeftOfCentre() {
        // Телефон 1080×2340: картинка не увеличивается при декодировании, вырезается вертикальная полоса.
        val c = coverCrop(3412, 1920, 1080, 2340, -0.12f, 0.25f)
        assertEquals(CoverCrop(3412, 1920, 1111, 0, 1997, 1920), c)
    }

    @Test fun tabletLandscapeDecodesSmallerAndTrimsSides() {
        val c = coverCrop(3412, 1920, 1280, 800, -0.12f, 0.25f)
        assertEquals(CoverCrop(1422, 800, 62, 0, 1342, 800), c)
    }

    @Test fun cropAlwaysMatchesWindowAspectAndStaysInside() {
        val windows = listOf(1080 to 2400, 2400 to 1080, 1600 to 2560, 2560 to 1600, 720 to 1600, 3840 to 2160, 1 to 1)
        for ((w, h) in windows) for (bx in listOf(-1f, -0.12f, 0f, 1f)) for (by in listOf(-1f, 0.25f, 1f)) {
            val c = coverCrop(3412, 1920, w, h, bx, by)
            assertTrue(c.left >= 0 && c.top >= 0 && c.right <= c.targetW && c.bottom <= c.targetH)
            assertTrue(c.targetW <= 3412 && c.targetH <= 1920)
            val want = w.toFloat() / h
            val got = c.width.toFloat() / c.height
            assertTrue("$w×$h: $got vs $want", kotlin.math.abs(got - want) / want < 0.01f || c.width <= 2 || c.height <= 2)
        }
    }

    @Test fun hexColors() {
        assertEquals(0x3366FF, parseHexColor("#3366ff"))
        assertEquals(0x3366FF, parseHexColor("36F"))
        assertEquals(0x0A0B0C, parseHexColor("  #0a0b0c "))
        assertNull(parseHexColor("#12345"))
        assertNull(parseHexColor("#GGGGGG"))
        assertEquals("#00a0ff", formatHex(0x00A0FF))
        assertEquals("#000000", formatHex(0))
        assertEquals("#ffffff", formatHex(-1))
    }

    @Test fun pickRowsGroupsAndFilters() {
        val items = listOf(
            PickItem("h1", "Фрукты", enabled = true, selected = false, header = true),
            PickItem("a", "Яблоко", enabled = true, selected = false, header = false),
            PickItem("b", "Груша", enabled = true, selected = true, header = false),
            PickItem("h2", "Овощи", enabled = true, selected = false, header = true),
            PickItem("c", "Огурец", enabled = true, selected = false, header = false),
        )
        val all = pickRows(items, "")
        assertEquals(5, all.size)
        val pear = all[2] as PickRow.Option
        assertEquals(1, pear.index)
        assertEquals(2, pear.count)
        val found = pickRows(items, "гру")
        assertEquals(1, found.size)
        assertEquals("b", (found[0] as PickRow.Option).item.id)
        assertTrue(pickRows(items, "слива").isEmpty())
    }

    @Test fun phoneFitsFiveShortcutsByDefault() {
        val g = dialGrid(411f - 32f, wide = false, cols = DIAL_PHONE_DEFAULT_COLS, size = DIAL_MEDIUM)
        assertEquals(5, g.cols)
        assertEquals(52f, g.tileDp, 0.01f)
        // Узкий телефон 360 dp: те же 5 в ряд, значок чуть ужимается, подпись мельче.
        val narrow = dialGrid(360f - 32f, wide = false, cols = 5, size = DIAL_MEDIUM)
        assertEquals(5, narrow.cols)
        assertTrue(narrow.tileDp <= 52f && narrow.compact)
    }

    @Test fun dialColumnsNeverSqueezeBelowMinimum() {
        assertEquals(6, dialGrid(379f, wide = false, cols = 6, size = DIAL_LARGE).cols)
        assertEquals(5, dialGrid(328f, wide = false, cols = 6, size = DIAL_SMALL).cols)
        assertTrue(dialGrid(200f, wide = false, cols = 6, size = DIAL_LARGE).tileDp >= 36f)
    }

    @Test fun tabletAutoAndFixedColumns() {
        val auto = dialGrid(848f, wide = true, cols = DIAL_AUTO, size = DIAL_MEDIUM)
        assertEquals(8, auto.cols)
        assertEquals(72f, auto.tileDp, 0.01f)
        assertEquals(5, dialGrid(848f, wide = true, cols = 5, size = DIAL_LARGE).cols)
        assertEquals(84f, dialGrid(848f, wide = true, cols = 5, size = DIAL_LARGE).tileDp, 0.01f)
    }

    @Test fun unknownDialPrefsFallBack() {
        assertEquals(DIAL_PHONE_DEFAULT_COLS, dialColsOrDefault(9, tablet = false))
        assertEquals(DIAL_AUTO, dialColsOrDefault(3, tablet = true))
        assertEquals(7, dialColsOrDefault(7, tablet = true))
    }
}
