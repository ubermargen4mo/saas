package com.hrips.browser

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal enum class StatusKind { OK, WARNING, ERROR }
internal data class StatusColors(val foreground: Color, val container: Color)

internal fun statusColors(kind: StatusKind, dark: Boolean): StatusColors = when (kind) {
    StatusKind.OK -> if (dark) StatusColors(Color(0xFF9AD5AC), Color(0xFF203D2A))
        else StatusColors(Color(0xFF245F37), Color(0xFFD9F1DF))
    StatusKind.WARNING -> if (dark) StatusColors(Color(0xFFFFD383), Color(0xFF463416))
        else StatusColors(Color(0xFF714B09), Color(0xFFFFEBCB))
    StatusKind.ERROR -> if (dark) StatusColors(Color(0xFFFFB4AB), Color(0xFF552923))
        else StatusColors(Color(0xFF8A332C), Color(0xFFFFDAD4))
}

@Composable
internal fun statusColors(kind: StatusKind) = statusColors(kind, isAppDark())

@Composable
internal fun StatusBadge(ok: Boolean, size: Dp = 28.dp) {
    // The same tone as the ring's arcs, so a row reads as one of its segments, not a darker cousin.
    val colors = statusColors(if (ok) StatusKind.OK else StatusKind.WARNING)
    Box(Modifier.size(size).clip(CircleShape).background(colors.foreground), contentAlignment = Alignment.Center) {
        Icon(if (ok) HripsIcons.Check else HripsIcons.Alert, null, Modifier.size(size * 0.58f), tint = colors.container)
    }
}

@Composable
internal fun StatusRing(
    filled: Int,
    total: Int,
    status: StatusKind,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 112.dp,
) {
    val colors = statusColors(status)
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = size.toPx() * 0.075f
            val inset = stroke / 2f
            val n = total.coerceAtLeast(1)
            val seg = 360f / n
            val gap = if (n == 1) 0f else 16f
            for (i in 0 until n) {
                drawArc(
                    color = if (i < filled) colors.foreground else dim,
                    startAngle = -90f + i * seg + gap / 2f,
                    sweepAngle = seg - gap,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = Size(this.size.width - stroke, this.size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Box(Modifier.size(size * 0.68f).clip(CircleShape).background(colors.container), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(size * 0.34f), tint = colors.foreground)
        }
    }
}

@Composable
internal fun StatusRow(
    ok: Boolean,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .clip(HripsShapes.M)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StatusBadge(ok)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = cs.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
internal fun UpdateButton(app: HripsApp, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val st = Updater.state
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val note: Pair<String, Boolean>? = when (st) {
            is Updater.State.UpToDate -> "Установлена последняя версия" to true
            is Updater.State.Failed -> st.message.ifBlank { "Не удалось проверить обновления" } to false
            is Updater.State.Available -> "Доступна версия ${st.info.versionName}" + (if (st.info.size > 0) " (${st.info.size / 1_000_000} МБ)" else "") to false
            is Updater.State.Ready -> "Файл ${st.info.versionName} загружен и проверен" to true
            else -> null
        }
        note?.let { (text, ok) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(if (ok) HripsIcons.Check else HripsIcons.Alert, null, Modifier.size(18.dp), tint = statusColors(if (ok) StatusKind.OK else StatusKind.WARNING).foreground)
                Text(text, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(12.dp))
        }
        val (label, action) = when (st) {
            is Updater.State.Checking -> "Проверяю…" to null
            is Updater.State.Available -> "Скачать ${st.info.versionName}" to { Updater.download(app, st.info) }
            is Updater.State.Downloading -> "Скачиваю ${st.percent}%" to null
            is Updater.State.Ready -> "Установить ${st.info.versionName}" to { Updater.install(context) }
            else -> "Проверить обновления" to { Updater.check(app, manual = true) }
        }
        Surface(
            onClick = { action?.invoke() },
            enabled = action != null,
            shape = CircleShape,
            color = cs.primary,
            contentColor = cs.onPrimary,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
