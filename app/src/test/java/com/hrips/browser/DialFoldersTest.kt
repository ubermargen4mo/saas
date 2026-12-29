package com.hrips.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DialFoldersTest {
    private fun e(n: Int, folder: String = "") = Entry("https://$n.test", "$n", n.toLong(), folder)
    private fun List<Entry>.names() = joinToString(" ") { it.title + it.folder }
    private fun key(n: Int) = dialKey(e(n))

    @Test fun twoSitesBecomeFolderInPlaceOfTarget() {
        val list = listOf(e(1), e(2), e(3), e(4))
        val merged = mergeDial(list, key(4), key(2), "a")
        assertEquals("1 2a 4a 3", merged.names())
        val items = dialItems(merged, mapOf("a" to "Работа"))
        assertEquals(listOf("1", "Работа", "3"), items.map { it.title })
        assertEquals("1 2a 4a 3a", mergeDial(merged, key(3), "folder|a", "b").names())
    }

    @Test fun mergeIgnoresItselfFoldersAndUnknown() {
        val list = listOf(e(1), e(2, "a"), e(3, "a"))
        assertEquals(list, mergeDial(list, key(1), key(1), "b"))
        assertEquals(list, mergeDial(list, "folder|a", key(1), "b"))
        assertEquals(list, mergeDial(list, key(1), "нет", "b"))
    }

    @Test fun folderMovesAsOneAndSidesAreRespected() {
        val list = listOf(e(1), e(2, "a"), e(3, "a"), e(4), e(5))
        assertEquals("1 4 2a 3a 5", moveDialItem(list, "folder|a", key(4), after = true).names())
        assertEquals("5 1 2a 3a 4", moveDialItem(list, key(5), key(1), after = false).names())
        assertEquals(list, moveDialItem(list, key(4), "folder|a", after = true))
        assertEquals(list, moveDialItem(list, key(4), key(4), after = true))
    }

    @Test fun takingOutKeepsPlaceAndDissolvesLastPair() {
        val list = listOf(e(1), e(2, "a"), e(3, "a"), e(4, "a"), e(5))
        val out = takeFromFolder(list, e(2, "a"))
        assertEquals("1 3a 4a 2 5", out.names())
        assertEquals("1 4 3 2 5", takeFromFolder(out, e(3, "a")).names())
    }

    @Test fun brokenDataIsRepaired() {
        val split = listOf(e(1, "a"), e(2), e(3, "a"), e(4, "b"))
        assertEquals(listOf(2, 1, 1), dialItems(split, emptyMap()).map { it.entries.size })
        assertEquals("1a 3a 2 4", tidyDial(split).names())
        assertTrue(dialItems(emptyList(), emptyMap()).isEmpty())
    }
}
