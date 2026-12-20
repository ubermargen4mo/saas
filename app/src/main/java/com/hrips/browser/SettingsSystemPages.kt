@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.core.net.toUri
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun DesktopPage(browser: Browser, onBack: () -> Unit) {
    val sites = browser.store.desktopSites.toList()
    PageScaffold("Версия для ПК", onBack) {
        Callout(
            "По умолчанию на всех сайтах открывается мобильная версия. Включить версию для ПК можно в меню страницы (⋮): она запомнится только для этого сайта.",
            icon = HripsIcons.Desktop,
        )
        SectionTitle("Сайты")
        if (sites.isEmpty()) {
            HeroBanner(
                title = "Пока нет ни одного сайта",
                subtitle = "Сайты с включённой версией для ПК появятся здесь",
                icon = HripsIcons.Desktop,
                badge = Badge.BURST,
                tone = 2,
            )
        } else {
            GroupOf(sites) { host, s ->
                PanelItem(
                    host, shape = s, subtitle = "Версия для ПК включена", icon = HripsIcons.Desktop,
                    trailing = {
                        IconButton(onClick = { browser.setSiteDesktop(host, false) }) { Icon(HripsIcons.Trash, "Выключить") }
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
            HripsTextButton(onClick = { browser.resetDesktopSites() }) { Text("Выключить на всех сайтах") }
        }
    }
}

@Composable
internal fun MediaPage(store: Store, onBack: () -> Unit) {
    PageScaffold("Медиа", onBack) {
        Group(
            { s ->
                PanelSwitch(
                    "Управление в уведомлении",
                    "Пауза, перемотка и треки в шторке и на экране блокировки. Звук продолжает играть при выключенном экране",
                    store.mediaControls, { store.updateMediaControls(it) }, icon = HripsIcons.NotificationsLine,
                    shape = s,
                )
            },
            { s ->
                PanelSwitch(
                    "Картинка в картинке",
                    "Видео на весь экран уходит в маленькое окно, когда вы выходите на главный экран",
                    store.pipEnabled, { store.updatePip(it) }, icon = HripsIcons.Pip,
                    shape = s,
                )
            },
        )
    }
}

@Composable
internal fun PerformancePage(browser: Browser, onBack: () -> Unit) {
    val store = browser.store
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var resumeTick by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        resumeTick++
        onPauseOrDispose { }
    }
    val unrestricted = remember(resumeTick) { BackgroundLimits.isUnrestricted(context) }
    PageScaffold("Производительность", onBack) {
        Group(
            { s ->
                PanelSwitch(
                    "Экономия памяти",
                    "При сильной нехватке памяти фоновые вкладки временно выгружаются. При возврате страница восстанавливается.",
                    store.suspendTabsOnMemoryPressure, { store.updateSuspendTabsOnMemoryPressure(it) },
                    shape = s,
                )
            },
            { s ->
                PanelSwitch(
                    "Держать страницу при сворачивании",
                    "Открытая страница и вкладки с набранным текстом не перезагрузятся, когда вы вернётесь. " +
                        "Пока браузер свёрнут, в шторке видно тихое уведомление.",
                    store.keepPageInBackground, { store.updateKeepPageInBackground(it) },
                    shape = s,
                )
            },
        )
        Reveal(store.keepPageInBackground) {
            Column(Modifier.padding(top = 12.dp)) {
                SectionTitle("Сколько держать страницу")
                TileSwitcher(
                    options = listOf(20 to "20 мин", 60 to "1 час", 360 to "6 часов", 0 to "Всегда"),
                    selected = store.keepAliveMinutes,
                    onSelect = { store.updateKeepAliveMinutes(it) },
                    description = {
                        when (it) {
                            20 -> "Через 20 минут после сворачивания страницу можно выгрузить"
                            60 -> "Страница держится час после сворачивания"
                            360 -> "Страница держится 6 часов после сворачивания"
                            else -> "Страница держится, пока вы не вернётесь или не нажмёте «Освободить память» в уведомлении"
                        }
                    },
                    showCheck = false,
                )
                Spacer(Modifier.height(12.dp))
                Group(
                    { s ->
                        PanelItem(
                            "Работа в фоне без ограничений",
                            shape = s,
                            subtitle = if (unrestricted) {
                                "Разрешено: система не выгружает браузер ради экономии батареи"
                            } else {
                                "Если страницы всё равно перезагружаются, снимите для браузера ограничения батареи"
                            },
                            icon = HripsIcons.Gauge,
                            onClick = if (unrestricted) null else ({
                                if (!BackgroundLimits.open(context)) Notices.show("Не удалось открыть настройки батареи")
                            }),
                            trailing = if (unrestricted) null else ({
                                Icon(HripsIcons.ChevronForward.variant(1.8f, 12f / 13f), null, tint = cs.onSurfaceVariant)
                            }),
                        )
                    },
                )
            }
        }
        Callout(
            "«Экономия памяти» может перезагружать тяжёлые страницы при возврате к ним. Текущая вкладка, вкладки с набранным текстом и активное воспроизведение не выгружаются. " +
                "На некоторых телефонах (Xiaomi, Samsung и др.) для надёжной работы в фоне нужно ещё разрешить автозапуск браузера в настройках системы.",
            Modifier.padding(top = 12.dp),
        )
    }
}

private fun folderLabel(tree: String?): String {
    if (tree == null) return "Загрузки (системная папка)"
    return runCatching {
        val id = android.provider.DocumentsContract.getTreeDocumentId(tree.toUri())
        id.substringAfter(':', "").ifBlank { "Внутренняя память" }
    }.getOrDefault("Выбранная папка")
}

@Composable
internal fun DownloadsPage(browser: Browser, onBack: () -> Unit) {
    val store = browser.store
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            store.updateDlTree(uri.toString())
        }
    }
    PageScaffold("Загрузки", onBack) {
        Group(
            { s ->
                PanelSwitch(
                    "Спрашивать перед загрузкой", "Показывать имя файла и размер, чтобы подтвердить или отменить",
                    store.askBeforeDownload, { store.updateAskBeforeDownload(it) },
                    shape = s,
                )
            },
            { s ->
                PanelItem(
                    "Папка загрузок", subtitle = folderLabel(store.dlTree), icon = HripsIcons.Folder,
                    onClick = { picker.launch(null) },
                    trailing = { Icon(HripsIcons.ChevronForward.variant(1.8f, 12f / 13f), null, tint = cs.onSurfaceVariant) },
                    shape = s,
                )
            },
        )
        if (store.dlTree != null) {
            HripsTextButton(
                onClick = {
                    store.dlTree?.let { t ->
                        runCatching {
                            context.contentResolver.releasePersistableUriPermission(
                                t.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                            )
                        }
                    }
                    store.updateDlTree(null)
                },
            ) { Text("Вернуть системную папку «Загрузки»") }
        }
        Callout(
            "Новые загрузки сохраняются в выбранную папку. Файлы, скачанные раньше, остаются на месте.",
            Modifier.padding(top = 8.dp), icon = HripsIcons.Folder,
        )
    }
}
