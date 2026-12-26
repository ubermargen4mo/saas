package com.hrips.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarExtrasTest {
    private val pages = listOf(
        "about:blank" to "",
        "https://a.ru/" to "А",
        "https://b.ru/" to "Б",
        "https://c.ru/" to "В",
        "https://d.ru/" to "Г",
    )

    @Test fun backListStartsWithNearestPage() {
        assertEquals(listOf(2, 1), pageSteps(pages, 3, forward = false).map { it.index })
        assertEquals(listOf("Б", "А"), pageSteps(pages, 3, forward = false).map { it.title })
    }

    @Test fun forwardListKeepsEngineIndex() {
        assertEquals(listOf(2, 3, 4), pageSteps(pages, 1, forward = true).map { it.index })
        assertTrue(pageSteps(pages, 4, forward = true).isEmpty())
    }

    @Test fun brokenIndexGivesNothing() {
        assertTrue(pageSteps(pages, -1, forward = false).isEmpty())
        assertTrue(pageSteps(pages, 9, forward = false).isEmpty())
        assertTrue(pageSteps(emptyList(), 0, forward = true).isEmpty())
    }

    private fun find(q: String) = tabMatches(pages.drop(1), q, { it.second }, { it.first })

    @Test fun tabsMatchByAddressAndTitleButNotByScheme() {
        assertEquals(listOf("https://b.ru/"), find("b.ru").map { it.first })
        assertTrue(find("https").isEmpty())
        assertTrue(find("b").isEmpty())
        assertEquals(3, find("ru").size)
    }
}
