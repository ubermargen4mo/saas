@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.compose.ui.graphics.Shape
import androidx.core.net.toUri
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

/** Что входит в защиту. Порядок и названия видны в сводке наверху страницы. */
internal enum class Guard(val title: String) {
    TRACKERS("защита от трекеров"),
    GPC("запрет продавать данные"),
    LINKS("очистка адресов"),
    HTTPS("предупреждения о сайтах без HTTPS"),
    DNS("защищённый DNS"),
    SHOTS("запрет скриншотов приватных вкладок"),
}

internal fun missingGuards(store: Store): List<Guard> = Guard.entries.filterNot { g ->
    when (g) {
        Guard.TRACKERS -> store.trackingProtection
        Guard.GPC -> store.gpc
        Guard.LINKS -> store.stripTrackingParams
        Guard.HTTPS -> store.httpsMode != PrivacyEngine.HTTPS_OFF
        Guard.DNS -> store.dohMode != PrivacyEngine.DOH_OFF
        Guard.SHOTS -> !store.allowPrivateShots
    }
}

/** Движок получает новые настройки один раз, а не после каждой. */
private fun enableGuards(browser: Browser, missing: List<Guard>) {
    val store = browser.store
    missing.forEach { g ->
        when (g) {
            Guard.TRACKERS -> browser.setTracking(true)
            Guard.GPC -> store.updateGpc(true)
            Guard.LINKS -> store.updateStripTrackingParams(true)
            Guard.HTTPS -> store.updateHttpsMode(PrivacyEngine.HTTPS_ALL)
            Guard.DNS -> store.updateDohMode(PrivacyEngine.DOH_AUTO)
            Guard.SHOTS -> store.updatePrivateShots(false)
        }
    }
    browser.applyPrivacy()
}

