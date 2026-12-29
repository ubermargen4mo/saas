@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.text.BasicText
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
private fun Modifier.choice(selected: Boolean, source: MutableInteractionSource, role: Role, onClick: () -> Unit): Modifier {
    val haptic = LocalHapticFeedback.current
    return selectable(selected = selected, interactionSource = source, indication = null, role = role) {
        if (!selected) haptic.performHapticFeedback(HapticFeedbackType.ToggleOn)
        onClick()
    }
}

@Composable
internal fun PreviewChoiceCard(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    previewRatio: Float = 1.6f,
    preview: @Composable BoxScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, motion.fastSpatialSpec<Float>(), label = "cardScale")
    val ring by animateColorAsState(if (selected) cs.primary else Color.Transparent, motion.fastEffectsSpec<Color>(), label = "cardRing")
    val labelColor by animateColorAsState(if (selected) cs.primary else cs.onSurface, motion.fastEffectsSpec<Color>(), label = "cardLabel")

    Column(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(HripsShapes.L)
            .choice(selected, source, Role.RadioButton, onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .ringOf(3.dp, HripsShapes.L) { ring }
                .padding(6.dp),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(previewRatio)
                    .clip(RoundedCornerShape(22.dp))
                    .background(cs.surface),
                content = preview,
            )
            CheckBadge(selected, Modifier.align(Alignment.TopEnd).padding(10.dp))
        }
        BasicText(
            label,
            Modifier.padding(top = 8.dp, start = 8.dp, end = 8.dp),
            style = MaterialTheme.typography.titleSmall.copy(textAlign = TextAlign.Center),
            color = { labelColor },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (supporting != null) {
            Text(
                supporting,
                Modifier.padding(top = 2.dp, start = 8.dp, end = 8.dp, bottom = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CheckBadge(visible: Boolean, modifier: Modifier, size: Dp = 26.dp) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = scaleIn(motion.fastSpatialSpec<Float>(), initialScale = 0.3f) + fadeIn(motion.fastEffectsSpec<Float>()),
        exit = scaleOut(motion.fastSpatialSpec<Float>(), targetScale = 0.3f) + fadeOut(motion.fastEffectsSpec<Float>()),
    ) {
        Box(Modifier.size(size).clip(CircleShape).background(cs.primary), contentAlignment = Alignment.Center) {
            Icon(HripsIcons.Check, null, Modifier.size(size * 0.7f), tint = cs.onPrimary)
        }
    }
}

@Composable
internal fun <T> PreviewChoiceRow(
    options: List<T>,
    isSelected: (T) -> Boolean,
    label: (T) -> String,
    supporting: ((T) -> String?)? = null,
    onSelect: (T) -> Unit,
    preview: @Composable BoxScope.(T) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        options.forEach { o ->
            PreviewChoiceCard(
                selected = isSelected(o),
                label = label(o),
                supporting = supporting?.invoke(o),
                onClick = { onSelect(o) },
                modifier = Modifier.weight(1f),
                preview = { preview(o) },
            )
        }
    }
}

@Composable
internal fun <T> TileSwitcher(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    description: (T) -> String?,
    modifier: Modifier = Modifier,
    idleBg: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    Column(modifier.fillMaxWidth()) {
        Segments(
            options.size, options.indexOfFirst { it.first == selected }.coerceAtLeast(0), { onSelect(options[it].first) },
            track = idleBg, thumbColor = { cs.primary }, modifier = Modifier.fillMaxWidth().height(46.dp),
        ) { i, near ->
            BasicText(
                options[i].second,
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.titleSmall.copy(textAlign = TextAlign.Center),
                color = { lerp(cs.onSurfaceVariant, cs.onPrimary, near()) },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // Узкий телефон: длинная подпись чуть уменьшается, а не обрезается.
                autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = MaterialTheme.typography.titleSmall.fontSize),
            )
        }
        AnimatedContent(
            targetState = description(selected),
            transitionSpec = {
                fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec())
            },
            label = "tileDescription",
        ) { text ->
            if (text != null) {
                Text(
                    text,
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
            } else {
                Spacer(Modifier.height(0.dp))
            }
        }
    }
}

