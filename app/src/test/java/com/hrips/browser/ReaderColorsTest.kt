package com.hrips.browser

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReaderColorsTest {
    @Test fun autoFollowsTheAppAndTheRestDoNot() {
        assertEquals(Color.White, readerPaper("auto", dark = false))
        assertEquals(ReaderDark, readerPaper("auto", dark = true))
        for (dark in listOf(false, true)) {
            assertEquals(Color.White, readerPaper("light", dark))
            assertEquals(ReaderSepia, readerPaper("sepia", dark))
            assertEquals(ReaderDark, readerPaper("dark", dark))
        }
    }

    /** Шапка сливается с листом, только пока её цвет совпадает с фоном в стилях читалки. */
    @Test fun colorsMatchTheReaderStyles() {
        val css = File("src/main/assets/reader/content.js").readText()
        fun hex(c: Color) = "#%06x".format(c.toArgb() and 0xFFFFFF)
        assertTrue(css.contains("[data-theme=sepia]{--bg:${hex(ReaderSepia)};"))
        assertTrue(css.contains("[data-theme=dark]{--bg:${hex(ReaderDark)};"))
        assertTrue(css.contains("[data-theme=auto]{--bg:${hex(ReaderDark)};"))
        assertTrue(css.contains("  --bg:#fff;"))
    }
}
