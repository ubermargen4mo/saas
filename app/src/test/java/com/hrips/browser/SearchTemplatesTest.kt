package com.hrips.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTemplatesTest {
    private fun ok(raw: String) = checkTemplate(raw) as TemplateCheck.Ready
    private fun wrong(raw: String) = assertTrue(raw, checkTemplate(raw) is TemplateCheck.Wrong)

    @Test fun placeholderIsKept() {
        assertEquals(TemplateCheck.Ready("https://site.ru/s?q=%s&x=1", "site.ru", null), checkTemplate(" https://site.ru/s?q=%s&x=1 "))
        assertEquals("https://site.ru/find/%s", ok("site.ru/find/%s").template)
        assertEquals("https://site.ru/?q=%s", ok("https://site.ru/?q={searchTerms}").template)
        assertEquals("http://192.168.1.5:8080/search?q=%s", ok("192.168.1.5:8080/search?q=%s").template)
    }

    @Test fun queryPlaceIsFoundInResultsAddress() {
        assertEquals(TemplateCheck.Ready("https://www.youtube.com/results?search_query=%s", "www.youtube.com", "search_query"), checkTemplate("https://www.youtube.com/results?search_query=panda"))
        assertEquals("https://site.ru/s?page=2&q=%s", ok("https://site.ru/s?page=2&q=%D0%BF%D0%B0%D0%BD%D0%B4%D0%B0#top").template)
        assertEquals("https://site.ru/s?slovo=%s", ok("https://site.ru/s?slovo=тест").template)
    }

    @Test fun badAddressesAreExplained() {
        listOf("", "просто слова", "https://site.ru", "https://site.ru/search?q=", "https://site.ru/s?a=1&b=2", "https://%s.site.ru/", "ftp://site.ru/?q=%s", "javascript:alert(%s)", "file:///sdcard/%s").forEach(::wrong)
    }

    @Test fun queryIsReadBack() {
        assertEquals("рецепт борща", queryFromUrl("https://site.ru/s?q=%s", "https://www.site.ru/s?x=1&q=%D1%80%D0%B5%D1%86%D0%B5%D0%BF%D1%82+%D0%B1%D0%BE%D1%80%D1%89%D0%B0"))
        assertEquals("c++", queryFromUrl("https://site.ru/find/%s", "https://site.ru/find/c++"))
        assertEquals("panda", queryFromUrl("https://site.ru/s?q=site:x.ru%20%s", "https://site.ru/s?q=site:x.ru%20panda"))
        assertEquals("panda", queryFromUrl("https://www.youtube.com/results?search_query=%s", "https://m.youtube.com/results?search_query=panda"))
        assertNull(queryFromUrl("https://site.ru/s?q=%s", "https://site.ru/other?q=x"))
        assertNull(queryFromUrl("https://site.ru/s?q=%s", "https://evil.ru/s?q=x"))
        assertNull(queryFromUrl("https://site.ru/s?q=%s", "https://site.ru/s?q="))
        assertNull(queryFromUrl("https://site.ru/%s", "https://site.ru/a/b"))
    }

    @Test fun nameComesFromHost() {
        assertEquals("Rutube", nameFromHost("www.rutube.ru"))
        assertEquals("Brave", nameFromHost("search.brave.com"))
        assertEquals("192.168.1.5", nameFromHost("192.168.1.5"))
    }
}