/**
 * Строки одного раздела «Внешнего вида»: общие скругления и зазоры, как у списков на остальных страницах
 * настроек. Когда строка появляется или уходит, раздел плавно меняет высоту.
 */
@Composable
internal fun LookGroup(rows: List<@Composable (Shape) -> Unit>) {
    Column(
        Modifier.fillMaxWidth().animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        rows.forEachIndexed { i, row -> row(HripsShapes.segment(i, rows.size)) }
    }
}

/** Строка раздела с заголовком и произвольным содержимым: превью, плитки, ползунки. */
@Composable
internal fun LookCard(shape: Shape, title: String?, hint: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().then(if (title != null) Modifier.jumpTarget(title, shape) else Modifier), shape = shape, color = cs.surfaceContainerHigh, contentColor = cs.onSurface) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (title != null) {
                Column {
                    Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    if (hint != null) {
                        Text(hint, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                    }
                }
            }
            content()
        }
    }
}

/** Невыбранная плитка внутри [LookCard]: чуть светлее или темнее самой карточки в любой теме. */
@Composable
internal fun lookIdle(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)

/** Круглый вариант с подписью: цвета темы и иконки приложения. */
@Composable
internal fun RoundChoice(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, motion.fastSpatialSpec<Float>(), label = "roundScale")
    val ring by animateColorAsState(if (selected) cs.primary else Color.Transparent, motion.fastEffectsSpec<Color>(), label = "roundRing")
    val labelColor by animateColorAsState(if (selected) cs.primary else cs.onSurfaceVariant, motion.fastEffectsSpec<Color>(), label = "roundLabel")
    Column(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .choice(selected, source, Role.RadioButton, onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(size)) {
            Box(
                Modifier.fillMaxSize().ringOf(3.dp, CircleShape) { ring }.padding(6.dp).clip(CircleShape),
                content = content,
            )
            CheckBadge(selected, Modifier.align(Alignment.BottomEnd), 22.dp)
        }
        BasicText(
            label,
            Modifier.padding(top = 4.dp, start = 2.dp, end = 2.dp),
            style = MaterialTheme.typography.labelMedium.copy(textAlign = TextAlign.Center),
            color = { labelColor },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private class MockColors(val on: Color, val off: Color, val tile: Color)

private const val BAR_H = 3.1f
private const val STRIP_H = 2.4f
private const val SIDE_W = 18f

@Composable
internal fun TabsMock(style: Int, pos: Int, modifier: Modifier = Modifier, showTabs: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    val c = MockColors(
        on = cs.primary,
        off = cs.onSurface.copy(alpha = 0.12f),
        tile = cs.primaryContainer,
    )
    BoxWithConstraints(modifier.fillMaxSize()) {
        val u = maxWidth / 100
        Column(Modifier.fillMaxSize().padding(horizontal = u * 1.5f, vertical = u * 1.5f)) {
            when {
                style == TABS_STYLE_INLINE -> {
                    if (showTabs) InlineRow(u, c) else ToolbarRow(u, c)
                    PageMock(u, c)
                }
                style == TABS_STYLE_CLASSIC && showTabs -> {
                    ClassicRows(u, c)
                    PageMock(u, c)
                }
                !showTabs -> {
                    ToolbarRow(u, c)
                    PageMock(u, c)
                }
                pos == TABS_LEFT -> {
                    ToolbarRow(u, c)
                    Spacer(Modifier.height(u * 1f))
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        SideTabs(u, c)
                        Column(Modifier.weight(1f).fillMaxHeight()) { PageMock(u, c) }
                    }
                }
                pos == TABS_ABOVE -> {
                    TabsStrip(u, c)
                    Spacer(Modifier.height(u * 1f))
                    ToolbarRow(u, c)
                    PageMock(u, c)
                }
                else -> {
                    ToolbarRow(u, c)
                    Spacer(Modifier.height(u * 1f))
                    TabsStrip(u, c)
                    PageMock(u, c)
                }
            }
        }
    }
}

@Composable
private fun Dot(size: Dp, color: Color) = Box(Modifier.size(size).clip(CircleShape).background(color))

@Composable
private fun Pill(width: Dp, height: Dp, color: Color, modifier: Modifier = Modifier) = Box(modifier.width(width).height(height).clip(CircleShape).background(color))

@Composable
private fun LeftButtons(u: Dp, c: MockColors) {
    Row(horizontalArrangement = Arrangement.spacedBy(u * 0.8f), verticalAlignment = Alignment.CenterVertically) {
        Pill(u * 5.9f, u * BAR_H, c.off)
        Pill(u * 5.9f, u * BAR_H, c.off)
    }
}

@Composable
private fun RightButtons(u: Dp, c: MockColors) {
    Row(horizontalArrangement = Arrangement.spacedBy(u * 0.8f), verticalAlignment = Alignment.CenterVertically) {
        Pill(u * 5.9f, u * BAR_H, c.off)
        Pill(u * 5.9f, u * BAR_H, c.off)
    }
}

@Composable
private fun ToolbarRow(u: Dp, c: MockColors) {
    Row(Modifier.fillMaxWidth().height(u * BAR_H), verticalAlignment = Alignment.CenterVertically) {
        LeftButtons(u, c)
        Spacer(Modifier.weight(1f))
        Pill(u * 43.6f, u * BAR_H, c.off)
        Spacer(Modifier.weight(1f))
        RightButtons(u, c)
    }
}

@Composable
private fun TabsStrip(u: Dp, c: MockColors) {
    Row(Modifier.fillMaxWidth().height(u * STRIP_H).clip(CircleShape).background(c.off).padding(u * 0.3f)) {
        Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(c.on))
        Spacer(Modifier.weight(2f))
    }
}