@Composable
private fun GuardSummary(browser: Browser) {
    val missing = missingGuards(browser.store)
    val total = Guard.entries.size
    val on = total - missing.size
    HeroBanner(
        title = if (missing.isEmpty()) "Вся защита включена" else "Включено $on из $total",
        subtitle = if (missing.isEmpty()) "Трекеры, адреса, соединение и приватные вкладки под защитой"
        else "Не хватает: " + missing.joinToString(", ") { it.title },
        tone = 3,
        leading = {
            StatusRing(
                filled = on, total = total,
                status = if (missing.isEmpty()) StatusKind.OK else if (on * 3 <= total) StatusKind.ERROR else StatusKind.WARNING,
                icon = if (missing.isEmpty()) HripsIcons.Check else HripsIcons.Alert,
                size = 72.dp,
            )
        },
        action = if (missing.isEmpty()) null else ({
            Button(onClick = { enableGuards(browser, missing) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text("Включить всё", style = MaterialTheme.typography.titleSmall)
            }
        }),
    )
}

@Composable
internal fun PrivacyPage(browser: Browser, app: HripsApp, onBack: () -> Unit) {
    val store = browser.store
    val adBlock = app.adBlock
    var showClear by remember { mutableStateOf(false) }

    PageScaffold("Конфиденциальность", onBack) {
        val on = store.trackingProtection
        GuardSummary(browser)

        SectionTitle("Реклама и слежка")
        Group(
            { s ->
                PanelSwitch(
                    "Блокировка рекламы",
                    when {
                        adBlock.error != null -> "Недоступна"
                        adBlock.extension == null -> "Загрузка…"
                        else -> "Скрывает рекламу на сайтах (uBlock Origin)"
                    },
                    adBlock.enabled, { adBlock.setBlocking(it) },
                    enabled = adBlock.extension != null, shape = s,
                )
            },
            { s -> PanelSwitch("Защита от трекеров", "Если сайт сломался, выключите и обновите страницу", on, { browser.setTracking(it) }, shape = s) },
            { s ->
                PanelSwitch(
                    "Строгая защита",
                    if (on) "Ещё майнеры и сбор отпечатков. Вход и оплата на части сайтов могут сломаться" else "Сначала включите защиту от трекеров",
                    on && store.strictProtection, { browser.setStrictProtection(it) },
                    enabled = on, shape = s,
                )
            },
            { s ->
                PanelSwitch(
                    "Удалять метки отслеживания", "Убирает utm_, fbclid и похожие параметры из адресов",
                    store.stripTrackingParams, { store.updateStripTrackingParams(it); browser.applyPrivacy() }, shape = s,
                )
            },
            { s ->
                PanelSwitch(
                    "Просить не продавать данные", "Сигнал Global Privacy Control для сайтов",
                    store.gpc, { store.updateGpc(it); browser.applyPrivacy() }, shape = s,
                )
            },
        )

        ConnectionSection(browser)

        SectionTitle("Вкладки")
        Group(
            { s ->
                PanelSwitch(
                    "Скриншоты в приватных вкладках", "Если выключено, скрыта и миниатюра в списке приложений",
                    store.allowPrivateShots, { store.updatePrivateShots(it) }, shape = s,
                )
            },
            { s ->
                PanelSwitch(
                    "Картинки страниц в карточках вкладок", "Когда нет снимка, превью загружается с сайта. В приватных вкладках не работает",
                    store.pageImages, { store.updatePageImages(it) }, shape = s,
                )
            },
        )

        DataSection(store) { showClear = true }
        if (showClear) ClearDataSheet(browser) { showClear = false }
    }
}

@Composable
private fun DataSection(store: Store, onClear: () -> Unit) {
    val mask = store.clearOnExitMask
    fun part(title: String, note: String?, bit: Int): @Composable (Shape) -> Unit = { s ->
        PanelSwitch(title, note, ExitClear.has(mask, bit), { store.updateClearOnExitMask(if (it) mask or bit else mask and bit.inv()) }, shape = s)
    }
    SectionTitle("Данные")
    LookGroup(
        buildList {
            add { s -> PanelItem("Очистить данные", shape = s, subtitle = "История, cookies, кэш", nav = true, onClick = onClear) }
            add { s ->
                PanelSwitch(
                    "Кнопка «Выйти» в меню",
                    if (store.clearOnExit) "Закрывает браузер и удаляет то, что отмечено ниже" else "Закрывает браузер полностью и может удалять данные",
                    store.clearOnExit, { store.updateClearOnExit(it) }, shape = s,
                )
            }
            if (store.clearOnExit) {
                add(part("Удалять открытые вкладки", "И недавно закрытые", ExitClear.TABS))
                add(part("Удалять историю и запросы", null, ExitClear.HISTORY))
                add(part("Удалять cookies и данные сайтов", "Вы выйдете из аккаунтов, push-подписки снимутся", ExitClear.COOKIES))
                add(part("Удалять кэш и превью вкладок", null, ExitClear.CACHE))
            }
        },
    )
}

@Composable
internal fun SitesPage(browser: Browser, app: HripsApp, onSitePermissions: () -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = browser.store
    // Права могли поменяться в настройках Android: перечитываем при возвращении.
    var tick by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }
    val system = remember(tick) {
        fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        buildList {
            add(SystemPerm("Камера", HripsIcons.Camera, granted(Manifest.permission.CAMERA)))
            add(SystemPerm("Микрофон", HripsIcons.Mic, granted(Manifest.permission.RECORD_AUDIO)))
            add(SystemPerm("Геопозиция", HripsIcons.Location, granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)))
            if (Build.VERSION.SDK_INT >= 33) add(SystemPerm("Уведомления", HripsIcons.Bell, granted(Manifest.permission.POST_NOTIFICATIONS)))
        }
    }

    PageScaffold("Сайты и разрешения", onBack) {
        PermissionsSummary(system, onClick = {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(("package:" + context.packageName).toUri()))
            }
        })

        SectionTitle("Доступ и ссылки")
        Group(
            { s -> PanelItem("Разрешения сайтов", shape = s, subtitle = "Что вы разрешили или запретили сайтам", nav = true, onClick = onSitePermissions) },
            { s -> OpenInAppsCard(store, s) },
        )

        WebPushSection(app)
        DesktopSection(browser)
    }
}

