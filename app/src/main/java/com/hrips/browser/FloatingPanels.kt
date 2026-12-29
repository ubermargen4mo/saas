package com.hrips.browser

import androidx.compose.animation.core.spring
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import java.util.function.Consumer

internal val PanelShape = RoundedCornerShape(30.dp)

/** Внутренние карточки меню: радиус окна минус поле в 10 dp, поэтому углы идут параллельно. */
internal val IslandShape = RoundedCornerShape(20.dp)

/** Opaque by default. Translucent only with «Жидкое стекло → Окна и меню». */
internal fun panelFill(cs: ColorScheme): Color {
    val light = cs.surface.luminance() > 0.18f
    val base = lerp(cs.surface, if (light) Color.White else Color(0xFF24252B), 0.55f)
    return if (PanelGlass.on) base.copy(alpha = if (light) 0.80f else 0.82f) else base
}

/** No edge by default; a lit glass rim with the glass option. */
internal fun panelEdge(cs: ColorScheme): BorderStroke? = if (PanelGlass.on) glassEdge(cs) else null

/** The rim itself, for controls that are glass even without «Окна и меню», such as the opened address field. */
internal fun glassEdge(cs: ColorScheme) = BorderStroke(
    0.8.dp,
    Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = if (cs.surface.luminance() > 0.18f) 0.98f else 0.34f),
            cs.onSurface.copy(alpha = 0.06f),
            Color.White.copy(alpha = 0.20f),
        ),
    ),
)

/** A small glass control (pill, round button) over app content, or [color] as it is without the glass option. */
internal fun glassControlFill(cs: ColorScheme, color: Color): Color =
    if (PanelGlass.on) color.copy(alpha = color.alpha * 0.72f) else color

internal fun destructiveInk(cs: ColorScheme) = if (cs.surface.luminance() > 0.18f) Color(0xFFBC2034) else Color(0xFFFF8683)

/** Separate policy for modal focus only. The address bar never needs cross-window blur. */
@Composable
internal fun DialogDepth(photo: Boolean = false) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    // Without the glass option a dialog keeps the platform's plain dim; a photo only a deeper one.
    if (!PanelGlass.on) {
        if (photo) DisposableEffect(window) { window.setDimAmount(0.6f); onDispose {} }
        return
    }
    val density = LocalDensity.current
    DisposableEffect(window, photo, density) {
        val wm = window.windowManager
        val radius = with(density) { (if (photo) 18.dp else 5.dp).roundToPx() }.coerceIn(1, 80)
        fun update(available: Boolean) {
            if (available) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply { blurBehindRadius = radius }
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            }
            window.setDimAmount(if (photo) (if (available) 0.24f else 0.48f) else (if (available) 0.10f else 0.20f))
        }
        val listener = Consumer<Boolean> { update(it) }
        // Some OEMs and software renderers never advertise this feature. It can change in power saver.
        val registered = runCatching {
            update(wm.isCrossWindowBlurEnabled)
            wm.addCrossWindowBlurEnabledListener(listener)
        }.isSuccess
        if (!registered) update(false)
        onDispose {
            if (registered) wm.removeCrossWindowBlurEnabledListener(listener)
        }
    }
}

@Composable
internal fun FloatingWindow(
    onDismiss: () -> Unit,
    photo: Boolean = false,
    edgeToEdge: Boolean = false,
    content: @Composable BoxWithConstraintsScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        DialogDepth(photo)
        val dismiss by rememberUpdatedState(onDismiss)
        Box(Modifier.fillMaxSize()) {
            // A sibling, not a click handler on the content: scrolling the menu never closes it.
            Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
            BoxWithConstraints(
                modifier = if (edgeToEdge) Modifier.fillMaxSize()
                else Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
                content = content,
            )
        }
    }
}

@Composable
internal fun Modifier.panelEntrance(origin: TransformOrigin): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = stiffnessOf(0.32f))) }
    return graphicsLayer {
        transformOrigin = origin
        scaleX = 0.82f + 0.18f * progress.value
        scaleY = scaleX
        alpha = (progress.value * 1.7f).coerceAtMost(1f)
    }
}

/** Окно вопроса приходит чуть крупнее и садится на место без отскока, как в iOS. */
@Composable
internal fun Modifier.alertEntrance(): Modifier {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, spring(dampingRatio = 1f, stiffness = 522f)) }
    return graphicsLayer {
        val p = progress.value
        scaleX = 1.14f - 0.14f * p
        scaleY = scaleX
        alpha = p.coerceIn(0f, 1f)
    }
}

internal fun menuTint(cs: ColorScheme): Color = cs.onSurface.copy(alpha = 0.065f)

@Composable
internal fun MenuIsland(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(IslandShape).background(menuTint(MaterialTheme.colorScheme)),
        content = content,
    )
}

@Composable
internal fun PrimaryAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(CircleShape).background(cs.primary)
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = 50.dp)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        Icon(icon, null, Modifier.size(21.dp), tint = cs.onPrimary)
        Text(label, color = cs.onPrimary, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun FloatingPlate(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = PanelShape,
        color = panelFill(cs),
        contentColor = cs.onSurface,
        shadowElevation = 10.dp,
        border = panelEdge(cs),
        content = content,
    )
}

/** A single uninterrupted plate: no individual cell backgrounds, no hairline between every row. */
@Composable
internal fun ActionLine(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    danger: Boolean = false,
    checked: Boolean = false,
    submenu: Boolean = false,
    count: Int? = null,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val ink = if (danger) destructiveInk(cs) else cs.onSurface
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.46f)
            .menuRow(enabled, onPick = onClick)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (leading == null) Icon(icon, null, Modifier.size(21.dp), tint = ink) else leading()
        }
        Text(
            label, Modifier.weight(1f), color = ink, maxLines = 3, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 21.sp),
        )
        when {
            checked -> Icon(HripsIcons.Check, "Выбрано", Modifier.size(18.dp), tint = cs.primary)
            submenu -> Icon(HripsIcons.ChevronForward, null, Modifier.size(16.dp), tint = cs.onSurfaceVariant)
            count != null -> Text(
                count.toString(),
                Modifier.background(cs.onSurface.copy(alpha = 0.09f), CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
                color = cs.onSurfaceVariant, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}
