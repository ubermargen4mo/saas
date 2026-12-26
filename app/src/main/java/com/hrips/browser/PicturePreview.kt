package com.hrips.browser

import kotlinx.coroutines.Job
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.Animatable
import android.graphics.ImageDecoder
import android.os.SystemClock
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.InputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface PicturePreview {
    data object Loading : PicturePreview
    data object Absent : PicturePreview
    class Ready(val url: String, val bitmap: ImageBitmap, val width: Int, val height: Int) : PicturePreview {
        val resolution = "$width × $height"
        val pixels get() = width.toLong() * height
    }
}

/** A command shown along the bottom of the full-screen viewer. */
internal class ViewerAction(val icon: ImageVector, val label: String, val run: () -> Unit)

internal object PictureLoader {
    /**
     * The held picture appears as soon as it decodes; a larger variant the page declares replaces it when it
     * arrives. [onUpdate] only ever receives a picture with more pixels than the one before, or Absent at the end.
     */
    suspend fun load(browser: Browser, info: ContextInfo, edge: Int, onUpdate: (PicturePreview) -> Unit) {
        val tab = browser.current
        val media = info.srcUri ?: return onUpdate(PicturePreview.Absent)
        val target = edge.coerceIn(1024, PictureSource.MAX_EDGE)
        if (media.startsWith("data:image/", ignoreCase = true)) {
            val decoded = withContext(Dispatchers.Default) {
                runCatching {
                    require(media.length < 16_000_000 && media.substringBefore(',').endsWith(";base64", true))
                    decode(media, Base64.decode(media.substringAfter(','), Base64.DEFAULT), PictureSource.MAX_EDGE)
                }.getOrNull()
            }
            return onUpdate(decoded ?: PicturePreview.Absent)
        }
        // Private tabs never fetch a speculative preview. No app-managed thumbnail cache.
        if (tab.isPrivate) return onUpdate(PicturePreview.Absent)
        val page = tab.url
        val session = tab.sessionIfCreated ?: return onUpdate(PicturePreview.Absent)
        val hint = PictureHints.take(session, tab.id, page, media, tab.loading)
        val candidates = PictureSource.candidates(page, media, info.linkUri, hint, SystemClock.elapsedRealtime(), tab.isPrivate)
        if (candidates.isEmpty()) return onUpdate(PicturePreview.Absent)
        fun active() = browser.tabs.getOrNull(browser.currentIndex) === tab && tab.sessionIfCreated === session && tab.url == page

        var best: PicturePreview.Ready? = null
        fun offer(photo: PicturePreview.Ready?) {
            if (photo == null || !active()) return
            if (best == null || photo.pixels > best!!.pixels) {
                best = photo
                onUpdate(photo)
            }
        }
        val read: suspend (String, Long) -> PicturePreview.Ready? = read@{ url, budget ->
            if (!active()) return@read null
            // Bound network stalls, not time spent decoding a valid large photo on a slow CPU.
            val bytes = withTimeoutOrNull(budget) { fetch(browser, url, page) } ?: return@read null
            if (!active()) return@read null
            withContext(Dispatchers.Default) {
                try {
                    decode(url, bytes, PictureSource.MAX_EDGE)
                } catch (_: Exception) {
                    null
                } catch (_: OutOfMemoryError) {
                    null
                }
            }
        }
        coroutineScope {
            val held = candidates.last()
            val variants = candidates.dropLast(1)
            // The held file is usually cached and small: show it at once while the originals download.
            launch { offer(read(held, 6_000L)) }
            if (variants.isNotEmpty()) {
                launch { choose(variants, target, hint?.naturalSide ?: 0, onBest = ::offer, read = read) }
            }
        }
        if (best == null) onUpdate(PicturePreview.Absent)
    }

    /** Declared alternatives best first, decoded one by one, not raced. A failed or smaller one never wins.
     * The first 320 px thumbnail is NOT success if e.g. 1280 px cover art is also available. */
    internal suspend fun choose(
        candidates: List<String>, target: Int, naturalSide: Int,
        onBest: (PicturePreview.Ready) -> Unit = {},
        read: suspend (String, Long) -> PicturePreview.Ready?,
    ): PicturePreview {
        var best: PicturePreview.Ready? = null
        for ((index, url) in candidates.withIndex()) {
            currentCoroutineContext().ensureActive()
            val previous = best
            if (previous != null) {
                val side = maxOf(previous.width, previous.height)
                val onlyOriginalLeft = index == candidates.lastIndex
                if (side >= target && side >= naturalSide) break
                if (onlyOriginalLeft && naturalSide > 0 && side > naturalSide) break
            }
            // Keep a viable larger image if another suggestion times out, is corrupt or is smaller.
            val photo = read(url, if (previous == null) 9_000L else 6_000L) ?: continue
            if (previous == null || photo.pixels > previous.pixels) {
                best = photo
                onBest(photo)
            }
        }
        return best ?: PicturePreview.Absent
    }

