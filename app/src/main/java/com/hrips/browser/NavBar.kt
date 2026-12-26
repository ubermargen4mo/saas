package com.hrips.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val BAR_ROW = 56.dp
private val BAR_CONTROL = 44.dp
private val LARGE_TITLE = 56.dp

/** Ширина заголовка посередине: по бокам одинаковое место, чтобы он не съезжал из-за кнопок. */
internal fun centredTitleWidth(full: Int, lead: Int, trail: Int, gap: Int): Int =
    (full - 2 * (maxOf(lead, trail) + gap)).coerceAtLeast(0)

/** Маленький заголовок появляется в последней трети, когда большой уже почти ушёл под кнопки. */
internal fun smallTitleAlpha(collapsed: Float): Float = ((collapsed - 0.66f) / 0.34f).coerceIn(0f, 1f)

internal fun largeTitleAlpha(collapsed: Float): Float = (1f - (collapsed - 0.3f) / 0.5f).coerceIn(0f, 1f)

/**
 * Шапка раздела как в iOS: крупный заголовок слева уходит вверх вместе со списком, а в строке кнопок посередине
 * проявляется маленький. Кнопки справа лежат в одной капсуле. Сдвиг читается при раскладке и отрисовке,
 * поэтому прокрутка ничего не пересобирает.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PageTopBar(
    title: String,
    onBack: () -> Unit,
    scroll: TopAppBarScrollBehavior,
    actions: @Composable RowScope.() -> Unit = {},
    maxWidth: Dp = HripsLayout.PageMaxWidth + HripsLayout.PageGutter * 2,
    onTop: (suspend () -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val scope = rememberCoroutineScope()
    val state = scroll.state
    val density = LocalDensity.current
    val largePx = with(density) { (LARGE_TITLE * fontScale.coerceAtLeast(1f)).toPx() }
    SideEffect { if (state.heightOffsetLimit != -largePx) state.heightOffsetLimit = -largePx }

    Box(
        Modifier.fillMaxWidth().background(cs.surface).windowInsetsPadding(TopAppBarDefaults.windowInsets),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = maxWidth).fillMaxWidth().then(
                // Только для пальца: TalkBack и клавиатура не получают лишнюю кнопку.
                if (onTop == null) Modifier else Modifier.pointerInput(scroll) { detectTapGestures { scope.launch { toTop(state, onTop) } } },
            ),
        ) {
            Layout(
                content = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(BAR_CONTROL),
                        colors = IconButtonDefaults.iconButtonColors(containerColor = cs.surfaceContainerHigh),
                    ) { Icon(HripsIcons.ChevronBack.variant(2.2f), "Назад") }
                    Text(
                        title,
                        // Для TalkBack заголовок один, большой.
                        Modifier.graphicsLayer { alpha = smallTitleAlpha(state.collapsedFraction) }.clearAndSetSemantics { },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = type.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = cs.onSurface,
                    )
                    Row(
                        Modifier.height(BAR_CONTROL).clip(CircleShape).background(cs.surfaceContainerHigh),
                        verticalAlignment = Alignment.CenterVertically, content = actions,
                    )
                },
                modifier = Modifier.fillMaxWidth().height(BAR_ROW).padding(horizontal = HripsLayout.PageGutter),
            ) { parts, c ->
                val loose = c.copy(minWidth = 0, minHeight = 0)
                val back = parts[0].measure(loose)
                val trail = parts[2].measure(loose)
                val text = parts[1].measure(loose.copy(maxWidth = centredTitleWidth(c.maxWidth, back.width, trail.width, 8.dp.roundToPx())))
                layout(c.maxWidth, c.maxHeight) {
                    back.placeRelative(0, (c.maxHeight - back.height) / 2)
                    text.placeRelative((c.maxWidth - text.width) / 2, (c.maxHeight - text.height) / 2)
                    trail.placeRelative(c.maxWidth - trail.width, (c.maxHeight - trail.height) / 2)
                }
            }
            Box(
                Modifier.fillMaxWidth().clipToBounds().layout { m, c ->
                    val full = largePx.roundToInt()
                    val shift = state.heightOffset.coerceIn(-largePx, 0f)
                    val p = m.measure(c.copy(minHeight = full, maxHeight = full))
                    layout(p.width, (full + shift).roundToInt()) { p.place(0, shift.roundToInt()) }
                },
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    title,
                    Modifier.padding(horizontal = HripsLayout.PageGutter + 4.dp)
                        .graphicsLayer { alpha = largeTitleAlpha(state.collapsedFraction) }.semantics { heading() },
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = type.headlineLarge.copy(fontWeight = FontWeight.Bold), color = cs.onSurface,
                )
            }
        }
    }
}
