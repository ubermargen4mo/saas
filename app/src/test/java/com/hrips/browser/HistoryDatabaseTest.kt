package com.hrips.browser

import android.app.Application
import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HistoryDatabaseTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val legacy get() = context.getSharedPreferences("history-test-lists", Context.MODE_PRIVATE)
    private val older get() = context.getSharedPreferences("history-test-settings", Context.MODE_PRIVATE)
    private lateinit var db: HistoryDatabase

    @Before fun setUp() {
        context.deleteDatabase("history.sqlite")
        legacy.edit().clear().commit()
        older.edit().clear().commit()
        db = open()
    }

    @After fun tearDown() { db.close() }

    private fun open() = HistoryDatabase(context, legacy, older) {
        (legacy.getString("history", null) ?: older.getString("history", null))?.let { url ->
            listOf(Entry(url, "Старый сайт", 1L))
        }.orEmpty()
    }

    @Test fun keepsMoreThan500VisitsAndSearchesPastFirstPage() = runBlocking {
        db.add(Entry("https://example.com/old?x=10%", "ЁЖИК", 100L))
        repeat(560) { db.add(Entry("https://example.com/repeated", "Повтор", 200L)) }
        assertEquals(561, db.count())
        val ids = mutableListOf<Long>()
        var after: Visit? = null
        do {
            val page = db.page("", null, null, after)
            ids += page.map { it.id }
            after = page.lastOrNull()
        } while (page.size == HistoryDatabase.PAGE_SIZE)
        assertEquals(561, ids.distinct().size)
        assertEquals(ids.sortedDescending(), ids)
        assertEquals("ЁЖИК", db.page("ёжик 10%", null, null, null).single().entry.title)
        assertEquals("https://example.com/old?x=10%", db.topHit("ёжик", false)?.url)
        assertTrue(db.page("%_", null, null, null).isEmpty())
    }

    @Test fun migratesOnceAndDoesNotRestoreClearedVisits() = runBlocking {
        older.edit().putString("history", "https://legacy.example/").commit()
        assertEquals(1, db.count())
        assertFalse(older.contains("history"))
        db.clear()
        assertEquals(0, db.count())
        db.close()
        // Simulate a crash after SQLite commits but before the old preferences are removed.
        legacy.edit().putString("history", "https://legacy.example/").commit()
        db = open()
        assertEquals(0, db.count())
        assertFalse(legacy.contains("history"))
    }

    @Test fun deletingOneVisitKeepsOtherVisitsToSameAddress() = runBlocking {
        db.add(Entry("https://example.com/", "Первый", 100L))
        db.add(Entry("https://example.com/", "Второй", 100L))
        val page = db.page("", null, null, null)
        assertEquals(listOf("Второй", "Первый"), page.map { it.entry.title })
        db.remove(page.first().id)
        assertEquals("Первый", db.page("", null, null, null).single().entry.title)
    }
}
