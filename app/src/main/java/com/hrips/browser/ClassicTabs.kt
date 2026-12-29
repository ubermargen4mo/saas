package com.hrips.browser

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp

/**
 * Классические вкладки планшета: стоят над панелью адреса, открытая одного цвета с панелью и плавно в неё переходит.
 * [paper] цвет панели и открытой вкладки, [idle] подложка остальных (нужна только поверх обоев).
 */
internal class ClassicHeader(val paper: Color, val idle: Color, val paperNow: State<Color>, val track: State<Color>, val trackAlpha: State<Float>)

internal val ClassicEdge = 12.dp
internal val ClassicAdd = 44.dp
internal val ClassicMinWidth = 120.dp
internal val ClassicMaxWidth = 240.dp
private val ClassicFoot = 9.dp
private val ClassicCorner = 11.dp
internal val ClassicTabShape = RoundedCornerShape(topStart = ClassicCorner, topEnd = ClassicCorner)

@Composable
internal fun rememberClassicHeader(tabsVisible: Boolean): ClassicHeader {
    val cs = MaterialTheme.colorScheme
    val overArt = LocalHeaderFill.current
    val glass = LocalHeaderGlass.current != null
    // Почти чёрную шапку затемнять некуда. У цветных сайтов темнеет дорожка: светлый текст на панели не бледнеет.
    val dark = cs.surface.luminance() < 0.03f
    val paper = when {
        overArt != null -> overArt
        dark -> lerp(cs.surface, cs.onSurface, 0.10f).copy(alpha = if (glass) 0.76f else 1f)
        else -> cs.surface.copy(alpha = if (glass) 0.76f else 1f)
    }
    val idle = overArt?.let { it.copy(alpha = it.alpha * 0.62f) } ?: paper.copy(alpha = 0f)
    val track = if (overArt != null || dark) Color.Transparent else Color.Black.copy(alpha = if (cs.surface.luminance() > 0.5f) 0.08f else 0.22f)
    val paperNow = animateColorAsState(paper, tween(250), label = "classicPaper")
    val trackNow = animateColorAsState(track, tween(250), label = "classicTrack")
    val trackAlpha = animateFloatAsState(if (tabsVisible) 1f else 0f, tween(220), label = "classicTrackAlpha")
    return remember(paper, idle, paperNow, trackNow, trackAlpha) { ClassicHeader(paper, idle, paperNow, trackNow, trackAlpha) }
}

/** Дорожка под вкладками вместе со строкой состояния. Без вкладок вся шапка цвета панели. */
internal fun Modifier.classicTrack(header: ClassicHeader?): Modifier = if (header == null) this else drawBehind {
    drawRect(header.track.value, alpha = header.trackAlpha.value)
}

internal fun Modifier.classicPaper(header: ClassicHeader?): Modifier = if (header == null) this else drawBehind { drawRect(header.paperNow.value) }

/** Контур открытой вкладки: скруглённый верх и вогнутые уголки снизу. Уголки выходят за ширину вкладки на [foot]. */
internal fun classicTabPath(size: Size, corner: Float, foot: Float): Path = Path().apply {
    val w = size.width
    val h = size.height
    moveTo(-foot, h)
    quadraticTo(0f, h, 0f, h - foot)
    lineTo(0f, corner)
    quadraticTo(0f, 0f, corner, 0f)
    lineTo(w - corner, 0f)
    quadraticTo(w, 0f, w, corner)
    lineTo(w, h - foot)
    quadraticTo(w, h, w + foot, h)
    close()
}

/** За этим модификатором нужен свой размер (fillMaxSize): Surface внутри выше вкладки из-за минимума под палец. */
internal fun Modifier.classicTab(joined: Boolean, color: () -> Color): Modifier = drawWithCache {
    val corner = ClassicCorner.toPx()
    val path = if (joined) classicTabPath(size, corner, ClassicFoot.toPx()) else null
    val gap = 4.dp.toPx()
    onDrawBehind {
        val c = color()
        if (path != null) drawPath(path, c)
        else if (c.alpha > 0f) drawRoundRect(c, Offset.Zero, Size(size.width, size.height - gap), CornerRadius(corner))
    }
}

/** На сплошной панели кнопкам не нужны ни заливка поверх обоев, ни собственное стекло. */
@Composable
internal fun ClassicControls(on: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalHeaderFill provides if (on) null else LocalHeaderFill.current,
        LocalHeaderGlass provides if (on) null else LocalHeaderGlass.current,
        content = content,
    )
}

/** «+» планшета: нажатие открывает вкладку, удержание показывает новую, приватную и недавно закрытые. */
@Composable
internal fun NewTabButton(browser: Browser, modifier: Modifier = Modifier) {
    val haptic = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    Box {
        BarButton(
            modifier = modifier,
            onClick = { browser.newTab(incognito = browser.current.isPrivate) },
            onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                menu = true
            },
            longClickLabel = "Недавно закрытые",
        ) { Icon(HripsIcons.Add, "Новая вкладка", Modifier.size(24.dp)) }
        NewTabMenu(
            visible = menu,
            onDismiss = { menu = false },
            browser = browser,
            fromBottom = false,
            showClosed = !browser.current.isPrivate,
            onNew = { browser.newTab(incognito = it) },
        )
    }
}
