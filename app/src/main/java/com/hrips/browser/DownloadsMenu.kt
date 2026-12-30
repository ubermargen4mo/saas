package com.hrips.browser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private const val RECENT_COUNT = 5

/** Идущие все и сверху, готовые и неудачные добирают список до [limit]. Новые в [items] первые. */
internal fun <T> recentDownloads(items: List<T>, limit: Int, ongoing: (T) -> Boolean): List<T> {
    val (running, rest) = items.partition(ongoing)
    return running + rest.take((limit - running.size).coerceAtLeast(0))
}

/** Планшет: значок загрузок и окошко под ним, как в настольных браузерах. */
@Composable
internal fun ToolbarDownloads(
    downloads: Downloads,
    size: Dp,
    open: Boolean,
    onOpen: (Boolean) -> Unit,
    onAll: () -> Unit,
) {
    Box {
        AnimatedDownloadsSlot(downloads, onClick = { onOpen(true) }, size = size, hold = open)
        DownloadsDropdown(open, { onOpen(false) }, downloads, onAll)
    }
}

@Composable
private fun DownloadsDropdown(visible: Boolean, onDismiss: () -> Unit, downloads: Downloads, onAll: () -> Unit) {
    SegMenuPopup(visible, onDismiss, rememberAnchorMenuPosition(), TransformOrigin(0.85f, 0f)) {
        val cs = MaterialTheme.colorScheme
        val list = recentDownloads(downloads.items, RECENT_COUNT, downloads::isOngoing)
        FloatingPlate {
            Column(Modifier.width(420.dp).padding(10.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Загрузки", Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    )
                    runningSummary(LocalContext.current, list.filter(downloads::isOngoing))?.let {
                        Text(it, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    }
                }
                Column(Modifier.weight(1f, fill = false).heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    if (list.isEmpty()) {
                        Text(
                            "Загрузок пока нет", Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
                            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                        )
                    } else {
                        MenuIsland {
                            list.forEach { d ->
                                key(d.id) { DownloadRow(d, RectangleShape, downloads, compact = true, onOpened = onDismiss) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                MenuIsland {
                    ActionLine(HripsIcons.Download, "Показать все загрузки", submenu = true) { onDismiss(); onAll() }
                }
            }
        }
    }
}
