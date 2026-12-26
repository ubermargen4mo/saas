@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.hrips.browser

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.getValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material3.Button as M3Button
import androidx.compose.material3.FilledTonalButton as M3FilledTonalButton
import androidx.compose.material3.IconButton as M3IconButton
import androidx.compose.material3.TextButton as M3TextButton

/** Пружины всего приложения: периоды и затухание как у .snappy и .smooth в SwiftUI, но короче. */
@Immutable
@Suppress("UNCHECKED_CAST")
internal object PandaMotion : MotionScheme {
    private val spatial = spring<Any>(dampingRatio = 0.85f, stiffness = stiffnessOf(0.40f))
    private val spatialFast = spring<Any>(dampingRatio = 0.78f, stiffness = stiffnessOf(0.30f))
    private val spatialSlow = spring<Any>(dampingRatio = 0.90f, stiffness = stiffnessOf(0.52f))
    private val effects = spring<Any>(dampingRatio = 1f, stiffness = stiffnessOf(0.26f))
    private val effectsFast = spring<Any>(dampingRatio = 1f, stiffness = stiffnessOf(0.18f))
    private val effectsSlow = spring<Any>(dampingRatio = 1f, stiffness = stiffnessOf(0.40f))

    override fun <T> defaultSpatialSpec() = spatial as FiniteAnimationSpec<T>
    override fun <T> fastSpatialSpec() = spatialFast as FiniteAnimationSpec<T>
    override fun <T> slowSpatialSpec() = spatialSlow as FiniteAnimationSpec<T>
    override fun <T> defaultEffectsSpec() = effects as FiniteAnimationSpec<T>
    override fun <T> fastEffectsSpec() = effectsFast as FiniteAnimationSpec<T>
    override fun <T> slowEffectsSpec() = effectsSlow as FiniteAnimationSpec<T>
}

internal val PressGrow = 7.dp

/** Самое короткое касание всё равно видно: кнопка успевает вырасти, прежде чем вернуться. */
private const val MIN_PRESS_MS = 90L

/** Нажатие от 0 до 1 на пружине. Читается только при отрисовке: содержимое кнопки не пересобирается. */
internal class PressMotion {
    private val amount = Animatable(0f)
    val value: Float get() = amount.value

    suspend fun follow(source: InteractionSource) = coroutineScope {
        val down = ArrayList<PressInteraction.Press>(1)
        var since = 0L
        var run: Job? = null
        try {
            source.interactions.collect { i ->
                val was = down.isNotEmpty()
                when (i) {
                    is PressInteraction.Press -> down.add(i)
                    is PressInteraction.Release -> down.remove(i.press)
                    is PressInteraction.Cancel -> down.remove(i.press)
                }
                val now = down.isNotEmpty()
                if (now && !was) {
                    since = System.nanoTime()
                    run?.cancel()
                    run = launch { amount.animateTo(1f, HripsMotion.pressDown()) }
                } else if (!now && was) {
                    val left = MIN_PRESS_MS - (System.nanoTime() - since) / 1_000_000L
                    run = launch {
                        if (left > 0) delay(left)
                        amount.animateTo(0f, HripsMotion.pressRelease())
                    }
                }
            }
        } finally {
            // Кнопка исчезла прямо под пальцем: общая подложка не остаётся увеличенной.
            if (amount.value != 0f) withContext(NonCancellable) { amount.snapTo(0f) }
        }
    }
}

@Composable
internal fun rememberPress(source: InteractionSource): PressMotion {
    val press = remember(source) { PressMotion() }
    LaunchedEffect(press, source) { press.follow(source) }
    return press
}

/** Кнопка под пальцем вырастает и с лёгким отскоком возвращается, как в Safari. */
@Composable
internal fun Modifier.swell(source: InteractionSource, grow: Dp = PressGrow): Modifier {
    val press = rememberPress(source)
    return graphicsLayer {
        val s = swellScale(press.value, size.width, size.height, grow.toPx())
        scaleX = s
        scaleY = s
    }
}

/** Строки списков и меню: ровная подсветка сразу под пальцем и плавное угасание вместо расходящегося круга. */
@Immutable
internal data class PressHighlight(private val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = HighlightNode(interactionSource, color)
}

private class HighlightNode(private val source: InteractionSource, private val color: Color) : Modifier.Node(), DrawModifierNode {
    private val press = Animatable(0f)
    private val still = Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            var presses = 0
            var hovers = 0
            var focuses = 0
            source.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses--
                    is HoverInteraction.Enter -> hovers++
                    is HoverInteraction.Exit -> hovers--
                    is FocusInteraction.Focus -> focuses++
                    is FocusInteraction.Unfocus -> focuses--
                }
                val pressed = presses > 0
                val rest = if (focuses > 0) 0.12f else if (hovers > 0) 0.06f else 0f
                if (i is PressInteraction) launch {
                    if (pressed) press.snapTo(0.10f) else press.animateTo(0f, spring(dampingRatio = 1f, stiffness = stiffnessOf(0.45f), visibilityThreshold = 0.002f))
                } else {
                    launch { still.animateTo(rest, spring(dampingRatio = 1f, stiffness = stiffnessOf(0.2f), visibilityThreshold = 0.002f)) }
                }
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val a = maxOf(press.value, still.value)
        if (a > 0.002f) drawRect(color, alpha = a)
    }
}

/** Мышь и клавиатура: ровная подложка под кнопкой, раз рябь Material выключена. */
@Composable
private fun Modifier.halo(source: InteractionSource): Modifier {
    val focused by source.collectIsFocusedAsState()
    val hovered by source.collectIsHoveredAsState()
    val ink = MaterialTheme.colorScheme.onSurface
    return drawWithContent {
        drawContent()
        val a = if (focused) 0.12f else if (hovered) 0.08f else 0f
        if (a > 0f) drawRoundRect(ink, cornerRadius = CornerRadius(size.minDimension / 2f), alpha = a)
    }
}

/** Кругов от касания у кнопок Material больше нет: вместо них кнопка растёт. */
@Composable
private fun Quiet(content: @Composable () -> Unit) = CompositionLocalProvider(LocalRippleConfiguration provides null, content = content)

/** Тёзки кнопок Material из этого же пакета: вид прежний, нажатие своё. */
@Composable
internal fun IconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Quiet { M3IconButton(onClick, modifier.swell(source).halo(source), enabled = enabled, colors = colors, interactionSource = source, content = content) }
}

@Composable
internal fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    Quiet { M3Button(onClick, modifier.swell(source).halo(source), enabled = enabled, interactionSource = source, content = content) }
}

@Composable
internal fun FilledTonalButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    Quiet { M3FilledTonalButton(onClick, modifier.swell(source).halo(source), enabled = enabled, interactionSource = source, content = content) }
}

@Composable
internal fun TextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Quiet { M3TextButton(onClick, modifier.swell(source).halo(source), enabled = enabled, colors = colors, interactionSource = source, content = content) }
}
