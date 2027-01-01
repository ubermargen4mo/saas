package com.hrips.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SearchEnginesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = context.getSharedPreferences("hrips", Context.MODE_PRIVATE)
    private fun engine(id: String) = SearchEngines.ready(id)!!

    @Before @After fun reset() {
        prefs.edit().clear().commit()
        SearchEngines.all = SearchEngines.standard
        SearchEngines.current = SearchEngines.standard[0]
    }

    @Test fun oldChoiceSurvivesUpdate() {
        prefs.edit().putString("engine", "Bing").commit()
        Store(context)
        assertEquals("Bing", SearchEngines.current.name)
        assertEquals(SearchEngines.standard, SearchEngines.all)
    }

    /** Поиск ушёл из начального списка и даже из готовых, но он был основным: после обновления он на месте. */
    @Test fun oldChoiceOutsideTheNewListSurvivesUpdate() {
        for (id in listOf("Википедия", "Qwant", "Ответы Mail.ru")) {
            reset()
            prefs.edit().putString("engine", id).commit()
            Store(context)
            assertEquals(id, SearchEngines.current.name)
            assertEquals(SearchEngines.standard.map { it.id } + id, SearchEngines.all.map { it.id })
            SearchEngines.all = SearchEngines.standard
            val again = Store(context)
            assertEquals(id, SearchEngines.current.name)
            again.removeEngine(SearchEngines.current)
            Store(context)
            assertEquals(SearchEngines.standard, SearchEngines.all)
        }
    }

    @Test fun baseListIsShort() {
        assertEquals(listOf("Яндекс", "Google", "Bing", "DuckDuckGo"), SearchEngines.standard.map { it.name })
        assertEquals("YouTube", SearchEngines.extra.first().name)
    }

    @Test fun customEngineIsSavedEditedAndRemoved() {
        val store = Store(context)
        val mine = store.addEngine("Кулинария", "https://eda.ru/s?q=%s")
        store.setSearchEngine(mine)
        store.editEngine(mine, "Еда", "https://eda.ru/find/%s")
        assertEquals("https://eda.ru/find/%D0%B1%D0%BE%D1%80%D1%89%20c%2B%2B", SearchEngines.current.searchUrl("борщ c++"))

        SearchEngines.all = SearchEngines.standard
        val again = Store(context)
        assertEquals("Еда", SearchEngines.current.name)
        assertEquals(mine.id, SearchEngines.all.last().id)

        val undo = again.removeEngine(SearchEngines.current)!!
        assertEquals("Яндекс", SearchEngines.current.name)
        assertNull(SearchEngines.byId(mine.id))
        undo()
        assertEquals("Еда", SearchEngines.current.name)
    }

    @Test fun lastEngineStaysAndPhotoSearchWorksWithoutGoogle() {
        val store = Store(context)
        SearchEngines.standard.dropLast(1).forEach { assertNotNull(store.removeEngine(it)) }
        assertNull(store.removeEngine(SearchEngines.all.single()))
        Store(context)
        assertEquals("DuckDuckGo", SearchEngines.current.name)
        assertEquals("Google", ImageSearch.effectiveEngine(SearchEngines.current).name)
    }

    @Test fun brokenListFallsBack() {
        for (bad in listOf("", "[]", "{", "[\"Нет такого\"]", "[{\"id\":\"x\",\"n\":\"X\",\"u\":\"javascript:%s\"}]")) assertEquals(SearchEngines.standard, enginesFromJson(bad))
    }

    @Test fun pageShowsTheEngineItWasFoundWith() {
        SearchEngines.standard.forEach { e ->
            val (found, q) = parseSearch(e.searchUrl("рецепт борща"))!!
            assertEquals(e.name, found.name)
            assertEquals("рецепт борща", q)
        }
        SearchEngines.all = SearchEngines.standard + SearchEngines.extra
        assertEquals("Википедия", parseSearch("https://ru.m.wikipedia.org/w/index.php?search=x")!!.first.name)
        SearchEngines.extra.forEach { e ->
            val (found, q) = parseSearch(e.searchUrl("c++ панда"))!!
            assertEquals(e.name, found.name)
            assertEquals("c++ панда", q)
        }
        assertEquals("Яндекс", parseSearch("https://yandex.ru/search/?text=x&lr=213")!!.first.name)
    }

    @Test fun pictureGoesToTheGivenEngine() {
        val picture = "https://site.ru/a.jpg?w=1&h=2"
        assertTrue(ImageSearch.byUrl(engine("Яндекс"), picture).startsWith("https://yandex.ru/images/search?rpt=imageview&url=https%3A%2F%2Fsite.ru"))
        assertTrue(ImageSearch.byUrl(engine("Bing"), picture).startsWith("https://www.bing.com/images/"))
        assertTrue(ImageSearch.byUrl(engine("Google"), picture).startsWith("https://lens.google.com/"))
        assertTrue(ImageSearch.byUrl(engine("DuckDuckGo"), picture).startsWith("https://lens.google.com/"))
        assertTrue(ImageSearch.supports(customEngine("c", "Мой Яндекс", "https://yandex.ru/search/?lr=2&text=%s")))
        assertFalse(ImageSearch.supports(engine("Маркет")))
    }
}
