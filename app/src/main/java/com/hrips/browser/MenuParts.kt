package com.hrips.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Shared parts of every action menu: a header that says what was held, big tiles for the frequent commands,
// and islands for the rest. Same language as the context menu of pictures and links.

@Composable
internal fun MenuHeader(icon: ImageVector, title: String, detail: String, badge: String?) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(cs.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(21.dp), tint = cs.primary) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (badge != null) {
                    Text(
                        badge,
                        Modifier.padding(end = 6.dp).background(cs.primary, CircleShape).padding(horizontal = 7.dp, vertical = 1.dp),
                        color = cs.onPrimary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                    )
                }
                Text(detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Up to four equal tiles. Press morphs the corners, as Material 3 Expressive buttons do. */
@Composable
internal fun QuickTiles(acts: List<MenuEntry>, onDone: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        acts.forEach { a ->
            PressSurface(
                onClick = { a.onClick(); onDone() },
                enabled = a.enabled,
                corners = Corners.all(20.dp),
                color = menuTint(cs),
                contentColor = if (a.danger) destructiveInk(cs) else cs.onSurface,
                pressedCorner = 30.dp,
                pressScale = 0.93f,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            ) {
                Column(
                    Modifier.heightIn(min = 68.dp).padding(horizontal = 4.dp, vertical = 11.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(a.icon, null, Modifier.size(23.dp))
                    Spacer(Modifier.height(6.dp))
                    BasicText(
                        a.label,
                        maxLines = 1,
                        style = MaterialTheme.typography.labelMedium.copy(color = if (a.danger) destructiveInk(cs) else cs.onSurface, textAlign = TextAlign.Center),
                        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp),
                    )
                }
            }
        }
    }
}

