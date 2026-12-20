@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.core.net.toUri
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.ColorFilter
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun FirstRunScreen(store: Store, permissions: Permissions) {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        if (permissions.firstRunStage == 0 && permissions.missing().isEmpty()) permissions.firstRunStage = 1
    }
    val stage = permissions.firstRunStage
    val installOk = permissions.canInstallApks()
    LaunchedEffect(stage, installOk) {
        if (stage == 1 && installOk) store.finishFirstRun()
    }
    if (stage == 1 && installOk) return

    Dialog(
        onDismissRequest = store::finishFirstRun,
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().systemBarsPadding(), contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 560.dp).fillMaxSize().padding(horizontal = 24.dp)) {
                    // Список прокручивается сам: на небольших экранах «Не сейчас» всегда рядом с «Разрешить».
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.logo_panda),
                            contentDescription = "panda",
                            modifier = Modifier.height(48.dp),
                            contentScale = ContentScale.Fit,
                            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.primary),
                        )
                        if (stage == 0) {
                            Text("Доступы браузера", style = MaterialTheme.typography.headlineMedium)
                            Text(
                                "Можно начать без разрешений. Сайты будут запрашивать доступ отдельно.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            PermissionRow(HripsIcons.Camera, "Камера", "Видеозвонки и фото на сайтах")
                            PermissionRow(HripsIcons.Mic, "Микрофон", "Голосовые сообщения и звонки")
                            PermissionRow(HripsIcons.Pin, "Местоположение", "Карты и поиск рядом с вами")
                            PermissionRow(HripsIcons.Bell, "Уведомления", "Загрузки, музыка и вкладка в фоне")
                        } else {
                            Text("Последний шаг", style = MaterialTheme.typography.headlineMedium)
                            PermissionRow(
                                HripsIcons.Package, "Установка приложений",
                                "Нужна только для установки APK из браузера. Для обычных загрузок можно пропустить.",
                            )
                        }
                    }
                    if (stage == 0) {
                        StepActions("Разрешить", "Не сейчас", onSkip = store::finishFirstRun) {
                            val need = permissions.missing()
                            if (need.isEmpty()) permissions.firstRunStage = 1
                            else permissions.requestFirstRun?.invoke(need.toTypedArray()) ?: run { permissions.firstRunStage = 1 }
                        }
                    } else {
                        StepActions("Открыть настройки", "Пропустить", onSkip = store::finishFirstRun) {
                            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
                            try {
                                context.startActivity(intent)
                            } catch (e: Exception) {
                                runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                            }
                            store.finishFirstRun()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepActions(primary: String, skip: String, onSkip: () -> Unit, onPrimary: () -> Unit) {
    Button(onClick = onPrimary, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(primary, style = MaterialTheme.typography.titleMedium)
    }
    HripsTextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(skip) }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun PermissionRow(icon: ImageVector, title: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
        ShapeBadge(
            icon, 52.dp,
            badge = Badge.COOKIE9,
            container = MaterialTheme.colorScheme.primaryContainer,
            content = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
