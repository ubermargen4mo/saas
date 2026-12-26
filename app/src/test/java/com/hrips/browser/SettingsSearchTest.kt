package com.hrips.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {
    private fun titles(q: String) = findSettings(q).map { it.title }

    @Test fun titleMatchesComeFirst() {
        assertEquals("Защищённый DNS (DoH)", titles("dns").first())
        assertEquals("Оформление", titles("тема").first { it == "Оформление" })
    }

    @Test fun wordsInAnyOrderAndWithoutYo() {
        assertEquals(listOf("Строгая защита"), titles("отпечатки строгая"))
        assertTrue("Оформление" in titles("темная"))
        assertTrue("Защищённый DNS (DoH)" in titles("ЗАЩИЩЕННЫЙ"))
    }

    @Test fun emptyAndUnknownFindNothing() {
        assertTrue(titles("   ").isEmpty())
        assertTrue(titles("креветка").isEmpty())
    }

    @Test fun titlesAreUnique() {
        assertEquals(settingsIndex.size, settingsIndex.map { it.title }.toSet().size)
    }

    @Test fun everyPageIsFound() {
        assertEquals(SettingsPage.entries.toSet(), settingsIndex.map { it.page }.toSet())
    }
}
