@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

private class Opt(val mode: Int, val short: String, val note: String)

private val openInAppsOptions = listOf(
    Opt(ExternalLinks.MODE_ASK, "Спрашивать", "Если ссылку умеет открыть приложение, браузер предложит перейти в него"),
    Opt(ExternalLinks.MODE_ALWAYS, "Приложение", "YouTube, Telegram и другие открываются сразу, без вопроса"),
    Opt(ExternalLinks.MODE_NEVER, "Браузер", "Ссылки всегда открываются здесь"),
)

private val httpsOptions = listOf(
    Opt(PrivacyEngine.HTTPS_OFF, "Разрешить", "Сайты без шифрования открываются без предупреждения"),
    Opt(PrivacyEngine.HTTPS_PRIVATE, "Приватные", "Предупреждение только в приватных вкладках"),
    Opt(PrivacyEngine.HTTPS_ALL, "Все вкладки", "Сайт без шифрования откроется только после подтверждения"),
)

private val dohOptions = listOf(
    Opt(PrivacyEngine.DOH_OFF, "Выкл", "Какие сайты вы открываете, видит DNS системы, обычно это провайдер"),
    Opt(PrivacyEngine.DOH_AUTO, "Авто", "Запросы шифруются, при сбое уходят обычным путём"),
    Opt(PrivacyEngine.DOH_STRICT, "Строго", "Только шифрованные: если сервер недоступен, сайты не откроются"),
)

@Composable
private fun OptCard(title: String, options: List<Opt>, selected: Int, shape: Shape, onSelect: (Int) -> Unit) = ChoiceCard(
    title, options.map { it.mode to it.short }, selected, onSelect, shape, note = { m -> options.firstOrNull { it.mode == m }?.note },
)

@Composable
internal fun OpenInAppsCard(store: Store, shape: Shape) =
    OptCard("Ссылки в приложениях", openInAppsOptions, store.openInApps, shape) { store.updateOpenInApps(it) }

@Composable
internal fun ConnectionSection(browser: Browser) {
    val store = browser.store
    val doh = store.dohMode != PrivacyEngine.DOH_OFF
    SectionTitle("Соединение")
    LookGroup(
        buildList {
            add { s -> OptCard("Безопасное соединение (HTTPS)", httpsOptions, store.httpsMode, s) { store.updateHttpsMode(it); browser.applyPrivacy() } }
            add { s -> OptCard("Защищённый DNS (DoH)", dohOptions, store.dohMode, s) { store.updateDohMode(it); browser.applyPrivacy() } }
            if (doh) add { s ->
                val current = PrivacyEngine.dohProviders.firstOrNull { it.id == store.dohProvider }
                DropdownRow(
                    title = "Сервер DNS",
                    subtitle = current?.note ?: store.dohCustom.ifBlank { "Укажите адрес ниже" },
                    value = current?.name ?: "Свой сервер",
                    options = PrivacyEngine.dohProviders.map { it.id to it.name } + (PrivacyEngine.CUSTOM to "Свой сервер"),
                    selectedId = store.dohProvider,
                    onSelect = { store.updateDohProvider(it); browser.applyPrivacy() },
                    shape = s,
                )
            }
            if (doh && store.dohProvider == PrivacyEngine.CUSTOM) add { s -> LookCard(s, null) { CustomDoh(browser) } }
        },
    )
    if (doh) Callout(
        "Выбранный сервер видит, какие сайты вы открываете. Значки сайтов и превью вкладок загружаются через системный DNS.",
        Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun CustomDoh(browser: Browser) {
    val store = browser.store
    var text by remember { mutableStateOf(store.dohCustom) }
    var status by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HripsField(
            value = text,
            onValueChange = { text = it; status = null },
            singleLine = true,
            label = { Text("Адрес DoH-сервера") },
            placeholder = { Text("https://dns.example/dns-query") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = !busy && PrivacyEngine.isValidDoh(text),
            onClick = {
                busy = true
                status = null
                val uri = text.trim()
                PrivacyEngine.probe(uri) { ok ->
                    busy = false
                    if (ok) {
                        store.updateDohCustom(uri)
                        browser.applyPrivacy()
                        status = "Сервер отвечает, адрес сохранён"
                    } else {
                        status = "Сервер не ответил как DoH, адрес не сохранён"
                    }
                }
            },
        ) { Text(if (busy) "Проверяю…" else "Проверить и сохранить") }
        status?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
