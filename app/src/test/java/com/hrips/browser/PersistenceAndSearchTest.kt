package com.hrips.browser

import org.junit.Assert.*
import org.junit.Test

class PersistenceAndSearchTest {
    private fun snap(n: Int, size: Int) = TabSnap("https://test/$n", "$n", "x".repeat(size), "$n")

    @Test fun budgetUsesUtf8AndJsonEscapes() {
        assertEquals(18, escapedSize("я🧩\n\"\\\u0000"))
        assertEquals(12, escapedSize("\u2028\u2029"))
    }

    @Test fun preserveSelectedPageWhenBudgetIsLow() {
        val tabs = listOf(snap(1, 500), snap(2, 900), snap(3, 400))
        val fit = fitTabStates(tabs, 1, 1700)
        assertNotNull(fit[1]); assertNull(fit[0]); assertNotNull(fit[2])
        assertTrue(tabs.all { it.state != null })
    }

    @Test fun oversizedActivePageDoesNotEvictEveryOtherState() {
        val tabs = listOf(snap(1, 200), snap(2, 2500), snap(3, 200))
        val fit = fitTabStates(tabs, 1, 1100)
        assertNotNull(fit[0]); assertNull(fit[1]); assertNotNull(fit[2])
        assertTrue(fitTabStates(tabs, 0, 1).all { it == null })
    }

    @Test fun preserveAllWhenTheyFit() {
        val tabs = List(100) { snap(it, 32) }
        assertEquals(tabs.map { it.state }, fitTabStates(tabs, 77, 64_000))
    }

    @Test fun remoteSuggestionsAreNotForAddressesOrPrivateText() {
        assertTrue(shouldSuggest("как приготовить суп", null, true, false))
        assertFalse(shouldSuggest("как приготовить суп", null, true, true))
        assertFalse(shouldSuggest("очки", null, false, false))
        assertFalse(shouldSuggest("a.ru", AddressInput.Url("https://a.ru"), true, false))
        for (q in listOf("", "a", "x@foo.test", "https://foo.test/", "новая\nстрока", "a".repeat(257))) {
            assertFalse(q, shouldSuggest(q, null, true, false))
        }
    }
}
