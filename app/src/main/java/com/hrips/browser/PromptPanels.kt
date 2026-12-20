package com.hrips.browser

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale

/*
 * Окна, которые открывает сайт: <select>, <input type=color>. Вместо AlertDialog со слотами — своя панель:
 * шапка со значком и подписью, прокручиваемое тело и крупные кнопки. На телефоне панель стоит внизу, под
 * пальцем, на планшете — по центру. Фон, контур и размытие за окном те же, что у остальных диалогов.
 */

@Composable
internal fun PromptPanel(
    onDismiss: () -> Unit,
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    maxWidth: Dp = 440.dp,
    actions: (@Composable RowScope.() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    FloatingWindow(onDismiss = onDismiss) {
        val cs = MaterialTheme.colorScheme
        val phone = !isWideWindow()
        val limit = maxHeight
        Surface(
            shape = PanelShape,
            color = panelFill(cs),
            contentColor = cs.onSurface,
            border = panelEdge(cs),
            shadowElevation = if (PanelGlass.on) 0.dp else 6.dp,
            modifier = Modifier
                .align(if (phone) Alignment.BottomCenter else Alignment.Center)
                .widthIn(max = maxWidth)
                .fillMaxWidth()
                .heightIn(max = limit)
                .panelEntrance(TransformOrigin(0.5f, if (phone) 1f else 0.5f)),
        ) {
            Column(Modifier.padding(top = 18.dp, bottom = 18.dp)) {
                PanelHeader(icon, title, subtitle, onDismiss)
                Column(Modifier.weight(1f, fill = false).padding(top = 14.dp), content = body)
                if (actions != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        content = actions,
                    )
                }
            }
        }
    }
}

@Composable
private fun PanelHeader(icon: ImageVector, title: String, subtitle: String?, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).background(cs.primary.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = cs.primary)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(menuTint(cs))
                .clickable(role = Role.Button, onClickLabel = "Закрыть", onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(HripsIcons.Close, "Закрыть", Modifier.size(20.dp), tint = cs.onSurfaceVariant)
        }
    }
}

