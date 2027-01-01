package com.hrips.browser

import java.net.URLDecoder

/**
 * Адрес поиска с местом для запроса. Чистая логика без Android API, покрыта SearchTemplatesTest.
 * Место отмечено [QUERY_SLOT], как в Chrome и Firefox: в правильном адресе «%s» само встретиться не может.
 */
internal const val QUERY_SLOT = "%s"

internal const val ENGINE_NAME_MAX = 40
private const val TEMPLATE_MAX = 2000

/** Как сайты называют параметр с запросом. По нему место для запроса находится в адресе, скопированном со страницы результатов. */
private val QUERY_PARAMS = listOf(
    "q", "query", "text", "search_query", "search", "searchtext", "kp_query", "keyword", "keywords", "term", "find", "wd", "words", "s", "k", "p",
)

internal sealed interface TemplateCheck {
    /** [found] - имя параметра, если место для запроса нашлось само. */
    data class Ready(val template: String, val host: String, val found: String?) : TemplateCheck
    data class Wrong(val reason: String) : TemplateCheck
}

private fun authorityOf(url: String) = url.substringAfter("://").takeWhile { it != '/' && it != '?' && it != '#' }

internal fun templateHost(template: String): String {
    val authority = authorityOf(template)
    return if (authority.startsWith("[")) authority.substringBefore(']') + "]" else authority.substringBefore(':')
}

internal fun fillTemplate(template: String, encodedQuery: String): String = template.replace(QUERY_SLOT, encodedQuery)

/** Приводит введённое к адресу с [QUERY_SLOT]. Подходит и адрес страницы результатов: слово поиска в нём заменится само. */
internal fun checkTemplate(raw: String): TemplateCheck {
    var t = raw.trim().replace("{searchTerms}", QUERY_SLOT, ignoreCase = true).replace("%S", QUERY_SLOT)
    if (t.isEmpty()) return TemplateCheck.Wrong("Вставьте адрес поиска")
    if (t.length > TEMPLATE_MAX) return TemplateCheck.Wrong("Слишком длинный адрес")
    t = t.replace(" ", "%20")
    if (t.any { it.isWhitespace() || it.isISOControl() }) return TemplateCheck.Wrong("В адресе лишний перенос строки")
    val scheme = t.substringBefore("://", "").lowercase()
    if (scheme.isNotEmpty() && scheme.all { it.isLetterOrDigit() || it in "+-." } && scheme != "http" && scheme != "https") {
        return TemplateCheck.Wrong("Подходят только адреса http и https")
    }
    val bare = if (scheme == "http" || scheme == "https") t.substringAfter("://") else t
    if (QUERY_SLOT in bare.takeWhile { it != '/' && it != '?' && it != '#' }) return TemplateCheck.Wrong("Место для запроса должно стоять после имени сайта")
    val address = parseAddressInput(bare) as? AddressInput.Url ?: return TemplateCheck.Wrong("Это не похоже на адрес сайта")
    val url = if (bare === t) address.url else "$scheme://$bare"
    val host = templateHost(url).lowercase()
    if (QUERY_SLOT in url) return TemplateCheck.Ready(url, host, null)

    val clean = url.substringBefore('#')
    val params = clean.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
    val filled = params.filter { it.substringAfter('=', "").isNotEmpty() }.map { it.substringBefore('=') }
    val name = QUERY_PARAMS.firstNotNullOfOrNull { known -> filled.firstOrNull { it.equals(known, ignoreCase = true) } }
        ?: filled.singleOrNull()
        ?: return TemplateCheck.Wrong("Не видно, куда подставлять запрос. Поставьте $QUERY_SLOT на место слова поиска")
    var done = false
    val query = params.joinToString("&") {
        if (!done && it.substringBefore('=') == name && it.substringAfter('=', "").isNotEmpty()) { done = true; "$name=$QUERY_SLOT" } else it
    }
    return TemplateCheck.Ready(clean.substringBefore('?') + "?" + query, host, name)
}

/** «www.» и «m.» у одного сайта взаимозаменяемы: мобильная версия открывается сама. */
private fun plainHost(host: String) = host.lowercase().removePrefix("www.").removePrefix("m.")

/** Имя из адреса: «rutube.ru» → «Rutube», «search.brave.com» → «Brave». */
internal fun nameFromHost(host: String): String {
    val plain = plainHost(host)
    if (plain.startsWith("[") || plain.all { it.isDigit() || it == '.' }) return plain
    val labels = plain.split('.')
    return (labels.getOrNull(labels.size - 2) ?: labels.first()).replaceFirstChar { it.uppercase() }.take(ENGINE_NAME_MAX)
}

private fun decode(value: String, plusIsSpace: Boolean): String? =
    runCatching { URLDecoder.decode(if (plusIsSpace) value else value.replace("+", "%2B"), "UTF-8") }.getOrNull()?.takeIf { it.isNotBlank() }

/** Запрос, с которым [template] дал бы страницу [url]; null, если страница открыта не этим поиском. */
internal fun queryFromUrl(template: String, url: String): String? {
    if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) return null
    if (plainHost(templateHost(template)) != plainHost(templateHost(url))) return null
    fun path(u: String) = u.substringAfter("://").substringBefore('#').substringBefore('?').substringAfter('/', "").trimEnd('/')
    fun params(u: String) = u.substringBefore('#').substringAfter('?', "").split('&').filter { it.isNotEmpty() }
    val wantedPath = path(template)
    val realPath = path(url)
    if (QUERY_SLOT in wantedPath) {
        val before = wantedPath.substringBefore(QUERY_SLOT)
        val after = wantedPath.substringAfter(QUERY_SLOT)
        if (realPath.length <= before.length + after.length || !realPath.startsWith(before) || !realPath.endsWith(after)) return null
        val part = realPath.substring(before.length, realPath.length - after.length)
        return if ('/' in part) null else decode(part, plusIsSpace = false)
    }
    if (wantedPath != realPath) return null
    val slot = params(template).firstOrNull { QUERY_SLOT in it } ?: return null
    val name = slot.substringBefore('=')
    val before = slot.substringAfter('=').substringBefore(QUERY_SLOT)
    val after = slot.substringAfter('=').substringAfter(QUERY_SLOT)
    val value = params(url).firstOrNull { it.substringBefore('=') == name }?.substringAfter('=', "") ?: return null
    if (value.length <= before.length + after.length || !value.startsWith(before) || !value.endsWith(after)) return null
    return decode(value.substring(before.length, value.length - after.length), plusIsSpace = true)
}
