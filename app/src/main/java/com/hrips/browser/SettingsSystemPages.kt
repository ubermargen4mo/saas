@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.core.net.toUri
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun PerformancePage(browser: Browser, onBack: () -> Unit) {
    val store = browser.store
    val context = LocalContext.current
    var resumeTick by remember { mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        resumeTick++
        onPauseOrDispose { }
    }
    val unrestricted = remember(resumeTick) { BackgroundLimits.isUnrestricted(context) }
    PageScaffold("Производительность", onBack) {
        SectionTitle("Память")
        Group(
            { s ->
                PanelSwitch(
                    "Экономия памяти", "При нехватке памяти фоновые вкладки выгружаются. Текущая, со звуком и с набранным текстом остаются",
                    store.suspendTabsOnMemoryPressure, { store.updateSuspendTabsOnMemoryPressure(it) }, shape = s,
                )
            },
        )
        SectionTitle("Работа в фоне")
        LookGroup(
            buildList {
                add { s ->
                    PanelSwitch(
                        "Держать страницу при сворачивании", "Страница не перезагрузится, когда вы вернётесь. В шторке будет тихое уведомление",
                        store.keepPageInBackground, { store.updateKeepPageInBackground(it) }, shape = s,
                    )
                }
                if (store.keepPageInBackground) {
                    add { s ->
                        ChoiceCard(
                            "Сколько держать страницу",
                            listOf(20 to "20 мин", 60 to "1 час", 360 to "6 часов", 0 to "Всегда"),
                            store.keepAliveMinutes, { store.updateKeepAliveMinutes(it) }, s,
                            note = { if (it == 0) "Пока вы не нажмёте «Освободить память» в уведомлении" else "Потом система сможет выгрузить страницу" },
                        )
                    }
                    add { s ->
                        PanelItem(
                            "Работа в фоне без ограничений", shape = s,
                            subtitle = if (unrestricted) "Разрешена: система не выгружает браузер ради батареи" else "Снимите ограничения батареи, если страницы всё равно перезагружаются",
                            nav = !unrestricted,
                            onClick = if (unrestricted) null else ({
                                if (!BackgroundLimits.open(context)) Notices.show("Не удалось открыть настройки батареи")
                            }),
                        )
                    }
                }
            },
        )
        if (store.keepPageInBackground) Callout(
            "На Xiaomi, Samsung и некоторых других телефонах ещё нужно разрешить браузеру автозапуск в настройках системы.",
            Modifier.padding(top = 8.dp),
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
internal fun DownloadsPage(store: Store, onBack: () -> Unit) {
    val context = LocalContext.current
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
    val folder = remember(store.dlTree) { folderLabel(store.dlTree) }
    PageScaffold("Загрузки и медиа", onBack) {
        SectionTitle("Загрузки")
        LookGroup(
            buildList {
                add { s ->
                    PanelSwitch(
                        "Спрашивать перед загрузкой", "Показывать имя и размер файла",
                        store.askBeforeDownload, { store.updateAskBeforeDownload(it) }, shape = s,
                    )
                }
                add { s -> PanelItem("Папка загрузок", shape = s, subtitle = folder, nav = true, onClick = { picker.launch(null) }) }
                if (store.dlTree != null) add { s ->
                    PanelItem("Вернуть системную папку", shape = s, subtitle = "Уже скачанные файлы останутся на месте", onClick = {
                        store.dlTree?.let { t ->
                            runCatching {
                                context.contentResolver.releasePersistableUriPermission(
                                    t.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                                )
                            }
                        }
                        store.updateDlTree(null)
                    })
                }
            },
        )
        SectionTitle("Видео и музыка")
        Group(
            { s ->
                PanelSwitch(
                    "Управление в уведомлении", "Кнопки плеера в шторке и на экране блокировки, звук не прерывается",
                    store.mediaControls, { store.updateMediaControls(it) }, shape = s,
                )
            },
            { s ->
                PanelSwitch(
                    "Картинка в картинке", "Полноэкранное видео уходит в маленькое окно, когда вы сворачиваете браузер",
                    store.pipEnabled, { store.updatePip(it) }, shape = s,
                )
            },
        )
    }
}