@Composable
internal fun RowScope.PanelButton(text: String, primary: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = if (primary) cs.primary else menuTint(cs),
        contentColor = if (primary) cs.onPrimary else cs.onSurface,
        modifier = Modifier.weight(1f).height(52.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text,
                style = MaterialTheme.typography.titleMedium,
                color = LocalContentColor.current.copy(alpha = if (enabled) 1f else 0.38f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------------------------------------------------------- <select>

internal sealed interface PickRow {
    class Header(val label: String) : PickRow
    /** [index] и [count] — место в группе без заголовков между ними: по ним скругляются края. */
    class Option(val item: PickItem, val index: Int, val count: Int) : PickRow
}

/** Плоский список для отрисовки. При поиске заголовки групп скрываются, совпадения идут одной группой. */
internal fun pickRows(items: List<PickItem>, query: String): List<PickRow> {
    val q = query.trim()
    val out = ArrayList<PickRow>()
    var group = ArrayList<PickItem>()
    fun flush() {
        val n = group.size
        group.forEachIndexed { i, item -> out.add(PickRow.Option(item, i, n)) }
        group = ArrayList()
    }
    for (item in items) {
        if (item.header) {
            if (q.isEmpty()) {
                flush()
                out.add(PickRow.Header(item.label))
            }
        } else if (q.isEmpty() || item.label.contains(q, ignoreCase = true)) {
            group.add(item)
        }
    }
    flush()
    return out
}

private fun segmentShape(index: Int, count: Int): RoundedCornerShape {
    val top = if (index == 0) 22.dp else 6.dp
    val bottom = if (index == count - 1) 22.dp else 6.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** Список вариантов сайта: группы карточек вместо радиокнопок на пустом листе, поиск в длинных списках. */
@Composable
internal fun PickPanel(title: String, items: List<PickItem>, multiple: Boolean, onAnswer: (List<String>?) -> Unit) {
    val selected = remember(items) { items.filter { it.selected && !it.header }.map { it.id }.toMutableStateList() }
    var query by remember(items) { mutableStateOf("") }
    val options = remember(items) { items.count { !it.header } }
    val rows = remember(items, query) { pickRows(items, query) }
    val firstSelected = remember(items) { pickRows(items, "").indexOfFirst { it is PickRow.Option && it.item.selected } }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (firstSelected - 2).coerceAtLeast(0))
    val haptic = LocalHapticFeedback.current
    val cs = MaterialTheme.colorScheme

    PromptPanel(
        onDismiss = { onAnswer(null) },
        icon = HripsIcons.Rows,
        title = title.ifBlank { if (multiple) "Выберите варианты" else "Выберите вариант" },
        subtitle = if (multiple) "Выбрано ${selected.size} из $options" else ruPlural(options, "вариант", "варианта", "вариантов"),
        actions = if (!multiple) null else ({
            PanelButton("Отмена", primary = false) { onAnswer(null) }
            PanelButton(if (selected.isEmpty()) "Готово" else "Готово · ${selected.size}", primary = true) {
                onAnswer(items.filter { !it.header && it.id in selected }.map { it.id })
            }
        }),
    ) {
        if (options > 10) {
            HripsField(
                query,
                { query = it },
                Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp),
                placeholder = { Text("Найти в списке") },
                singleLine = true,
                trailingIcon = { Icon(HripsIcons.Search, null, Modifier.size(22.dp)) },
            )
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(rows.size) { i ->
                when (val row = rows[i]) {
                    is PickRow.Header -> Text(
                        row.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = cs.primary,
                        modifier = Modifier.padding(start = 8.dp, top = if (i == 0) 0.dp else 14.dp, bottom = 6.dp),
                    )
                    is PickRow.Option -> {
                        val item = row.item
                        val checked = item.id in selected
                        PickOptionRow(item, segmentShape(row.index, row.count), checked, multiple) {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            if (multiple) {
                                if (checked) selected.remove(item.id) else selected.add(item.id)
                            } else {
                                onAnswer(listOf(item.id))
                            }
                        }
                    }
                }
            }
            if (rows.isEmpty()) {
                item {
                    Text(
                        "Ничего не найдено",
                        Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun PickOptionRow(item: PickItem, shape: Shape, checked: Boolean, multiple: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (checked) cs.primaryContainer else menuTint(cs), label = "pickRowBg")
    val ink = if (checked) cs.onPrimaryContainer else cs.onSurface
    Surface(
        onClick = onClick,
        enabled = item.enabled,
        shape = shape,
        color = bg,
        contentColor = ink,
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (multiple) {
                val box = RoundedCornerShape(7.dp)
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(box)
                        .background(if (checked) cs.primary else Color.Transparent)
                        .border(2.dp, if (checked) cs.primary else cs.outline, box),
                    contentAlignment = Alignment.Center,
                ) {
                    if (checked) Icon(HripsIcons.Check, null, Modifier.size(16.dp), tint = cs.onPrimary)
                }
                Spacer(Modifier.width(14.dp))
            }
            Text(
                item.label.ifBlank { "—" },
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal),
                color = ink.copy(alpha = if (item.enabled) 1f else 0.38f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (!multiple && checked) {
                Spacer(Modifier.width(12.dp))
                Icon(HripsIcons.Check, null, Modifier.size(22.dp), tint = cs.primary)
            }
        }
    }
}

// ---------------------------------------------------------------- <input type=color>

/** "#rgb", "#rrggbb", с решёткой или без → 0xRRGGBB; остальное — null. */
internal fun parseHexColor(text: String): Int? {
    var s = text.trim().removePrefix("#")
    if (s.length == 3) s = s.map { "$it$it" }.joinToString("")
    if (s.length != 6 || s.any { it.digitToIntOrNull(16) == null }) return null
    return s.toInt(16)
}

/** Формат, который ждёт Gecko: "#rrggbb" строчными. */
internal fun formatHex(rgb: Int): String = String.format(Locale.ROOT, "#%06x", rgb and 0xFFFFFF)

private val HueStops = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { Color.hsv(it, 1f, 1f) }

private fun inkOn(c: Color) = if (c.luminance() > 0.45f) Color.Black.copy(alpha = 0.78f) else Color.White

/**
 * Палитра: квадрат насыщенность × яркость, полоса оттенка, сравнение «было / новый» и код. Готовые кружки
 * остаются только если их предложил сам сайт (<datalist>).
 */
@Composable
internal fun ColorPanel(initial: String, presets: List<String>, onAnswer: (String?) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val start = remember(initial) { parseHexColor(initial) ?: 0x000000 }
    val hsv0 = remember(start) { FloatArray(3).also { android.graphics.Color.colorToHSV(start or OPAQUE, it) } }
    var hue by remember { mutableFloatStateOf(hsv0[0].coerceIn(0f, 360f)) }
    var sat by remember { mutableFloatStateOf(hsv0[1].coerceIn(0f, 1f)) }
    var value by remember { mutableFloatStateOf(hsv0[2].coerceIn(0f, 1f)) }
    var hex by remember { mutableStateOf(formatHex(start).uppercase(Locale.ROOT)) }
    val color = Color.hsv(hue, sat, value)
    val rgb = color.toArgb() and 0xFFFFFF
    val swatches = remember(presets) { presets.mapNotNull { parseHexColor(it) }.distinct() }

    fun syncHex() {
        hex = formatHex(Color.hsv(hue, sat, value).toArgb()).uppercase(Locale.ROOT)
    }
    fun applyRgb(next: Int) {
        val f = FloatArray(3)
        android.graphics.Color.colorToHSV(next or OPAQUE, f)
        // У серых и чёрного оттенка нет: прежний оттенок остаётся, чтобы ползунок не прыгал в красный.
        if (f[1] > 0f && f[2] > 0f) hue = f[0].coerceIn(0f, 360f)
        sat = f[1].coerceIn(0f, 1f)
        value = f[2].coerceIn(0f, 1f)
    }

    PromptPanel(
        onDismiss = { onAnswer(null) },
        icon = HripsIcons.PaletteLine,
        title = "Выберите цвет",
        subtitle = "Квадрат — насыщенность и яркость, полоса — оттенок",
        actions = {
            PanelButton("Отмена", primary = false) { onAnswer(null) }
            PanelButton("Готово", primary = true) { onAnswer(formatHex(rgb)) }
        },
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SatValPlane(hue, sat, value) { s, v ->
                sat = s
                value = v
                syncHex()
            }
            HueBar(hue) {
                hue = it
                syncHex()
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                CompareSwatch(
                    before = Color(start or OPAQUE),
                    after = color,
                    onReset = {
                        applyRgb(start)
                        syncHex()
                    },
                    modifier = Modifier.weight(1f).height(56.dp),
                )
                Spacer(Modifier.width(10.dp))
                HripsField(
                    hex,
                    { t ->
                        val clean = t.filter { it == '#' || it.isLetterOrDigit() }.take(7)
                        hex = clean
                        parseHexColor(clean)?.let { applyRgb(it) }
                    },
                    Modifier.weight(1f),
                    label = { Text("HEX") },
                    singleLine = true,
                    isError = parseHexColor(hex) == null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                    ),
                )
            }
            Text(
                "RGB  ${(rgb shr 16) and 0xFF} · ${(rgb shr 8) and 0xFF} · ${rgb and 0xFF}",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp),
            )
            if (swatches.isNotEmpty()) {
                Text("Цвета сайта", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    swatches.forEach { c ->
                        val active = c == rgb
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color(c or OPAQUE))
                                .border(if (active) 3.dp else 1.dp, if (active) cs.primary else cs.outlineVariant, CircleShape)
                                .clickable(role = Role.Button) {
                                    applyRgb(c)
                                    syncHex()
                                },
                        )
                    }
                }
            }
        }
    }
}

private const val OPAQUE = -0x1000000 // 0xFF000000

@Composable
private fun SatValPlane(hue: Float, sat: Float, value: Float, onChange: (Float, Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val pure = Color.hsv(hue, 1f, 1f)
    val current = Color.hsv(hue, sat, value)
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1.6f)
            .pointerInput(Unit) {
                fun emit(p: Offset) {
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    change((p.x / w).coerceIn(0f, 1f), 1f - (p.y / h).coerceIn(0f, 1f))
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    emit(down.position)
                    drag(down.id) { c ->
                        c.consume()
                        emit(c.position)
                    }
                }
            }
            // Бегунок рисуется поверх и не обрезается скруглением: у края он виден целиком.
            .drawWithContent {
                drawContent()
                val p = Offset(sat * size.width, (1f - value) * size.height)
                drawCircle(Color.Black.copy(alpha = 0.22f), 14.dp.toPx(), p)
                drawCircle(Color.White, 12.5.dp.toPx(), p)
                drawCircle(current, 9.5.dp.toPx(), p)
            }
            .clip(shape)
            .drawBehind {
                drawRect(pure)
                drawRect(Brush.horizontalGradient(listOf(Color.White, Color.White.copy(alpha = 0f))))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            },
    )
}

