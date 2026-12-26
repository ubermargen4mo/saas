package com.hrips.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NavBarAndTabsTest {
    @Test fun titleStaysCentredWhateverTheButtons() {
        assertEquals(360 - 2 * (96 + 8), centredTitleWidth(360, lead = 44, trail = 96, gap = 8))
        assertEquals(360 - 2 * (44 + 8), centredTitleWidth(360, lead = 44, trail = 0, gap = 8))
        assertEquals(0, centredTitleWidth(120, lead = 44, trail = 144, gap = 8))
    }

    @Test fun titlesHandOver() {
        assertEquals(1f, largeTitleAlpha(0f), 0f)
        assertEquals(0f, smallTitleAlpha(0f), 0f)
        assertEquals(0f, largeTitleAlpha(1f), 0f)
        assertEquals(1f, smallTitleAlpha(1f), 0.001f)
        for (i in 0..100) assertTrue("$i", smallTitleAlpha(i / 100f) + largeTitleAlpha(i / 100f) <= 1.001f)
    }

    private data class T(val id: Int, val group: String, val pinned: Boolean = false)

    @Test fun closeOthersKeepsPinnedAndOtherGroups() {
        val keep = T(2, "a")
        val tabs = listOf(T(1, "a"), keep, T(3, "a", pinned = true), T(4, "b"), T(5, "a"))
        val doomed = othersToClose(tabs, keep, { it.group == keep.group }, { it.pinned })
        assertEquals(listOf(1, 5), doomed.map { it.id })
        assertTrue(othersToClose(listOf(keep), keep, { true }, { false }).isEmpty())
    }
}