@Composable
private fun DesktopSection(browser: Browser) {
    val sites = browser.store.desktopSites.toList()
    SectionTitle("Версия для ПК")
    if (sites.isNotEmpty()) {
        GroupOf(sites) { host, s ->
            PanelItem(host, shape = s, trailing = {
                IconButton(onClick = { browser.setSiteDesktop(host, false) }) { Icon(HripsIcons.Trash, "Выключить для $host") }
            })
        }
        if (sites.size > 1) HripsTextButton(onClick = { browser.resetDesktopSites() }) { Text("Выключить на всех сайтах") }
    }
    Callout(
        if (sites.isEmpty()) "Включается в меню страницы и запоминается для этого сайта. Здесь появится список таких сайтов."
        else "На остальных сайтах открывается мобильная версия.",
        Modifier.padding(top = 4.dp), icon = HripsIcons.Desktop,
    )
}

/** Уведомления сайтов и веб-push: по умолчанию через Google (FCM), по желанию через приложение UnifiedPush. */
@Composable
private fun WebPushSection(app: HripsApp) {
    val store = app.store
    val webPush = app.webPush
    var tick by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        tick++
        onPauseOrDispose { }
    }
    val google = remember(tick) { webPush.hasGoogleServices() }
    val external = remember(tick, store.webPush) { webPush.externalDistributors() }
    val current = remember(tick, store.webPush, store.pushVia) { webPush.distributor() }
    val count = remember(tick, store.webPush, store.pushVia) { webPush.subscriptionCount() }
    val options = remember(google, external) {
        buildList {
            if (google) add(app.packageName to "Google (FCM)")
            external.forEach { add(it to webPush.labelOf(it)) }
        }
    }
    val canPush = options.isNotEmpty()

    SectionTitle("Уведомления")
    LookGroup(
        buildList {
            add { s ->
                PanelSwitch(
                    "Уведомления сайтов", if (store.siteNotifications) "Сайты могут попросить разрешение" else "Сайты не спрашивают и ничего не присылают",
                    store.siteNotifications, { store.updateSiteNotifications(it) }, shape = s,
                )
            }
            add { s ->
                PanelSwitch(
                    "Push, когда браузер закрыт",
                    when {
                        !canPush -> "Нужны сервисы Google Play или приложение UnifiedPush (ntfy, Sunup и др.)"
                        store.webPush && current != null -> "Через ${webPush.labelOf(current)}. Подписок сайтов: $count"
                        store.webPush -> "Способ доставки выберется при первой подписке сайта"
                        else -> "Уведомления придут только пока браузер открыт"
                    },
                    store.webPush && canPush,
                    { on ->
                        if (on) {
                            if (!webPush.enable()) Notices.show("Нет сервисов Google Play и приложений UnifiedPush")
                        } else {
                            webPush.disable()
                        }
                        tick++
                    },
                    enabled = store.siteNotifications && (canPush || store.webPush), shape = s,
                )
            }
            if (store.siteNotifications && store.webPush && options.size > 1) add { s ->
                val selected = options.firstOrNull { it.first == current } ?: options.first()
                DropdownRow(
                    "Способ доставки", "При смене сайты подпишутся заново", selected.second, options, selected.first,
                    { pkg -> webPush.select(pkg); tick++ }, shape = s,
                )
            }
        },
    )
    Callout(
        if (google && (current == null || current == app.packageName)) "Push идут через серверы Google, как в Chrome. Сообщения зашифрованы, Google их не читает."
        else "Push приходят, только если сайт их поддерживает. Сообщения зашифрованы, посредник их не читает.",
        Modifier.padding(top = 8.dp),
    )
}