    private suspend fun fetch(browser: Browser, url: String, referrer: String?): ByteArray? =
        suspendCancellableCoroutine { continuation ->
            val request = try {
                browser.fetchPreview(url, referrer)
            } catch (_: Exception) {
                continuation.resume(null)
                return@suspendCancellableCoroutine
            }
            val reading = AtomicReference<InputStream?>(null)
            continuation.invokeOnCancellation {
                runCatching { request.cancel() }
                reading.getAndSet(null)?.let { stream -> AppExecutors.tryExecute { runCatching { stream.close() } } }
            }
            request.accept({ response ->
                val body = response?.body
                if (response == null || body == null) {
                    continuation.resume(null)
                    return@accept
                }
                reading.set(body)
                val queued = continuation.isActive && AppExecutors.tryExecute {
                    val result = try {
                        body.use { input ->
                            if (!continuation.isActive || response.statusCode !in 200..299) return@use null
                            val type = response.headers["Content-Type"].orEmpty().lowercase()
                            if (type.startsWith("text/") || type.contains("json")) return@use null
                            val length = response.headers["Content-Length"]?.toLongOrNull()
                            if (length != null && length > PictureSource.MAX_BYTES) return@use null
                            response.setReadTimeoutMillis(5_000L)
                            val bytes = input.readBounded(PictureSource.MAX_BYTES + 1)
                            bytes.takeIf { continuation.isActive && it.size <= PictureSource.MAX_BYTES }
                        }
                    } catch (_: Exception) {
                        null
                    } catch (_: OutOfMemoryError) {
                        null
                    } finally {
                        reading.compareAndSet(body, null)
                    }
                    continuation.resume(result)
                }
                if (!queued) {
                    reading.set(null)
                    runCatching { body.close() }
                    continuation.resume(null)
                }
            }, { continuation.resume(null) })
        }

    // ImageDecoder preserves EXIF orientation. A large file is downsampled during decode, not after it.
    internal fun decode(url: String, bytes: ByteArray, edge: Int): PicturePreview.Ready {
        require(bytes.size in 1..PictureSource.MAX_BYTES)
        var width = 0
        var height = 0
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            width = info.size.width
            height = info.size.height
            val (w, h) = PictureSource.decodeSize(width, height, minOf(edge, PictureSource.MAX_EDGE)) ?: error("Invalid preview dimensions")
            decoder.setTargetSize(w, h)
        }
        return PicturePreview.Ready(url, bitmap.asImageBitmap(), width, height)
    }
}

/** Pinch, pan and double-tap state of one picture, in px around the viewport's centre. */
@Stable
internal class ZoomState {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    var content = Size.Zero
    var viewport = Size.Zero
    var maxScale = 4f

    val zoomed get() = scale > 1.01f

    fun transform(centroid: Offset, pan: Offset, zoom: Float) {
        if (content.isEmpty() || viewport.isEmpty()) return
        val next = (scale * zoom).coerceIn(1f, maxScale)
        val center = Offset(viewport.width / 2f, viewport.height / 2f)
        val point = if (centroid.isSpecified) centroid else center
        val shift = (point - center - offset) * (1f - next / scale) + offset + pan
        scale = next
        offset = clamp(shift)
    }

    private fun clamp(o: Offset): Offset {
        val dx = ((content.width * scale - viewport.width) / 2f).coerceAtLeast(0f)
        val dy = ((content.height * scale - viewport.height) / 2f).coerceAtLeast(0f)
        return Offset(o.x.coerceIn(-dx, dx), o.y.coerceIn(-dy, dy))
    }

    /** Double tap: zoom into the tapped point, or back to the whole picture. */
    suspend fun toggle(point: Offset) {
        val target = if (zoomed) 1f else minOf(maxScale, 2.5f)
        val from = scale
        animate(from, target, animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)) { value, _ ->
            transform(point, Offset.Zero, value / scale)
        }
    }

    companion object {
        /** Enough to reach the file's own pixels and then some, whatever its size on screen. */
        fun limit(bitmapSide: Int, shownSide: Int): Float =
            maxOf(3f, bitmapSide.toFloat() / shownSide.coerceAtLeast(1) * 2.5f).coerceAtMost(12f)
    }
}

/**
 * Two fingers zoom anywhere; one finger pans once zoomed in. At the whole picture a one-finger vertical drag goes
 * to [onDrag] (swipe to close) when given, otherwise it is left to the page or the dialog.
 */
