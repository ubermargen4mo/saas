package com.hrips.browser

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun GlassSection(store: Store) {
    val style = store.glass
    val wide = isWideWindow()
    // Only the sample reacts during a drag. Commit preferences and change Gecko backend once, on release.
    var draft by remember(style) { mutableStateOf(style) }
    val save = { store.updateGlass(draft) }
    SectionTitle("Панель браузера")
    LookGroup(
        buildList<@Composable (Shape) -> Unit> {
            add { shape ->
                PanelSwitch(
                    "Жидкое стекло",
                    if (wide) "Сайт заходит под верхнюю панель и размывается" else "Страница видна сквозь адрес и кнопки",
                    style.enabled,
                    onChange = { store.updateGlass(style.copy(enabled = it)) },
                    shape = shape,
                )
            }
            if (!style.enabled) return@buildList
            add { shape ->
                LookCard(shape, null) {
                    GlassSample(draft)
                    Column {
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
                        Text(
                            when {
                                !draft.needsBackdrop -> "Без размытия и преломления используется обычный режим отрисовки."
                                Build.VERSION.SDK_INT < 33 -> "Преломление доступно с Android 13. Фон обновляется вместе со страницей."
                                else -> "Края капсул преломляют страницу, как линза. Фон обновляется вместе со страницей и может увеличить расход заряда."
                            },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            add { shape ->
                PanelSwitch(
                    "Световой контур", "Тонкий блик по краю капсул", draft.shine,
                    onChange = { store.updateGlass(draft.copy(shine = it)) },
                    shape = shape,
                )
            }
            add { shape ->
                PanelSwitch(
                    "Окна и меню", "Стекло также в диалогах, меню, листах и кнопках переключателя вкладок", draft.panels,
                    onChange = { store.updateGlass(draft.copy(panels = it)) },
                    shape = shape,
                )
            }
            add { shape ->
                PanelSwitch(
                    "Не сворачивать при прокрутке", "Смахните панель вниз, чтобы свернуть вручную", draft.keepExpanded,
                    onChange = { store.updateGlass(draft.copy(keepExpanded = it)) },
                    shape = shape,
                )
            }
            add { shape ->
                PanelSwitch(
                    "Кнопка вкладок справа", "Нажмите для обзора вкладок, удерживайте для меню", draft.tabsFirst,
                    onChange = { store.updateGlass(draft.copy(tabsFirst = it)) },
                    shape = shape,
                )
            }
            add { shape ->
                PanelItem(
                    "Сбросить", subtitle = "Вернуть исходный вид стекла", shape = shape,
                    onClick = { store.updateGlass(GlassStyle(enabled = true)) },
                )
            }
        },
    )
}

@Composable
private fun GlassSlider(label: String, value: Int, max: Int, unit: String, onFinish: () -> Unit, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text("$value$unit", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
    PandaSlider(value, max, label, "$value$unit", onChange, onFinish)
}

/** The same display list filter and the same three shapes as the real phone bar, over a short page that scrolls. */
@Composable
private fun GlassSample(style: GlassStyle) {
    val glass = rememberBarGlass(style)
    val palette = rememberBarPalette(glass)
    Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(22.dp))) {
        // The source is the fixed viewport, so the bar bends exactly the part of the page that is under it.
        PandaArticle(Modifier.matchParentSize().glassSource(glass))
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).fillMaxWidth().glassStrip(glass).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarPill(palette, Modifier.size(HripsLayout.BarHeight)) {
                Box(contentAlignment = Alignment.Center) { Icon(HripsIcons.ChevronBack, null, Modifier.size(24.dp)) }
            }
            BarPill(palette, Modifier.height(HripsLayout.BarHeight).weight(1f)) {
                Row(Modifier.padding(horizontal = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(HripsIcons.SiteMenu, null, Modifier.size(22.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text("Panda", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(HripsIcons.Refresh, null, Modifier.size(22.dp))
                }
            }
            BarPill(palette, Modifier.size(HripsLayout.BarHeight)) {
                Box(contentAlignment = Alignment.Center) { if (style.tabsFirst) TabsIcon(3, null, size = 24.dp) else Icon(HripsIcons.More, null, Modifier.size(24.dp)) }
            }
        }
    }
}

/** Neutral site colours, light or dark after the browser theme, so the glass is judged on a realistic page. */
@Composable
private fun PandaArticle(modifier: Modifier) {
    val light = MaterialTheme.colorScheme.surface.luminance() > 0.18f
    val paper = if (light) Color.White else Color(0xFF121316)
    val ink = if (light) Color(0xFF1B1C1F) else Color(0xFFE9EAEE)
    val muted = if (light) Color(0xFF5F6269) else Color(0xFFA3A6AE)
    val type = MaterialTheme.typography
    Column(
        modifier.background(paper).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // The bottom inset lets the last line scroll clear of the bar.
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 70.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Большая панда: медведь на бамбуковой диете", style = type.titleLarge, fontWeight = FontWeight.Bold, color = ink)
            Text("Природа · 1 минута чтения", style = type.labelMedium, color = muted)
            Image(
                painter = painterResource(R.drawable.glass_article_panda),
                contentDescription = "Панда лежит на деревянном настиле с розой в зубах",
                modifier = Modifier.fillMaxWidth().aspectRatio(PHOTO_ASPECT).clip(RoundedCornerShape(14.dp)),
                contentScale = ContentScale.Crop,
            )
            Text("Большая панда живёт в горных лесах Китая. Это настоящий медведь, хотя почти весь её рацион, около 99 %, состоит из бамбука.", style = type.bodyMedium, color = ink)
            Text("Весь день за едой", style = type.titleMedium, fontWeight = FontWeight.SemiBold, color = ink)
            Text("Бамбук малопитателен, поэтому взрослая панда съедает от 12 до 38 кг в день и тратит на это до 16 часов. Остальное время она в основном отдыхает.", style = type.bodyMedium, color = ink)
            Text("Шестой палец", style = type.titleMedium, fontWeight = FontWeight.SemiBold, color = ink)
            Text("Держать стебли помогает «ложный большой палец». На самом деле это увеличенная кость запястья.", style = type.bodyMedium, color = ink)
            Text("Малыш весом с яблоко", style = type.titleMedium, fontWeight = FontWeight.SemiBold, color = ink)
            Text("Новорождённый детёныш весит около 100 граммов, примерно в 900 раз меньше матери.", style = type.bodyMedium, color = ink)
            Text("Панд становится больше", style = type.titleMedium, fontWeight = FontWeight.SemiBold, color = ink)
            Text("В 2016 году вид перевели из «вымирающих» в «уязвимые». Пандам по-прежнему нужна защита, но охрана лесов уже приносит плоды.", style = type.bodyMedium, color = ink)
        }
    }
}

private const val PHOTO_ASPECT = 720f / 501f
