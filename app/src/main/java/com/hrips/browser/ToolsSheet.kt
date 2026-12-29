package com.hrips.browser

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun ToolsSheet(
    onDismiss: () -> Unit,
    browser: Browser,
    tab: Tab,
    onLibrary: (page: Int) -> Unit,
    onDownloads: () -> Unit,
    onSettings: () -> Unit,
    onScanQr: () -> Unit,
    onFullscreen: () -> Unit,
    onTabs: () -> Unit,
    onExtensions: () -> Unit,
) {
    val activity = LocalActivity.current
    fun action(block: () -> Unit): () -> Unit = { onDismiss(); block() }
    val cs = MaterialTheme.colorScheme
    AdaptiveMenu(isWideWindow(), onDismiss) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) {
            // Keep the two most frequent destinations at thumb height. Scroll together on short displays.
            val large = LocalDensity.current.fontScale > 1.3f || maxWidth < 275.dp
            val pin = !large && maxHeight >= 320.dp
            val library: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DockButton("Закладки", Modifier.weight(1f), action { onLibrary(0) }) { Icon(HripsIcons.Star, null, Modifier.size(24.dp), tint = cs.primary) }
                    DockButton("Вкладки", Modifier.weight(1f), action(onTabs)) { TabsIcon(browser.tabs.size, "${browser.tabs.size}", tint = cs.primary) }
                }
            }
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    // «Поделиться» живёт в меню удержания адреса, «В закладки» — в меню сайта (три полоски).
                    MenuIsland {
                        ActionLine(HripsIcons.Add, "Новая вкладка", onClick = action { browser.newTab(incognito = tab.isPrivate) })
                        ActionLine(HripsIcons.Mask, "Приватная вкладка", onClick = action { browser.newTab(incognito = true) })
                    }
                    Spacer(Modifier.height(10.dp))
                    val quick = listOf(
                        Quick(HripsIcons.History, "История", action { onLibrary(1) }),
                        Quick(HripsIcons.Download, "Загрузки", action(onDownloads)),
                        Quick(HripsIcons.QrScan, "QR-сканер", action(onScanQr)),
                        Quick(HripsIcons.Fullscreen, "Весь экран", action(onFullscreen)),
                    )
                    quick.chunked(if (large) 1 else 2).forEach { pair ->
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { item ->
                                Row(
                                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(menuTint(cs))
                                        .clickable(role = Role.Button, onClick = item.run).heightIn(min = 50.dp)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(item.icon, null, Modifier.size(19.dp), tint = cs.onSurface)
                                    Text(item.title, style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    ActionLine(HripsIcons.Puzzle, "Расширения", onClick = action(onExtensions))
                    ActionLine(HripsIcons.Settings, "Настройки", onClick = action(onSettings))
                    if (browser.privateCount > 0 || browser.store.clearOnExit) Spacer(Modifier.height(8.dp))
                    if (browser.privateCount > 0) {
                        ActionLine(HripsIcons.CloseTabs, "Закрыть приватные (${browser.privateCount})", danger = true, onClick = action { browser.closePrivateTabs() })
                    }
                    if (browser.store.clearOnExit) {
                        val label = if (ExitClear.sanitize(browser.store.clearOnExitMask) == 0) "Выйти" else "Выйти и удалить данные"
                        ActionLine(HripsIcons.Power, label, danger = true, onClick = action { activity?.let { browser.quit(it) } })
                    }
                    Spacer(Modifier.height(8.dp))
                    if (!pin) library()
                }
                if (pin) library()
            }
        }
    }
}

private class Quick(val icon: ImageVector, val title: String, val run: () -> Unit)

@Composable
private fun DockButton(title: String, modifier: Modifier, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxHeight().clip(RoundedCornerShape(21.dp)).background(cs.primary.copy(alpha = 0.105f))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        icon()
        Text(title, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, color = cs.onSurface)
    }
}
