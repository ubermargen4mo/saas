package com.hrips.browser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal class PillPress {
    val motion = PressMotion()
}

internal val LocalPillPress = compositionLocalOf<PillPress?> { null }

/** Подложка растёт вместе со значками. */
internal fun Modifier.pillSwell(host: PillPress): Modifier = graphicsLayer {
    val s = swellScale(host.motion.value, size.width, size.height, PressGrow.toPx())
    scaleX = s
    scaleY = s
}

/** Свет под пальцем: подложка чуть светлеет, только при рисовании. */
internal fun Modifier.pillGlow(host: PillPress, ink: Color): Modifier = drawBehind {
    val p = host.motion.value.coerceIn(0f, 1f)
    if (p > 0.01f) drawRect(ink, alpha = 0.10f * p)
}

/**
 * Подложка-кнопка: под пальцем растёт и светлеет вся подложка вместе с иконкой, а не одна иконка.
 * Все [BarButton] внутри сами находят её через [LocalPillPress].
 */
@Composable
internal fun PressSurface(
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    color: Color,
    contentColor: Color = contentColorFor(color),
    shadowElevation: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val host = remember { PillPress() }
    Surface(
        modifier = modifier.pillSwell(host),
        shape = shape,
        color = color,
        contentColor = contentColor,
        shadowElevation = shadowElevation,
    ) {
        CompositionLocalProvider(LocalPillPress provides host) {
            Box(Modifier.pillGlow(host, contentColor), propagateMinConstraints = true) { content() }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
@Composable
fun BarButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    wrap: Boolean = false,
    inert: Boolean = false,
    longClickLabel: String? = null,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val motion = MaterialTheme.motionScheme
    val host = LocalPillPress.current
    val press = remember(host) { host?.motion ?: PressMotion() }
    LaunchedEffect(press, source) { press.follow(source) }
    val hovered by source.collectIsHoveredAsState()
    val hoverAlpha by animateFloatAsState(if (hovered && enabled && !inert) 1f else 0f, motion.fastEffectsSpec(), label = "barBtnHover")
    val hoverColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    // Выключенная кнопка гаснет слоем: значок внутри не пересобирается на каждом кадре.
    val live = animateFloatAsState(if (enabled) 1f else 0.38f, motion.defaultEffectsSpec(), label = "barBtnLive")
    Box(
        modifier
            .then(if (wrap) Modifier.defaultMinSize(minWidth = 44.dp, minHeight = 44.dp) else Modifier.size(48.dp))
            .drawBehind { if (hoverAlpha > 0.01f) drawRoundRect(hoverColor, cornerRadius = CornerRadius(size.minDimension / 2f), alpha = hoverAlpha) }
            .then(if (inert) Modifier else Modifier.hoverable(source).pointerHoverIcon(PointerIcon.Hand))
            .then(if (!inert && onLongClick != null) Modifier.holdSlide() else Modifier)
            .secondaryClick(enabled = !inert && onLongClick != null) { onLongClick?.invoke() }
            .then(
                if (inert) Modifier.clearAndSetSemantics { } else Modifier.combinedClickable(
                    interactionSource = source,
                    indication = null,
                    enabled = enabled || onLongClick != null,
                    role = Role.Button,
                    onClick = { if (enabled) onClick() },
                    onLongClick = onLongClick,
                    onLongClickLabel = longClickLabel,
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.graphicsLayer {
                // Внутри подложки растёт она сама, отдельная кнопка увеличивает свой значок.
                val s = if (host != null) 1f else 1f + 0.22f * press.value
                scaleX = s
                scaleY = s
                alpha = live.value
            },
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}
