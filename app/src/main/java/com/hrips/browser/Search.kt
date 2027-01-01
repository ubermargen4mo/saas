package com.hrips.browser

import androidx.core.net.toUri
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Источник поиска. [template] - адрес с [QUERY_SLOT] на месте запроса.
 * [id] готового источника совпадает с прежним сохранённым именем, поэтому выбор пользователя переживает обновление.
 */
class SearchEngine(
    val name: String,
    val template: String,
    val suggest: String,
    val host: String,
    val color: Long,
    val id: String = name,
    val custom: Boolean = false,
) {
    fun searchUrl(text: String): String = fillTemplate(template, Uri.encode(text))
}

private val LOGO_COLORS = longArrayOf(0xFF3F6FD8, 0xFF2E8B6F, 0xFFB4552D, 0xFF7A57C2, 0xFFB03A68, 0xFF4F7A28, 0xFF1F7F95, 0xFF8A6A1F)

internal fun customEngine(id: String, name: String, template: String): SearchEngine {
    val host = templateHost(template)
    return SearchEngine(name, template, "", host, LOGO_COLORS[(host.hashCode() and Int.MAX_VALUE) % LOGO_COLORS.size], id, custom = true)
}

object SearchEngines {
    /** Стоят в списке с самого начала. */
    val standard = listOf(
        SearchEngine("Яндекс", "https://yandex.ru/search/?text=%s", "https://suggest.yandex.ru/suggest-ff.cgi?uil=ru&part=", "ya.ru", 0xFFFC3F1D),
        SearchEngine("Google", "https://www.google.com/search?q=%s", "https://suggestqueries.google.com/complete/search?client=firefox&q=", "www.google.com", 0xFF4285F4),
        SearchEngine("Bing", "https://www.bing.com/search?q=%s", "https://api.bing.com/osjson.aspx?query=", "www.bing.com", 0xFF008373),
        SearchEngine("DuckDuckGo", "https://duckduckgo.com/?q=%s", "https://duckduckgo.com/ac/?type=list&q=", "duckduckgo.com", 0xFFDE5833),
    )

    /** Добавляются в одно нажатие. */
    val extra = listOf(
        SearchEngine("YouTube", "https://www.youtube.com/results?search_query=%s", "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=", "www.youtube.com", 0xFFE53935),
        SearchEngine("Rutube", "https://rutube.ru/search/?query=%s", "", "rutube.ru", 0xFF14191F),
        SearchEngine("Википедия", "https://ru.wikipedia.org/w/index.php?search=%s", "https://ru.wikipedia.org/w/api.php?action=opensearch&limit=8&search=", "ru.wikipedia.org", 0xFF5F6368),
        SearchEngine("GitHub", "https://github.com/search?q=%s", "", "github.com", 0xFF24292F),
        SearchEngine("Маркет", "https://market.yandex.ru/search?text=%s", "", "market.yandex.ru", 0xFFE0A800),
        SearchEngine("Ozon", "https://www.ozon.ru/search/?text=%s", "", "www.ozon.ru", 0xFF005BFF),
        SearchEngine("Wildberries", "https://www.wildberries.ru/catalog/0/search.aspx?search=%s", "", "www.wildberries.ru", 0xFFA73AFD),
        SearchEngine("Brave", "https://search.brave.com/search?q=%s", "https://search.brave.com/api/suggest?q=", "search.brave.com", 0xFFFB542B),
        SearchEngine("Startpage", "https://www.startpage.com/do/search?q=%s", "https://www.startpage.com/osuggestions?q=", "www.startpage.com", 0xFF4A5CE8),
    )

