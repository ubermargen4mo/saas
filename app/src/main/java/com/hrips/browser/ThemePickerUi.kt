@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private class ThemePreset(val name: String, val argb: Int)

private val ThemePresets = listOf(
    ThemePreset("Panda", 0xFF0C4A6E.toInt()),
    ThemePreset("Синий", 0xFF2F6BFF.toInt()),
    ThemePreset("Небесный", 0xFF1E9BE8.toInt()),
    ThemePreset("Бирюзовый", 0xFF00A6A6.toInt()),
    ThemePreset("Зелёный", 0xFF2E9E4F.toInt()),
    ThemePreset("Лайм", 0xFF7CB518.toInt()),
    ThemePreset("Жёлтый", 0xFFE8B400.toInt()),
    ThemePreset("Оранжевый", 0xFFF07A12.toInt()),
    ThemePreset("Красный", 0xFFE03A3A.toInt()),
    ThemePreset("Розовый", 0xFFEA4C89.toInt()),
    ThemePreset("Пурпурный", 0xFFB93FC9.toInt()),
    ThemePreset("Фиолетовый", 0xFF7A4FE0.toInt()),
    ThemePreset("Индиго", 0xFF4C5BD4.toInt()),
    ThemePreset("Кофейный", 0xFF8B5E3C.toInt()),
    ThemePreset("Графит", 0xFF5F6B73.toInt()),
)

private const val OPAQUE = 0xFF000000.toInt()

@Composable
internal fun ThemeSection(store: Store) {
    var paletteOpen by remember { mutableStateOf(false) }
    SectionTitle("Тема")
    LookGroup(
        buildList<@Composable (Shape) -> Unit> {
            add { shape -> ThemeModeCard(store, shape) }
            add { shape -> ThemeSwatchesCard(store, shape) }
            add { shape -> CustomColorRow(store, paletteOpen, shape) { paletteOpen = !paletteOpen } }
            if (paletteOpen) add { shape ->
                Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                    ColorPicker(store)
                }
            }
        },
    )
}

@Composable
private fun ThemeModeCard(store: Store, shape: Shape) {
    val ctx = LocalContext.current
    val seed = store.themeSeed
    val light = remember(ctx, seed) { if (seed == THEME_AUTO) defaultScheme(ctx, false) else seedScheme(Color(seed), false) }
    val night = remember(ctx, seed) { if (seed == THEME_AUTO) defaultScheme(ctx, true) else seedScheme(Color(seed), true) }
    LookCard(shape, "Оформление") {
        PreviewChoiceRow(
            options = listOf(THEME_MODE_SYSTEM, THEME_MODE_LIGHT, THEME_MODE_DARK),
            isSelected = { store.themeMode == it },
            label = { when (it) { THEME_MODE_SYSTEM -> "Системное"; THEME_MODE_LIGHT -> "Светлое"; else -> "Тёмное" } },
            onSelect = { store.updateThemeMode(it) },
        ) { mode ->
            when (mode) {
                THEME_MODE_SYSTEM -> Row(Modifier.fillMaxSize()) {
                    MiniWindow(light, Modifier.weight(1f))
                    MiniWindow(night, Modifier.weight(1f))
                }
                THEME_MODE_LIGHT -> MiniWindow(light)
                else -> MiniWindow(night)
            }
        }
    }
}

/** Окно браузера в миниатюре: адресная строка, плитки и кнопка в цветах схемы [s]. */
@Composable
private fun MiniWindow(s: ColorScheme, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().background(s.surface).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(s.surfaceContainerHighest))
        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(s.primaryContainer, s.secondaryContainer, s.tertiaryContainer).forEach { c ->
                Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(c))
            }
        }
        Box(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(s.primary))
    }
}

