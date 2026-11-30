package com.hrips.browser

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

internal data class GlassFrame(val image: ImageBitmap, val x: Int, val y: Int, val width: Int, val height: Int, val scrollEpoch: Int = 0)

/** Samples only a downscaled strip of the Gecko surface. Never grabs the whole window or private pages. */
internal class CapsuleGlass(
    private val currentScrollEpoch: () -> Int = { 0 },
    val opacity: () -> Float = { 0.82f },
) {
    var frame by mutableStateOf<GlassFrame?>(null)
        private set
    private var inFlight = false
    private var generation = 0
    private var settled by mutableStateOf(true)

    fun motionStarted() { settled = false }

    fun reset() {
        generation++
        frame = null
        settled = true
    }

    /** An outdated frame may only be used as the outgoing layer of the fade. */
    fun currentFrame(): GlassFrame? = frame?.takeIf { settled && it.scrollEpoch == currentScrollEpoch() }

    fun capture(view: View?, bandHeight: Int, radiusPx: Float, allowed: () -> Boolean) {
        if (inFlight || !allowed()) return
        val source = view?.let(::findSurface) ?: return
        if (!source.isAttachedToWindow || !source.holder.surface.isValid) return
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0 || bandHeight <= 0) return
        val top = (height - bandHeight).coerceAtLeast(0)
        val strip = Rect(0, top, width, height)
        val position = IntArray(2).also { source.getLocationInWindow(it) }
        val factor = maxOf(4, (width + 239) / 240)
        val bitmap = Bitmap.createBitmap(maxOf(1, width / factor), maxOf(1, strip.height() / factor), Bitmap.Config.ARGB_8888)
        val scrollEpoch = currentScrollEpoch()
        val ticket = generation
        inFlight = true
        try {
            PixelCopy.request(source, strip, bitmap, { result ->
                val blurred = result == PixelCopy.SUCCESS && runCatching {
                    blur(bitmap, (radiusPx / factor).roundToInt().coerceIn(1, 24))
                }.isSuccess
                main.post {
                    inFlight = false
                    if (blurred && generation == ticket && allowed() && source.isAttachedToWindow) {
                        settled = true
                        frame = GlassFrame(bitmap.asImageBitmap(), position[0], position[1] + top, width, strip.height(), scrollEpoch)
                    } else {
                        bitmap.recycle()
                    }
                }
            }, worker)
        } catch (_: IllegalArgumentException) {
            inFlight = false
            bitmap.recycle()
        }
    }

    private fun findSurface(view: View): SurfaceView? {
        if (view is SurfaceView) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) findSurface(view.getChildAt(i))?.let { return it }
        return null
    }

    companion object {
        private val main = Handler(Looper.getMainLooper())
        private val worker by lazy {
            Handler(HandlerThread("hrips-capsule-glass", android.os.Process.THREAD_PRIORITY_BACKGROUND).apply { start() }.looper)
        }

        // Two separable box passes approximate a Gaussian. Strip is at most 240 px wide.
        private fun blur(bitmap: Bitmap, radius: Int) {
            val w = bitmap.width
            val h = bitmap.height
            val a = IntArray(w * h)
            val b = IntArray(a.size)
            bitmap.getPixels(a, 0, w, 0, 0, w, h)
            repeat(2) {
                pass(a, b, w, h, 1, w, radius)
                pass(b, a, h, w, w, 1, radius)
            }
            bitmap.setPixels(a, 0, w, 0, 0, w, h)
        }

        private fun pass(src: IntArray, dst: IntArray, length: Int, lines: Int, step: Int, lineStep: Int, radius: Int) {
            val divisor = radius * 2 + 1
            for (line in 0 until lines) {
                val base = line * lineStep
                var r = 0; var g = 0; var b = 0
                for (i in -radius..radius) {
                    val p = src[base + i.coerceIn(0, length - 1) * step]
                    r += (p ushr 16) and 255; g += (p ushr 8) and 255; b += p and 255
                }
                for (i in 0 until length) {
                    dst[base + i * step] = (255 shl 24) or ((r / divisor) shl 16) or ((g / divisor) shl 8) or (b / divisor)
                    val enter = src[base + (i + radius + 1).coerceAtMost(length - 1) * step]
                    val leave = src[base + (i - radius).coerceAtLeast(0) * step]
                    r += ((enter ushr 16) and 255) - ((leave ushr 16) and 255)
                    g += ((enter ushr 8) and 255) - ((leave ushr 8) and 255)
                    b += (enter and 255) - (leave and 255)
                }
            }
        }
    }
}

@Composable
internal fun CapsuleBackdrop(glass: CapsuleGlass, tint: Color) {
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    val target = if (glass.currentFrame() != null) 1f else 0f
    val blend by animateFloatAsState(target, tween(if (target == 0f) 90 else 160), label = "glass blend")
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow() }) {
        val sample = glass.frame
        val at = origin
        if (sample != null && blend > 0f && at.x.isFinite() && at.y.isFinite()) {
            drawImage(sample.image, dstOffset = IntOffset((sample.x - at.x).roundToInt(), (sample.y - at.y).roundToInt()),
                dstSize = IntSize(sample.width, sample.height), alpha = blend)
        }
        drawRect(tint.copy(alpha = glass.opacity()))
    }
}
