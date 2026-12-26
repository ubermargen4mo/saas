package com.hrips.browser

import kotlin.math.max
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.geometry.Rect
import androidx.compose.runtime.key
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp as lerpF
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

@Composable
fun TabSwapCover(tab: Tab, modifier: Modifier = Modifier) {
    val origins = LocalOrigins.current
    val stamp = origins.expandStamp
    val alpha = remember { Animatable(0f) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    val appContext = LocalContext.current.applicationContext

    LaunchedEffect(tab.id, stamp) {
        val img = if (tab.loading || tab.home) null
        else tab.thumbnail ?: if (tab.isPrivate) null else TabThumbs.peek(tab.id, false) ?: TabThumbs.load(appContext, tab.id, small = false)
        image = img
        if (img == null) {
            alpha.snapTo(0f)
            return@LaunchedEffect
        }
        alpha.snapTo(1f)
        delay(40)
        alpha.animateTo(0f, tween(HripsMotion.PageSwapMs))
        image = null
    }

    val img = image
    if (img != null) {
        Image(
            bitmap = img,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value },
        )
    }
}

@Composable
fun FadeInBox(modifier: Modifier = Modifier, durationMs: Int = HripsMotion.PageSwapMs, content: @Composable () -> Unit) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(durationMs)) }
    Box(modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }) { content() }
}

/**
 * Снимок страницы между полным экраном ([e] = 0) и карточкой ([e] = 1). Масштаб по обеим осям один, лишнее срезает
 * рамка: так же обрезано превью в карточке, поэтому картинка не сплющивается и точно ложится на место.
 */
private fun Modifier.cardFlight(base: () -> Rect?, card: () -> Rect?, corner: () -> Float, e: () -> Float, fade: (Float) -> Float): Modifier =
    graphicsLayer {
        val t = e()
        val from = base()
        val to = card()
        if (from == null || to == null || to.isEmpty || size.minDimension <= 0f) {
            alpha = 1f - t
        } else {
            val end = max(to.width / size.width, to.height / size.height)
            val s = lerpF(1f, end, t)
            val w = lerpF(size.width, to.width / end, t)
            val h = lerpF(size.height, to.height / end, t)
            val left = (size.width - w) / 2f
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = s
            scaleY = s
            translationX = lerpF(from.left, to.left, t) - from.left - s * left
            translationY = lerpF(from.top, to.top, t) - from.top
            shape = RevealShape(Rect(left, 0f, left + w, h), corner().dp.toPx() * t / s)
            clip = t > 0f
            alpha = fade(t)
        }
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }

@Composable
private fun FlightImage(image: ImageBitmap, modifier: Modifier, card: () -> Rect?, corner: () -> Float, e: () -> Float, fade: (Float) -> Float) {
    var base by remember { mutableStateOf<Rect?>(null) }
    Image(
        bitmap = image,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alignment = Alignment.TopCenter,
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .onGloballyPositioned {
                val r = it.boundsInRoot()
                if (r != base) base = r
            }
            .cardFlight({ base }, card, corner, e, fade),
    )
}

/** Открытие списка вкладок: страница уменьшается в свою карточку. */
@Composable
fun TabsCollapseOverlay(thumb: ImageBitmap, modifier: Modifier = Modifier) {
    val origins = LocalOrigins.current
    val p = remember { Animatable(0f) }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        origins.currentCardRect = null
        withTimeoutOrNull(180) { snapshotFlow { origins.currentCardRect }.first { it != null } }
        p.animateTo(1f, tween(HripsMotion.FlightInMs, easing = HripsMotion.ChromeEasing))
        done = true
    }
    if (done) return
    FlightImage(thumb, modifier, { origins.currentCardRect }, { origins.cardCorner }, { p.value }) { e ->
        1f - ((e - 0.9f) / 0.1f).coerceIn(0f, 1f)
    }
}

/** Выбор вкладки: карточка раскрывается в страницу и растворяется над ней. Касания не перехватывает. */
@Composable
fun TabsExpandOverlay(modifier: Modifier = Modifier) {
    val origins = LocalOrigins.current
    val flight = origins.flight ?: return
    key(flight) {
        val p = remember { Animatable(1f) }
        val fade = remember { Animatable(1f) }
        LaunchedEffect(Unit) {
            p.animateTo(0f, tween(HripsMotion.FlightOutMs, easing = HripsMotion.ChromeEasing))
            fade.animateTo(0f, tween(HripsMotion.PageSwapMs))
            if (origins.flight === flight) origins.flight = null
        }
        FlightImage(flight.image, modifier, { flight.card }, { flight.corner }, { p.value }) { fade.value }
    }
}

/**
 * Пока страница восстанавливается после потери процесса (система выгрузила её в фоне), поверх неё лежит её последний
 * снимок. Вместо пустого экрана и перезагрузки на глазах видна та же страница, потом она плавно сменяется настоящей.
 * Для приватных вкладок снимков нет, поэтому там ничего не показывается.
 */
@Composable
fun RestoreCover(tab: Tab, modifier: Modifier = Modifier) {
    val appContext = LocalContext.current.applicationContext
    var image by remember(tab.id) { mutableStateOf<ImageBitmap?>(null) }
    val show = tab.restoring && !tab.home && !tab.isPrivate
    LaunchedEffect(tab.id, show) {
        if (show) image = tab.thumbnail ?: TabThumbs.peek(tab.id, false) ?: TabThumbs.load(appContext, tab.id, small = false)
    }
    val alpha = animateFloatAsState(
        if (show && image != null) 1f else 0f,
        tween(HripsMotion.PageSwapMs + 120),
        label = "restoreCover",
    )
    // Снимок отпускается, когда растворился: раньше он пропадал сразу, без перехода.
    LaunchedEffect(tab.id, show) {
        if (show) return@LaunchedEffect
        snapshotFlow { alpha.value <= 0.01f }.first { it }
        image = null
    }
    val img = image
    if (img != null) {
        Image(
            bitmap = img,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            modifier = modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value },
        )
    }
}
