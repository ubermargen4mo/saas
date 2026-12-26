@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.material3.TopAppBarState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.statusBarsPadding

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
internal fun Modifier.consumeTaps(): Modifier = clickable(interactionSource = null, indication = null) {}

/** Прокрутка страницы, если её нужно сохранить, пока открыта другая. */
@OptIn(ExperimentalMaterial3Api::class)
internal class PageScroll(val list: ScrollState, val bar: TopAppBarState)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberPageScroll(): PageScroll {
    val list = rememberScrollState()
    val bar = rememberTopAppBarState()
    return remember(list, bar) { PageScroll(list, bar) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageScaffold(title: String, onBack: () -> Unit, scroll: PageScroll = rememberPageScroll(), content: @Composable ColumnScope.() -> Unit) {
    if (LocalSettingsPane.current) {
        // Планшет: «Закрыть» и поиск стоят слева, здесь только заголовок раздела.
        Column(Modifier.fillMaxSize().statusBarsPadding().consumeTaps()) {
            Text(
                title, Modifier.padding(start = 32.dp, end = 32.dp, top = 20.dp, bottom = 12.dp),
                style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            PageColumn(scroll.list, Modifier.weight(1f), content)
        }
        return
    }
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(scroll.bar)
    Scaffold(
        modifier = Modifier.fillMaxSize().consumeTaps().nestedScroll(behavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = { PageTopBar(title, onBack, behavior, onTop = { scroll.list.animateScrollTo(0) }) },
    ) { pad -> PageColumn(scroll.list, Modifier.fillMaxSize().padding(pad), content) }
}

@Composable
private fun PageColumn(scroll: ScrollState, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().topFade(MaterialTheme.colorScheme.surface, rememberTopFade(scroll)).verticalScroll(scroll).padding(horizontal = HripsLayout.PageGutter),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = HripsLayout.PageMaxWidth).fillMaxWidth().padding(bottom = 32.dp), content = content)
    }
}

/**
 * Длинная страница с тяжёлыми превью: первые [first] разделов видны сразу, остальные собираются по одному
 * за кадр, когда страница уже приехала.
 */
@Composable
internal fun Staged(first: Int, vararg parts: @Composable () -> Unit) {
    var ready by rememberSaveable { mutableIntStateOf(first) }
    LaunchedEffect(Unit) {
        if (ready < parts.size) delay(280)
        while (ready < parts.size) {
            ready++
            withFrameNanos { }
        }
    }
    parts.forEachIndexed { i, part -> if (i < ready) part() }
}

/** Настройка, к которой нужно прокрутить страницу после выбора в поиске. */
internal class SettingJump {
    var title by mutableStateOf<String?>(null)
}

internal val LocalSettingJump = staticCompositionLocalOf<SettingJump?> { null }

/** Найденная в поиске строка сама прокручивается в видимую часть и коротко подсвечивается. */
@Composable
internal fun Modifier.jumpTarget(title: String, shape: Shape = RectangleShape): Modifier {
    val jump = LocalSettingJump.current ?: return this
    if (jump.title != title) return this
    val view = remember { BringIntoViewRequester() }
    val glow = remember { Animatable(0f) }
    val color = MaterialTheme.colorScheme.primary
    val room = with(LocalDensity.current) { 160.dp.toPx() }
    LaunchedEffect(jump, title) {
        delay(300)
        view.bringIntoView(Rect(0f, -room, 1f, room * 1.5f))
        glow.animateTo(1f, tween(180))
        delay(500)
        glow.animateTo(0f, tween(500))
        jump.title = null
    }
    return bringIntoViewRequester(view).drawWithContent {
        drawContent()
        if (glow.value > 0f) drawOutline(shape.createOutline(size, layoutDirection, this), color, alpha = 0.22f * glow.value)
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.jumpTarget(text).padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp),
    )
}

private fun segment(i: Int, n: Int): Shape = HripsShapes.segment(i, n)

@Composable
internal fun <T> GroupOf(items: List<T>, row: @Composable (T, Shape) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items.forEachIndexed { i, item -> row(item, segment(i, items.size)) }
    }
}

@Composable
internal fun Group(vararg rows: @Composable (Shape) -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { i, row -> row(segment(i, rows.size)) }
    }
}

/** Строка главного списка: цветной кружок со значком, название и то, что сейчас выбрано. */
@Composable
internal fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    shape: Shape,
    onClick: () -> Unit,
    tone: Int = 0,
    selected: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val t = toneOf(tone)
    val ink = if (selected) cs.onSecondaryContainer else cs.onSurface
    PressSurface(
        onClick = onClick, corners = (if (selected) HripsShapes.L else shape).asCorners(),
        color = if (selected) cs.secondaryContainer else cs.surfaceContainerHigh, contentColor = ink,
        grow = 0.dp, modifier = Modifier.fillMaxWidth(),
    ) {
        RowBody(
            title, subtitle, ink = ink, muted = if (selected) ink.copy(alpha = 0.8f) else cs.onSurfaceVariant,
            leading = {
                Box(Modifier.size(40.dp).clip(CircleShape).background(t.solid), contentAlignment = Alignment.Center) {
                    Icon(icon, null, Modifier.size(22.dp), tint = t.onSolid)
                }
            },
        )
    }
}
