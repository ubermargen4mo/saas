@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SearchPage(store: Store, onBack: () -> Unit) {
    PageScaffold("Поиск", onBack) {
        SectionTitle("Поисковая система")
        TwoColumnGrid(SearchEngines.all) { e, m ->
            SelectCard(SearchEngines.current == e, { store.setSearchEngine(e) }, m) {
                EngineLogo(e, 32.dp)
                // Узкая карточка на телефоне: длинное имя («DuckDuckGo», «Ответы Mail.ru») слегка уменьшается, а не обрезается.
                Text(
                    e.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = MaterialTheme.typography.titleSmall.fontSize),
                )
            }
        }

        SectionTitle("Ввод")
        Group(
            { s ->
                PanelSwitch(
                    "Подсказки при вводе", "Вводимый текст отправляется выбранной поисковой системе",
                    store.suggestionsOn, { store.updateSuggestions(it) },
                    shape = s,
                )
            },
            { s ->
                PanelItem(
                    "Очистить историю поиска",
                    subtitle = if (store.searches.isEmpty()) "Пока пусто" else "Запросов: ${store.searches.size}",
                    enabled = store.searches.isNotEmpty(),
                    onClick = {
                        store.clearSearches()
                        Notices.show("История поиска очищена")
                    },
                    shape = s,
                )
            },
        )
    }
}

/**
 * Пять разделов одного вида: заголовок и под ним строки-карточки ([LookGroup]). Порядок от общего к частному:
 * тема, главная, вкладки (только планшет), нижняя панель, иконка.
 */
@Composable
internal fun HomePage(app: HripsApp, onBack: () -> Unit) {
    PageScaffold("Внешний вид", onBack) {
        Staged(
            2,
            { ThemeSection(app.store) },
            { StartPageSection(app) },
            { if (isWideWindow()) TabsSection(app.store) },
            { GlassSection(app.store) },
            {
                SectionTitle("Иконка приложения")
                LookGroup(listOf<@Composable (Shape) -> Unit>({ shape -> LookCard(shape, null) { AppIconPicker() } }))
            },
        )
    }
}

@Composable
private fun StartPageSection(app: HripsApp) {
    val store = app.store
    val wideNow = isWideWindow()
    // Сначала открываются настройки того устройства, на котором сейчас окно.
    var tablet by remember(wideNow) { mutableStateOf(wideNow) }
    SectionTitle("Главная страница")
    LookGroup(
        listOf<@Composable (Shape) -> Unit>(
            { shape -> WallpaperCard(app.wallpaper, shape) },
            { shape -> DialPreviewCard(store, shape, tablet) { tablet = it } },
            { shape -> DialColsCard(store, shape, tablet) },
            { shape -> DialSizeCard(store, shape, tablet) },
        ),
    )
}

@Composable
private fun TabsSection(st: Store) {
    SectionTitle(TABLET_TABS)
    LookGroup(
        buildList<@Composable (Shape) -> Unit> {
            add { shape ->
                LookCard(shape, "Вид") {
                    PreviewChoiceRow(
                        options = listOf(TABS_STYLE_STRIP, TABS_STYLE_CLASSIC, TABS_STYLE_INLINE),
                        isSelected = { st.tabsStyle == it },
                        label = { when (it) { TABS_STYLE_STRIP -> "Отдельная полоса"; TABS_STYLE_CLASSIC -> "Классические"; else -> "В строке адреса" } },
                        supporting = { when (it) { TABS_STYLE_STRIP -> "Вкладки в своей строке или сбоку"; TABS_STYLE_CLASSIC -> "Сверху, открытая сливается с панелью"; else -> "Нажатая вкладка становится адресом" } },
                        onSelect = { st.updateTabsStyle(it) },
                    ) { v -> TabsMock(style = v, pos = st.tabsPos) }
                }
            }
            if (st.tabsStyle == TABS_STYLE_STRIP) add { shape ->
                LookCard(shape, "Расположение") {
                    PreviewChoiceRow(
                        options = listOf(TABS_BELOW, TABS_ABOVE, TABS_LEFT),
                        isSelected = { st.tabsPos == it },
                        label = { when (it) { TABS_BELOW -> "Под адресом"; TABS_ABOVE -> "Над адресом"; else -> "Слева" } },
                        onSelect = { st.updateTabsPos(it) },
                    ) { v -> TabsMock(style = TABS_STYLE_STRIP, pos = v) }
                }
            }
            add { shape ->
                LookCard(
                    shape, "Когда показывать",
                    when (st.tabsShow) {
                        TABS_ALWAYS -> "Даже когда открыта одна вкладка"
                        TABS_MORE_THAN_TWO -> "Когда открыто две вкладки и больше"
                        else -> "Панель скрыта. Её можно открыть кнопкой слева в шапке"
                    },
                ) {
                    TileSwitcher(
                        options = listOf(TABS_ALWAYS to "Всегда", TABS_MORE_THAN_TWO to "От 2 вкладок", TABS_NEVER to "Никогда"),
                        selected = st.tabsShow,
                        onSelect = { st.updateTabsShow(it) },
                        description = { null },
                        idleBg = lookIdle(),
                    )
                }
            }
        },
    )
}