    /** Больше не предлагаются, но у тех, кто ими пользуется, продолжают работать. */
    private val retired = listOf(
        SearchEngine("Ecosia", "https://www.ecosia.org/search?q=%s", "https://ac.ecosia.org/autocomplete?type=list&q=", "www.ecosia.org", 0xFF3F8F3B),
        SearchEngine("Qwant", "https://www.qwant.com/?q=%s", "https://api.qwant.com/api/suggest/?client=opensearch&q=", "www.qwant.com", 0xFF2B5BE0),
        SearchEngine("Ответы Mail.ru", "https://otvet.mail.ru/search/%s", "", "otvet.mail.ru", 0xFF005FF9),
        SearchEngine("Хабр", "https://habr.com/ru/search/?q=%s", "", "habr.com", 0xFF65A3BE),
        SearchEngine("Reddit", "https://www.reddit.com/search/?q=%s", "", "www.reddit.com", 0xFFFF4500),
    )

    /** Полноценные поисковики узнаются по сайту, остальные по точному адресу поиска. */
    internal val bySite = standard + (extra + retired).filter { it.id in setOf("Википедия", "Startpage", "Ecosia", "Qwant", "Ответы Mail.ru") }

    val google = standard.first { it.id == "Google" }

    /** Источники пользователя в порядке показа. Пустым не бывает. */
    var all by mutableStateOf(standard)
        internal set
    var current by mutableStateOf(standard[0])

    fun ready(id: String): SearchEngine? = (standard + extra + retired).firstOrNull { it.id == id }
    fun byId(id: String): SearchEngine? = all.firstOrNull { it.id == id }
}

/** Строка списка в настройках: готовый источник хранится одним id, свой - именем и адресом. */
internal fun enginesToJson(list: List<SearchEngine>): String = JSONArray().apply {
    list.forEach { e -> put(if (e.custom) JSONObject().put("id", e.id).put("n", e.name).put("u", e.template) else e.id) }
}.toString()

internal fun enginesFromJson(json: String?): List<SearchEngine> = runCatching {
    val arr = JSONArray(json.orEmpty())
    (0 until arr.length()).mapNotNull { i ->
        when (val v = arr.get(i)) {
            is String -> SearchEngines.ready(v)
            is JSONObject -> {
                val check = checkTemplate(v.optString("u")) as? TemplateCheck.Ready
                val id = v.optString("id")
                val name = v.optString("n")
                if (check == null || id.isBlank() || name.isBlank()) null else customEngine(id, name, check.template)
            }
            else -> null
        }
    }.distinctBy { it.id }
}.getOrDefault(emptyList()).ifEmpty { SearchEngines.standard }

fun parseSearch(url: String): Pair<SearchEngine, String>? {
    // Сначала точные адреса: «Маркет» или свой раздел Яндекса не должны читаться как обычный поиск Яндекса.
    for (e in SearchEngines.all) {
        if (e in SearchEngines.bySite) continue
        queryFromUrl(e.template, url)?.let { return e to it }
    }
    val uri = runCatching { url.toUri() }.getOrNull() ?: return null
    val host = uri.host ?: return null
    if (!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) return null
    for (e in SearchEngines.all) {
        if (e !in SearchEngines.bySite) continue
        val base = templateHost(e.template).split('.').takeLast(2).joinToString(".")
        if (host != base && !host.endsWith(".$base")) continue
        if (e.host == "otvet.mail.ru") {
            val seg = uri.pathSegments
            if (host == "otvet.mail.ru" && seg.size >= 2 && seg[0] == "search" && seg[1].isNotBlank()) return e to seg[1]
            continue
        }
        val q = listOf("text", "q", "query", "search").firstNotNullOfOrNull { p ->
            uri.getQueryParameter(p)?.takeIf { it.isNotBlank() }
        } ?: continue
        return e to q
    }
    return null
}

fun isSearch(input: String): Boolean = parseAddressInput(input) is AddressInput.Query

/**
 * Адрес для открытия: введённый адрес или поиск в [engine]. `external` - текст пришёл из другого приложения
 * («Поделиться», веб-поиск): тогда открываются только http(s), а file:, about: и прочее уходит в поиск.
 */
fun toUrl(input: String, engine: SearchEngine = SearchEngines.current, external: Boolean = false): String =
    when (val parsed = parseAddressInput(input, external)) {
        is AddressInput.Url -> parsed.url
        is AddressInput.Query -> engine.searchUrl(parsed.text)
    }