@Composable
private fun ThemeSwatchesCard(store: Store, shape: Shape) {
    val ctx = LocalContext.current
    val dark = isAppDark()
    val seed = store.themeSeed
    val auto = remember(ctx, dark) { defaultScheme(ctx, dark) }
    val cells = remember { listOf("Системный" to THEME_AUTO) + ThemePresets.map { it.name to it.argb } }
    LookCard(shape, "Цвет") {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 600.dp) 8 else 4
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                cells.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { (name, argb) ->
                            val scheme = if (argb == THEME_AUTO) auto else remember(argb, dark) { seedScheme(Color(argb), dark) }
                            RoundChoice(name, seed == argb, { store.updateThemeSeed(argb) }, Modifier.weight(1f)) {
                                Canvas(Modifier.fillMaxSize()) {
                                    drawCircle(scheme.primaryContainer)
                                    drawArc(scheme.primary, 90f, 180f, true)
                                    drawArc(scheme.tertiary, 0f, 90f, true)
                                }
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomColorRow(store: Store, open: Boolean, shape: Shape, onToggle: () -> Unit) {
    val seed = store.themeSeed
    val isCustom = seed != THEME_AUTO && ThemePresets.none { it.argb == seed }
    val chevron by androidx.compose.animation.core.animateFloatAsState(
        if (open) 180f else 0f, MaterialTheme.motionScheme.fastSpatialSpec<Float>(), label = "customChevron",
    )
    PanelItem(
        "Свой цвет",
        subtitle = if (isCustom) "#%06X".format(seed and 0xFFFFFF) else "Палитра, RGB и HEX",
        onClick = onToggle,
        shape = shape,
        trailing = {
            if (isCustom) Box(Modifier.size(24.dp).clip(CircleShape).background(Color(seed)))
            Icon(HripsIcons.ChevronDown, null, Modifier.graphicsLayer { rotationZ = chevron }, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
    )
}

private class PickerState(initial: Int) {
    var argb by mutableIntStateOf(initial or OPAQUE)
        private set
    var h by mutableFloatStateOf(0f)
        private set
    var s by mutableFloatStateOf(0f)
        private set
    var v by mutableFloatStateOf(0f)
        private set

    init { syncHsv() }

    private fun syncHsv() {
        val a = FloatArray(3)
        android.graphics.Color.colorToHSV(argb, a)
        if (a[1] > 0.001f && a[2] > 0.001f) h = a[0]
        s = a[1]
        v = a[2]
    }

    fun fromHsv(hue: Float, sat: Float, value: Float) {
        h = hue.coerceIn(0f, 360f)
        s = sat.coerceIn(0f, 1f)
        v = value.coerceIn(0f, 1f)
        argb = android.graphics.Color.HSVToColor(floatArrayOf(h, s, v))
    }

    fun fromArgb(color: Int) {
        argb = color or OPAQUE
        syncHsv()
    }

    val r get() = (argb shr 16) and 0xFF
    val g get() = (argb shr 8) and 0xFF
    val b get() = argb and 0xFF
}

@Composable
private fun ColorPicker(store: Store) {
    val ctx = LocalContext.current
    val dark = isAppDark()
    val scope = rememberCoroutineScope()
    val start = remember { if (store.themeSeed != THEME_AUTO) store.themeSeed else defaultScheme(ctx, dark).primary.toArgb() }
    val st = remember { PickerState(start) }
    val lastEmitted = remember { intArrayOf(start or OPAQUE) }
    val job = remember { arrayOfNulls<Job>(1) }

    fun commit() {
        val a = st.argb
        lastEmitted[0] = a
        job[0]?.cancel()
        job[0] = scope.launch {
            delay(120)
            store.updateThemeSeed(a)
        }
    }

    LaunchedEffect(store.themeSeed) {
        val sd = store.themeSeed
        if (sd != THEME_AUTO && sd != lastEmitted[0]) {
            lastEmitted[0] = sd
            st.fromArgb(sd)
        }
    }

    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SvSquare(st, ::commit)

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Оттенок", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            GradientSlider(
                value = st.h / 360f,
                colors = HueStops,
                thumb = Color(android.graphics.Color.HSVToColor(floatArrayOf(st.h, 1f, 1f))),
                onChange = { st.fromHsv(it * 360f, st.s, st.v); commit() },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("RGB", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            RgbRow("R", st.r, Color(0, st.g, st.b), Color(255, st.g, st.b), Color(st.argb)) { st.fromArgb(android.graphics.Color.rgb(it, st.g, st.b)); commit() }
            RgbRow("G", st.g, Color(st.r, 0, st.b), Color(st.r, 255, st.b), Color(st.argb)) { st.fromArgb(android.graphics.Color.rgb(st.r, it, st.b)); commit() }
            RgbRow("B", st.b, Color(st.r, st.g, 0), Color(st.r, st.g, 255), Color(st.argb)) { st.fromArgb(android.graphics.Color.rgb(st.r, st.g, it)); commit() }
        }

        HexField(st.argb) { st.fromArgb(it); commit() }
    }
}

private val HueStops = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map {
    Color(android.graphics.Color.HSVToColor(floatArrayOf(it, 1f, 1f)))
}

private suspend fun PointerInputScope.trackPresses(onHold: (Boolean) -> Unit = {}, onPosition: (Offset) -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    onHold(true)
    onPosition(down.position)
    down.consume()
    do {
        val event = awaitPointerEvent()
        event.changes.forEach { c ->
            if (c.pressed) {
                onPosition(c.position)
                c.consume()
            }
        }
    } while (event.changes.any { it.pressed })
    onHold(false)
}

@Composable
private fun SvSquare(st: PickerState, onChange: () -> Unit) {
    val cb by rememberUpdatedState(onChange)
    val hueColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(st.h, 1f, 1f)))
    Box(
        Modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(HripsShapes.M)
            .pointerInput(Unit) {
                trackPresses { p ->
                    if (size.width > 0 && size.height > 0) {
                        st.fromHsv(st.h, (p.x / size.width).coerceIn(0f, 1f), 1f - (p.y / size.height).coerceIn(0f, 1f))
                        cb()
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.horizontalGradient(listOf(Color.White, hueColor)))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val c = Offset(st.s * size.width, (1f - st.v) * size.height)
            drawCircle(Color.Black.copy(alpha = 0.3f), 14.dp.toPx(), c, style = Stroke(1.dp.toPx()))
            drawCircle(Color.White, 12.dp.toPx(), c, style = Stroke(3.dp.toPx()))
            drawCircle(Color(st.argb), 9.dp.toPx(), c)
        }
    }
}

@Composable
private fun GradientSlider(
    value: Float,
    colors: List<Color>,
    thumb: Color,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cb by rememberUpdatedState(onChange)
    var held by remember { mutableStateOf(false) }
    val lift = animateFloatAsState(if (held) 1f else 0f, HripsMotion.pressRelease(), label = "hueLift")
    Box(
        modifier
            .fillMaxWidth()
            .height(32.dp)
            .pointerInput(Unit) {
                val r = 14.dp.toPx()
                trackPresses({ held = it }) { p ->
                    val span = size.width - 2 * r
                    if (span > 0f) cb(((p.x - r) / span).coerceIn(0f, 1f))
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = 14.dp.toPx()
            val track = 14.dp.toPx()
            drawRoundRect(
                Brush.horizontalGradient(colors),
                topLeft = Offset(0f, (size.height - track) / 2f),
                size = Size(size.width, track),
                cornerRadius = CornerRadius(track / 2f),
            )
            val cx = r + value.coerceIn(0f, 1f) * (size.width - 2 * r)
            val cy = size.height / 2f
            val knob = r * (1f + 0.22f * lift.value)
            drawCircle(Color.Black.copy(alpha = 0.25f), knob + 1.dp.toPx(), Offset(cx, cy))
            drawCircle(Color.White, knob, Offset(cx, cy))
            drawCircle(thumb, knob - 3.dp.toPx(), Offset(cx, cy))
        }
    }
}

@Composable
private fun RgbRow(label: String, value: Int, from: Color, to: Color, thumb: Color, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.width(14.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        GradientSlider(
            value = value / 255f,
            colors = listOf(from, to),
            thumb = thumb,
            onChange = { onChange((it * 255f).roundToInt()) },
            modifier = Modifier.weight(1f),
        )
        NumberBox(value, onChange)
    }
}

@Composable
private fun NumberBox(value: Int, onChange: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var text by remember(value) { mutableStateOf(value.toString()) }
    BasicTextField(
        value = text,
        onValueChange = { raw ->
            val digits = raw.filter { it.isDigit() }.take(3)
            text = digits
            digits.toIntOrNull()?.let { onChange(it.coerceIn(0, 255)) }
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface, textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        cursorBrush = SolidColor(cs.primary),
        modifier = Modifier
            .width(58.dp)
            .height(40.dp)
            .clip(CircleShape)
            .background(cs.surfaceContainerHighest)
            .onFocusChanged { if (!it.isFocused) text = value.toString() },
        decorationBox = { inner -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { inner() } },
    )
}

@Composable
private fun HexField(argb: Int, onChange: (Int) -> Unit) {
    var text by remember(argb) { mutableStateOf("%06X".format(argb and 0xFFFFFF)) }
    HripsField(
        value = text,
        onValueChange = { raw ->
            val clean = raw.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }.take(6).uppercase()
            text = clean
            if (clean.length == 6) onChange(OPAQUE or clean.toInt(16))
        },
        singleLine = true,
        label = { Text("HEX-код") },
        placeholder = { Text("RRGGBB") },
        isError = text.length != 6,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Ascii),
        trailingIcon = { Box(Modifier.size(24.dp).clip(CircleShape).background(Color(argb))) },
    )
}