@Composable
private fun HueBar(hue: Float, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    Box(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .pointerInput(Unit) {
                fun emit(x: Float) {
                    val r = size.height / 2f
                    val span = (size.width - 2f * r).coerceAtLeast(1f)
                    change(((x - r) / span).coerceIn(0f, 1f) * 360f)
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    emit(down.position.x)
                    drag(down.id) { c ->
                        c.consume()
                        emit(c.position.x)
                    }
                }
            }
            .drawWithContent {
                drawContent()
                val r = size.height / 2f
                val c = Offset(r + (hue / 360f) * (size.width - 2f * r), r)
                drawCircle(Color.Black.copy(alpha = 0.22f), r + 1.5.dp.toPx(), c)
                drawCircle(Color.White, r, c)
                drawCircle(Color.hsv(hue, 1f, 1f), r - 3.5.dp.toPx(), c)
            }
            .padding(vertical = 6.dp)
            .clip(CircleShape)
            .background(Brush.horizontalGradient(HueStops)),
    )
}

@Composable
private fun CompareSwatch(before: Color, after: Color, onReset: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Row(modifier.clip(shape).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .background(before)
                .clickable(role = Role.Button, onClickLabel = "Вернуть исходный цвет", onClick = onReset),
            contentAlignment = Alignment.Center,
        ) {
            Text("Было", style = MaterialTheme.typography.labelMedium, color = inkOn(before))
        }
        Box(Modifier.weight(1f).fillMaxHeight().background(after), contentAlignment = Alignment.Center) {
            Text("Новый", style = MaterialTheme.typography.labelMedium, color = inkOn(after))
        }
    }
}
