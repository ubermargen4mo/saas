package com.hrips.browser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex

/**
 * Стеклянная шапка планшета. Страница лежит под ней и под строкой состояния, как в Safari:
 *  - страница в самом начале: её содержимое отодвинуто вниз на высоту шапки (расширение «Цвет страницы»), а полоса
 *    над ним закрашена цветом верха сайта. Размывать нечего, поэтому видно только продолжение сайта и капсулы;
 *  - страница прокручена: под шапкой проявляется её размытая копия, к нижнему краю сходит на нет.
 * Размытие одно на всю шапку, в четверть размера. Капсулы преломляют ту же картинку и своего размытия не считают.
 */
internal val LocalHeaderGlass = compositionLocalOf<BarGlass?> { null }

/** Слабее этого текст страницы спорил бы со значками: шапка шире телефонных капсул. */
internal const val HEADER_MIN_BLUR = 16

private val HeaderFade = 18.dp

internal fun headerGlassStyle(style: GlassStyle): GlassStyle = style.copy(blurDp = maxOf(style.blurDp, HEADER_MIN_BLUR))

/** Шапка не занимает места в колонке: страница получает всю высоту. [onHeight] сообщает, сколько она закрывает. */
internal fun Modifier.floatOverPage(on: Boolean, onHeight: (Int) -> Unit): Modifier = if (!on) this else zIndex(1f).layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    onHeight(p.height)
    layout(p.width, 0) { p.place(0, 0) }
}

/** Отступ сверху, который читается при раскладке: смена высоты шапки не пересобирает содержимое. */
internal fun Modifier.topGap(px: () -> Int): Modifier = layout { measurable, constraints ->
    val gap = px().coerceAtLeast(0)
    val p = measurable.measure(constraints.offset(vertical = -gap))
    layout(p.width, constraints.constrainHeight(p.height + gap)) { p.place(0, gap) }
}

private fun androidx.compose.ui.unit.Constraints.constrainHeight(h: Int) = h.coerceIn(minHeight, maxHeight)

/** Поля списка, верхнее из которых меняется вместе с шапкой без пересборки списка. */
internal class HeaderPadding(private val base: PaddingValues, private val top: () -> Dp) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection) = base.calculateLeftPadding(layoutDirection)
    override fun calculateRightPadding(layoutDirection: LayoutDirection) = base.calculateRightPadding(layoutDirection)
    override fun calculateTopPadding() = base.calculateTopPadding() + top()
    override fun calculateBottomPadding() = base.calculateBottomPadding()
}

/** Обои главной под всем окном: стекло видит их вместе с ярлыками. */
@Composable
internal fun glassUnder(glass: BarGlass?): Modifier {
    val scene = glass?.scene ?: return Modifier
    val layer = rememberGraphicsLayer()
    DisposableEffect(scene, layer) {
        scene.under = layer
        onDispose { if (scene.under === layer) scene.under = null }
    }
    return remember(scene, layer) {
        Modifier.onGloballyPositioned { scene.underBounds = Rect(it.positionInRoot(), it.size.toSize()) }.drawWithContent {
            if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            } else drawContent()
        }
    }
}

/** Шапка целиком. [scrolled]: под ней есть что размывать. */
@Composable
internal fun HeaderFrame(glass: BarGlass?, scrolled: Boolean, content: @Composable () -> Unit) {
    val scene = glass?.scene
    if (scene == null) {
        content()
        return
    }
    val tint = MaterialTheme.colorScheme.surface
    val veil = animateFloatAsState(if (scrolled) 1f else 0f, tween(220), label = "headerVeil")
    DisposableEffect(scene) { onDispose { scene.strip = Rect.Zero } }
    // Касания мимо кнопок не должны попадать по ссылкам, спрятанным под размытием.
    Box(Modifier.glassStrip(glass).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
        Spacer(
            Modifier
                .matchParentSize()
                .layout { m, c ->
                    val p = m.measure(androidx.compose.ui.unit.Constraints.fixed(c.maxWidth, c.maxHeight + HeaderFade.roundToPx()))
                    layout(c.maxWidth, c.maxHeight) { p.place(0, 0) }
                }
                .onGloballyPositioned { scene.strip = Rect(it.positionInRoot(), it.size.toSize()) }
                .graphicsLayer {
                    alpha = veil.value
                    clip = true
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithCache {
                    val solid = (1f - HeaderFade.toPx() * 2f / size.height).coerceIn(0f, 1f)
                    val mask = Brush.verticalGradient(0f to Color.Black, solid to Color.Black, 1f to Color.Transparent)
                    onDrawBehind {
                        if (veil.value <= 0.01f || !scene.ready || !drawContext.canvas.nativeCanvas.isHardwareAccelerated) return@onDrawBehind
                        with(scene) { drawBehindGlass(strip.topLeft) }
                        drawRect(tint, alpha = 0.28f)
                        drawRect(mask, blendMode = BlendMode.DstIn)
                    }
                },
        )
        content()
    }
}

/** Общая подложка кнопок, адреса и вкладок шапки: стекло или ровная заливка. */
@Composable
internal fun HeaderPill(modifier: Modifier = Modifier, press: Boolean = false, content: @Composable () -> Unit) {
    val glass = LocalHeaderGlass.current
    when {
        glass != null -> BarPill(rememberBarPalette(glass), modifier, pressHost = press, content = content)
        press -> PressSurface(modifier, color = flatFill(), content = content)
        else -> Box(modifier.clip(CircleShape).background(flatFill()), propagateMinConstraints = true) { content() }
    }
}
