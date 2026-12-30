package com.hrips.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentDownloadsTest {
    private fun recent(vararg items: String) = recentDownloads(items.toList(), 3) { it.startsWith("run") }

    @Test fun runningGoFirstAndTheRestFillsUp() = assertEquals(listOf("run1", "a", "b"), recent("a", "b", "run1", "c"))

    @Test fun runningAreNeverCut() = assertEquals(listOf("run1", "run2", "run3", "run4"), recent("a", "run1", "run2", "run3", "run4"))
}