@Composable
private fun SideTabs(u: Dp, c: MockColors) {
    Column(
        Modifier.width(u * SIDE_W).fillMaxHeight().padding(end = u * 1f).clip(RoundedCornerShape(u * 1.6f)).background(c.off).padding(u * 0.5f),
    ) {
        Box(Modifier.fillMaxWidth().height(u * BAR_H).clip(RoundedCornerShape(u * 1.1f)).background(c.on))
        Pill(u * 9f, u * 0.8f, c.off, Modifier.padding(start = u * 1.2f, top = u * 1.4f))
        Spacer(Modifier.weight(1f))
        Pill(u * 8f, u * 0.8f, c.off, Modifier.padding(start = u * 1.2f, bottom = u * 0.8f))
    }
}

@Composable
private fun ClassicRows(u: Dp, c: MockColors) {
    Row(Modifier.fillMaxWidth().height(u * 5f).padding(start = u * 2.5f), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(u * 25f).fillMaxHeight().drawBehind { drawPath(classicTabPath(size, (u * 1.6f).toPx(), (u * 1.6f).toPx()), c.tile) }, contentAlignment = Alignment.CenterStart) {
            Pill(u * 13f, u * 1.1f, c.on, Modifier.padding(start = u * 3f))
        }
        repeat(2) { Pill(u * 13f, u * 1.1f, c.off, Modifier.padding(start = u * 4.5f)) }
    }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(u * 1.6f)).background(c.tile).padding(u * 1f)) { ToolbarRow(u, c) }
}

@Composable
private fun InlineRow(u: Dp, c: MockColors) {
    Row(Modifier.fillMaxWidth().height(u * BAR_H), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(u * 1.2f)) {
        LeftButtons(u, c)
        Row(Modifier.weight(1f).fillMaxHeight().clip(CircleShape).background(c.off).padding(u * 0.3f)) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.weight(2f).fillMaxHeight().clip(CircleShape).background(c.tile), contentAlignment = Alignment.Center) {
                Box(Modifier.width(u * 12f).height(u * 0.9f).clip(CircleShape).background(c.on))
            }
            Spacer(Modifier.weight(1f))
        }
        RightButtons(u, c)
    }
}

@Composable
private fun ColumnScope.PageMock(u: Dp, c: MockColors) {
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Pill(u * 20f, u * 4.5f, c.off)
            Spacer(Modifier.height(u * 4f))
            Row(horizontalArrangement = Arrangement.spacedBy(u * 3f)) {
                repeat(3) { i ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(u * 1f)) {
                        Box(Modifier.size(u * 5.6f).clip(RoundedCornerShape(u * 1.8f)).background(if (i == 0) c.tile else c.off))
                        Pill(u * 4f, u * 0.7f, c.off)
                    }
                }
            }
        }
    }
}