@Composable
private fun WallpaperCard(wallpaper: Wallpaper, shape: Shape) {
    val cs = MaterialTheme.colorScheme
    val custom = wallpaper.custom
    val dayPreview by produceState<ImageBitmap?>(null) { value = wallpaper.preview(dark = false, width = 640) }
    val nightPreview by produceState<ImageBitmap?>(null) { value = wallpaper.preview(dark = true, width = 640) }
    LookCard(shape, "Обои") {
        PreviewChoiceRow(
            options = listOf(WALLPAPER_DEFAULT, WALLPAPER_CUSTOM, WALLPAPER_OFF),
            isSelected = { wallpaper.mode == it },
            label = {
                when (it) {
                    WALLPAPER_DEFAULT -> "Зимний лес"
                    WALLPAPER_CUSTOM -> "Своё фото"
                    else -> "Без обоев"
                }
            },
            supporting = {
                when (it) {
                    WALLPAPER_DEFAULT -> "День и ночь по теме"
                    WALLPAPER_CUSTOM -> "Из галереи"
                    else -> "Цвет темы"
                }
            },
            onSelect = { if (it == WALLPAPER_CUSTOM && custom == null) wallpaper.pick?.invoke() else wallpaper.select(it) },
        ) { v ->
            when (v) {
                WALLPAPER_DEFAULT -> Row(Modifier.fillMaxSize()) {
                    // Половины одной сцены: слева день, справа ночь — сразу видно, что обои меняются с темой.
                    listOf(dayPreview to Alignment.CenterStart, nightPreview to Alignment.CenterEnd).forEach { (img, align) ->
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = align)
                        }
                    }
                }
                WALLPAPER_CUSTOM -> Box(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(cs.primaryContainer, cs.tertiaryContainer))),
                    contentAlignment = Alignment.Center,
                ) {
                    if (custom != null) {
                        Image(custom.bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    } else {
                        ShapeBadge(HripsIcons.Image, 44.dp, badge = Badge.FLOWER, container = cs.primary, content = cs.onPrimary)
                    }
                }
                else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Image(
                        painter = painterResource(R.drawable.logo_panda),
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth(0.5f),
                        contentScale = ContentScale.Fit,
                        colorFilter = ColorFilter.tint(cs.onSurfaceVariant),
                    )
                }
            }
        }
        if (custom != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { wallpaper.pick?.invoke() },
                    modifier = Modifier.weight(1f).height(48.dp),
                ) { Text("Другое фото", style = MaterialTheme.typography.titleSmall) }
                HripsTextButton(onClick = { wallpaper.removeCustom() }, modifier = Modifier.height(48.dp)) { Text("Удалить фото") }
            }
        }
    }
}

@Composable
private fun AppIconPicker() {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(AppIcons.current(context)) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppIcon.entries.forEach { icon ->
            RoundChoice(
                icon.title, icon == selected,
                onClick = {
                    if (icon != selected) {
                        if (AppIcons.set(context, icon)) {
                            selected = icon
                            Notices.show("Иконка изменена. На рабочем столе она может обновиться через пару секунд")
                        } else {
                            Notices.show("Не удалось сменить иконку")
                        }
                    }
                },
                modifier = Modifier.width(96.dp),
                size = 76.dp,
            ) { Image(painterResource(icon.preview), null, Modifier.fillMaxSize()) }
        }
    }
}
