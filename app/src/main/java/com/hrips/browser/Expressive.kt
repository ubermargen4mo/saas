package com.hrips.browser

import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.material3.Switch
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Badge { COOKIE6, COOKIE9, COOKIE12, CLOVER, SUNNY, FLOWER, PENTAGON, BURST }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun Badge.polygon() = when (this) {
    Badge.COOKIE6 -> MaterialShapes.Cookie6Sided
    Badge.COOKIE9 -> MaterialShapes.Cookie9Sided
    Badge.COOKIE12 -> MaterialShapes.Cookie12Sided
    Badge.CLOVER -> MaterialShapes.Clover4Leaf
    Badge.SUNNY -> MaterialShapes.Sunny
    Badge.FLOWER -> MaterialShapes.Flower
    Badge.PENTAGON -> MaterialShapes.Pentagon
    Badge.BURST -> MaterialShapes.SoftBurst
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShapeBadge(
    icon: ImageVector,
    size: Dp,
    modifier: Modifier = Modifier,
    badge: Badge = Badge.COOKIE6,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    content: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    entrance: Boolean = false,
) {
    val shape = badge.polygon().toShape()
    val enter = if (entrance) remember { Animatable(0f) } else null
    if (enter != null) {
        LaunchedEffect(Unit) { enter.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow)) }
    }
    Box(
        modifier.size(size)
            .then(
                if (enter == null) Modifier else Modifier.graphicsLayer {
                    val e = enter.value
                    scaleX = 0.5f + 0.5f * e
                    scaleY = 0.5f + 0.5f * e
                    rotationZ = (1f - e) * -50f
                    alpha = (e * 2f).coerceIn(0f, 1f)
                },
            )
            .background(container, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.5f), tint = content)
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, modifier: Modifier = Modifier, badge: Badge = Badge.COOKIE9) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ShapeBadge(icon, 88.dp, badge = badge, container = MaterialTheme.colorScheme.primaryContainer, content = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(title, Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            text, Modifier.padding(top = 6.dp).widthIn(max = 420.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
        )
    }
}

private val LocalDialogAction = compositionLocalOf { Color.Unspecified }

@Composable
fun HripsDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: ImageVector? = null,
) {
    val cs = MaterialTheme.colorScheme
    val accent = if (icon == HripsIcons.Trash) destructiveInk(cs) else cs.primary
    // Keep the platform's dialog semantics, scrolling body, IME resizing and action reflow.
    AlertDialog(
        modifier = Modifier.alertEntrance().then(panelEdge(cs)?.let { Modifier.border(it, PanelShape) } ?: Modifier),
        onDismissRequest = onDismissRequest,
        confirmButton = {
            DialogDepth()
            Box(Modifier.background(accent.copy(alpha = 0.13f), CircleShape)) {
                CompositionLocalProvider(LocalDialogAction provides accent, content = confirmButton)
            }
        },
        dismissButton = dismissButton?.let { cancel ->
            {
                Box(Modifier.background(menuTint(cs), CircleShape)) {
                    CompositionLocalProvider(LocalDialogAction provides cs.onSurface, content = cancel)
                }
            }
        },
        icon = if (title == null && icon != null) ({ Icon(icon, null, Modifier.size(26.dp), tint = accent) }) else null,
        title = title?.let { label ->
            {
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (icon != null) {
                        Box(Modifier.size(42.dp).background(accent.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                            Icon(icon, null, Modifier.size(22.dp), tint = accent)
                        }
                    }
                    ProvideTextStyle(MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold), content = label)
                }
            }
        },
        text = text,
        shape = PanelShape,
        containerColor = panelFill(cs),
        tonalElevation = 0.dp,
    )
}

@Composable
fun HripsField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    placeholder: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        label = label,
        placeholder = placeholder,
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        isError = isError,
        singleLine = singleLine,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        shape = HripsShapes.M,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = cs.surfaceContainerHighest,
            unfocusedContainerColor = cs.surfaceContainerHighest,
            disabledContainerColor = cs.surfaceContainerHighest,
            errorContainerColor = cs.surfaceContainerHighest,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
        ),
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HripsTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.textButtonColors(
        contentColor = LocalDialogAction.current.takeIf { it != Color.Unspecified } ?: MaterialTheme.colorScheme.primary,
    ),
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(onClick = onClick, modifier = modifier, enabled = enabled, colors = colors, content = content)
}

/** Выключатель Material 3 Expressive с чистым бегунком. [onCheckedChange] = null, когда нажатие ловит вся строка. */
@Composable
fun HripsSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val haptic = LocalHapticFeedback.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange?.let { change ->
            { next ->
                haptic.performHapticFeedback(if (next) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                change(next)
            }
        },
        modifier = modifier,
        enabled = enabled,
    )
}
