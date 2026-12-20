package com.hrips.browser

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun GlassSection(store: Store) {
    val style = store.glass
    val wide = isWideWindow()
    SectionTitle("Нижняя панель")
    PanelSwitch(
        "Жидкое стекло",
        if (wide) "Для нижнего адреса в узком окне" else "Страница видна сквозь адрес и кнопки",
        style.enabled,
        onChange = { store.updateGlass(style.copy(enabled = it)) },
        icon = HripsIcons.Sparkles,
    )
    if (!style.enabled) return

    // Only the sample reacts during a drag. Commit preferences and change Gecko backend once, on release.
    var draft by remember(style) { mutableStateOf(style) }
    val save = { store.updateGlass(draft) }
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp).background(cs.surfaceContainer, HripsShapes.XL).padding(12.dp),
    ) {
        GlassSample(draft)
        Column(Modifier.padding(horizontal = 8.dp)) {
            Spacer(Modifier.height(14.dp))
            GlassSlider("Прозрачность", draft.transparency, GlassStyle.MAX_CLEAR, " %", save) {
                draft = draft.copy(transparency = it)
            }
            GlassSlider("Размытие", draft.blurDp, GlassStyle.MAX_BLUR, " dp", save) {
                draft = draft.copy(blurDp = it)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                GlassSlider("Преломление", draft.refraction, 100, " %", save) {
                    draft = draft.copy(refraction = it)
                }
                GlassSlider("Дисперсия", draft.dispersion, 100, " %", save) {
                    draft = draft.copy(dispersion = it)
                }
            }
        }
        PanelSwitch(
            "Световой контур", null, draft.shine,
            onChange = { store.updateGlass(draft.copy(shine = it)) },
            shape = HripsShapes.L,
        )
        Spacer(Modifier.height(6.dp))
        PanelSwitch(
            "Окна и меню", "Стекло также в диалогах, меню, листах и кнопках переключателя вкладок.", draft.panels,
            onChange = { store.updateGlass(draft.copy(panels = it)) },
            shape = HripsShapes.L,
        )
        Spacer(Modifier.height(6.dp))
        PanelSwitch(
            "Не сворачивать при прокрутке", "Смахните панель вниз, чтобы свернуть вручную.", draft.keepExpanded,
            onChange = { store.updateGlass(draft.copy(keepExpanded = it)) },
            shape = HripsShapes.L,
        )
        Spacer(Modifier.height(6.dp))
        PanelSwitch(
            "Кнопка вкладок справа", "Нажмите для обзора вкладок. Удерживайте для меню.", draft.tabsFirst,
            onChange = { store.updateGlass(draft.copy(tabsFirst = it)) },
            shape = HripsShapes.L,
        )
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    !draft.needsBackdrop -> "Без размытия и преломления используется обычный режим отрисовки."
                    Build.VERSION.SDK_INT < 33 -> "Преломление доступно с Android 13. Фон обновляется вместе со страницей."
                    else -> "Края капсул преломляют страницу, как линза. Фон обновляется вместе со страницей и может увеличить расход заряда."
                },
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
            )
            HripsTextButton(onClick = { store.updateGlass(GlassStyle(enabled = true)) }) { Text("Сбросить") }
        }
    }
}

@Composable
private fun GlassSlider(label: String, value: Int, max: Int, unit: String, onFinish: () -> Unit, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text("$value$unit", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
    val state = remember(max) { SliderState(value.toFloat(), 0, 0f..max.toFloat()) }
    SideEffect { if (state.value.roundToInt() != value) state.value = value.toFloat() }
    Slider(
        state = state,
        onValueChange = { state.value = it; onChange(it.roundToInt()) },
        onValueChangeFinished = onFinish,
        modifier = Modifier.semantics { contentDescription = label; stateDescription = "$value$unit" },
    )
}

/** The same display list filter and the same three shapes as the real phone bar. */
@Composable
private fun GlassSample(style: GlassStyle) {
    val glass = rememberBarGlass(style)
    val palette = rememberBarPalette(glass)
    Box(Modifier.fillMaxWidth().height(108.dp).clip(RoundedCornerShape(23.dp)), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize().glassSource(glass)) {
            drawRect(Brush.linearGradient(listOf(Color(0xFF153D65), Color(0xFF42C9BA), Color(0xFFEF8883))))
            drawCircle(Color(0xFFFFCC8A), size.height * 0.53f, Offset(size.width * 0.71f, size.height * 0.72f))
            drawCircle(Color(0xFF6766C6), size.height * 0.73f, Offset(size.width * 0.25f, size.height * 0.11f))
            for (i in 0..23) {
                val x = size.width * 0.045f * i - size.height
                drawLine(Color.White.copy(alpha = 0.69f), Offset(x, size.height), Offset(x + size.height, 0f), 1.8.dp.toPx())
            }
        }
        Row(
            Modifier.fillMaxWidth().glassStrip(glass).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarPill(palette, Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(HripsIcons.ChevronBack, null, Modifier.size(21.dp)) }
            }
            BarPill(palette, Modifier.height(38.dp).weight(1f)) {
                Row(Modifier.padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(HripsIcons.SiteMenu, null, Modifier.size(17.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text("panda", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(HripsIcons.Refresh, null, Modifier.size(17.dp))
                }
            }
            BarPill(palette, Modifier.size(38.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(if (style.tabsFirst) HripsIcons.StackedTabs else HripsIcons.BarMoreH, null, Modifier.size(21.dp)) }
            }
        }
    }
}