internal suspend fun PointerInputScope.zoomGestures(
    state: ZoomState,
    onDrag: ((Float) -> Unit)? = null,
    onDragEnd: (() -> Unit)? = null,
) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var dragY = 0f
        var dragging = false
        do {
            val event = awaitPointerEvent()
            val pressed = event.changes.count { it.pressed }
            if (pressed == 0) break
            val zoom = event.calculateZoom()
            val pan = event.calculatePan()
            if (pressed >= 2 || (state.zoomed && !dragging)) {
                if (zoom != 1f || pan != Offset.Zero) {
                    state.transform(event.calculateCentroid(useCurrent = true), pan, zoom)
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            } else if (onDrag != null) {
                dragY += pan.y
                if (!dragging && abs(dragY) > viewConfiguration.touchSlop) dragging = true
                if (dragging) {
                    onDrag(dragY)
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            }
        } while (event.changes.any { it.pressed })
        if (dragging) onDragEnd?.invoke()
    }
}

/** Place the image above the card on phones, or alongside it on wide windows. */
@Composable
internal fun PictureWindow(
    preview: PicturePreview,
    description: String,
    onDismiss: () -> Unit,
    viewerActions: List<ViewerAction> = emptyList(),
    menu: @Composable () -> Unit,
) {
    var viewer by remember { mutableStateOf(false) }
    FloatingWindow(onDismiss = onDismiss, photo = true, edgeToEdge = viewer) {
        BackHandler(viewer) { viewer = false }
        val sideBySide = maxWidth > 560.dp && maxWidth > maxHeight * 1.1f
        val showPhoto = preview !is PicturePreview.Absent && (maxHeight >= 300.dp || sideBySide)
        val focus = Modifier.panelEntrance(androidx.compose.ui.graphics.TransformOrigin.Center)
        if (viewer && preview is PicturePreview.Ready) {
            FullPicture(preview, description, viewerActions) { viewer = false }
        } else if (showPhoto && sideBySide) {
            Row(focus.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                PictureArea(preview, description, Modifier.weight(1f).fillMaxHeight()) { viewer = true }
                Spacer(Modifier.width(16.dp))
                FloatingPlate(Modifier.width(minOf(this@FloatingWindow.maxWidth * 0.42f, 360.dp)).heightIn(max = this@FloatingWindow.maxHeight), content = menu)
            }
        } else {
            val photoHeight = minOf(maxHeight * 0.5f, maxOf(maxHeight * 0.3f, maxHeight - 340.dp))
            Column(focus, horizontalAlignment = Alignment.CenterHorizontally) {
                if (showPhoto) {
                    PictureArea(preview, description, Modifier.fillMaxWidth().height(photoHeight)) { viewer = true }
                    Spacer(Modifier.height(12.dp))
                }
                FloatingPlate(Modifier.widthIn(max = 400.dp).fillMaxWidth().weight(1f, fill = false), content = menu)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PictureArea(
    preview: PicturePreview,
    description: String,
    modifier: Modifier,
    onOpen: () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val zoom = remember { ZoomState() }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        when (preview) {
            is PicturePreview.Ready -> {
                // A small file is enlarged to the space it has (up to 3×) and drawn smoothly, not left as a stamp.
                val (w, h) = PictureSource.contain(
                    preview.bitmap.width, preview.bitmap.height, constraints.maxWidth, constraints.maxHeight, upscale = 3f,
                ) ?: return@BoxWithConstraints
                zoom.content = Size(w.toFloat(), h.toFloat())
                zoom.viewport = zoom.content
                zoom.maxScale = ZoomState.limit(maxOf(preview.width, preview.height), maxOf(w, h))
                val width = with(density) { w.toDp() }
                val height = with(density) { h.toDp() }
                Surface(
                    modifier = Modifier.size(width, height),
                    shape = RoundedCornerShape(minOf(26.dp, minOf(width, height) * 0.16f)),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 14.dp,
                ) {
                    Box(
                        Modifier.fillMaxSize().clipToBounds()
                            .pointerInput(zoom) { zoomGestures(zoom) }
                            .pointerInput(zoom) {
                                detectTapGestures(onDoubleTap = { p -> scope.launch { zoom.toggle(p) } }, onTap = { onOpen() })
                            }
                            .semantics {
                                contentDescription = "$description · ${preview.resolution}"
                                onClick("Открыть на весь экран") { onOpen(); true }
                                customActions = listOf(CustomAccessibilityAction("Изменить масштаб") {
                                    scope.launch { zoom.toggle(Offset(w / 2f, h / 2f)) }; true
                                })
                            },
                    ) {
                        Image(
                            preview.bitmap, null,
                            Modifier.fillMaxSize().graphicsLayer {
                                scaleX = zoom.scale
                                scaleY = zoom.scale
                                translationX = zoom.offset.x
                                translationY = zoom.offset.y
                            },
                            contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.High,
                        )
                        // Opens the viewer; the photo itself also answers a tap.
                        Surface(
                            onClick = onOpen,
                            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(34.dp),
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.38f),
                            contentColor = Color.White,
                        ) {
                            Box(contentAlignment = Alignment.Center) { Icon(HripsIcons.Fullscreen, null, Modifier.size(17.dp)) }
                        }
                    }
                }
            }
            PicturePreview.Loading -> Surface(
                Modifier.size(132.dp), shape = RoundedCornerShape(30.dp), shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Box(contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(48.dp)) }
            }
            PicturePreview.Absent -> Unit
        }
    }
}

/** The whole picture edge to edge: pinch, pan, double tap, swipe down to go back. Tap hides the controls. */
@Composable
private fun FullPicture(preview: PicturePreview.Ready, description: String, actions: List<ViewerAction>, onBack: () -> Unit) {
    val bitmap = preview.bitmap
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val zoom = remember(bitmap) { ZoomState() }
    var chrome by remember { mutableStateOf(true) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    // Сдвиг читается только при рисовании: просмотр не пересобирается на каждое движение пальца.
    val settle = remember { Animatable(0f) }
    val settleJob = remember { arrayOfNulls<Job>(1) }
    val shown = { if (dragging) dragY else settle.value }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        Box(Modifier.fillMaxSize().drawBehind {
            val fade = (1f - abs(shown()) / (height * 0.55f)).coerceIn(0f, 1f)
            drawRect(Color.Black.copy(alpha = 0.96f * fade))
        })
        val (w, h) = PictureSource.contain(bitmap.width, bitmap.height, width, height, upscale = 4f) ?: return@BoxWithConstraints
        zoom.content = Size(w.toFloat(), h.toFloat())
        zoom.viewport = Size(width.toFloat(), height.toFloat())
        zoom.maxScale = ZoomState.limit(maxOf(preview.width, preview.height), maxOf(w, h))
        Box(
            Modifier.fillMaxSize()
                .pointerInput(zoom) {
                    zoomGestures(
                        zoom,
                        onDrag = { settleJob[0]?.cancel(); dragY = it; dragging = true },
                        onDragEnd = {
                            if (abs(dragY) > height * 0.14f) onBack()
                            settleJob[0] = scope.launch {
                                settle.snapTo(dragY)
                                dragging = false
                                settle.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow))
                            }
                        },
                    )
                }
                .pointerInput(zoom) {
                    detectTapGestures(onDoubleTap = { p -> scope.launch { zoom.toggle(p) } }, onTap = { chrome = !chrome })
                }
                .semantics {
                    customActions = listOf(CustomAccessibilityAction("Изменить масштаб") {
                        scope.launch { zoom.toggle(Offset(width / 2f, height / 2f)) }; true
                    })
                },
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap, "$description · ${preview.resolution}",
                Modifier.size(with(density) { w.toDp() }, with(density) { h.toDp() })
                    .graphicsLayer {
                        scaleX = zoom.scale
                        scaleY = zoom.scale
                        translationX = zoom.offset.x
                        translationY = zoom.offset.y + shown()
                    },
                contentScale = ContentScale.FillBounds,
                filterQuality = FilterQuality.High,
            )
        }
        AnimatedVisibility(chrome && !dragging, Modifier.align(Alignment.TopStart), enter = fadeIn(), exit = fadeOut()) {
            Row(
                Modifier.fillMaxWidth().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)),
                ).safeDrawingPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ViewerButton(HripsIcons.ChevronBack, "К действиям", onBack)
                Column(Modifier.weight(1f)) {
                    Text(description, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(preview.resolution, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (actions.isNotEmpty()) {
            AnimatedVisibility(chrome && !dragging, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
                Row(
                    Modifier.safeDrawingPadding().padding(bottom = 16.dp)
                        .clip(CircleShape).background(Color(0xFF26272C).copy(alpha = 0.86f))
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    actions.forEach { a ->
                        Surface(onClick = a.run, shape = CircleShape, color = Color.Transparent, contentColor = Color.White) {
                            Row(
                                Modifier.heightIn(min = 44.dp).padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(a.icon, null, Modifier.size(20.dp))
                                Text(a.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = Color.White.copy(alpha = 0.16f), contentColor = Color.White, modifier = Modifier.size(44.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(22.dp)) }
    }
}
