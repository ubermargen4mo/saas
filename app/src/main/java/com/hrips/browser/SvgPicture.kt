package com.hrips.browser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import com.caverock.androidsvg.SVG
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt

/** SVG системный декодер не открывает: файл рисуется в растр с запасом под увеличение. */
internal object SvgPicture {
    /** Длинная сторона растра. Вектор не теряет чёткости, пока на экране не больше точек, чем здесь. */
    const val RASTER_EDGE = 3072
    private const val MAX_BYTES = 8 * 1024 * 1024
    private const val HEAD = 16 * 1024
    /** Страница может подсунуть файл, который рисуется вечно (вложенные use). Столько ждём и бросаем. */
    private const val DRAW_LIMIT_NS = 4_000_000_000L
    private val root = Regex("<(?:\\w+:)?svg[\\s>]")
    /** Сущность, которая ссылается на другую: так раздувают файл до гигабайтов. Illustrator пишет только простые. */
    private val nestedEntity = Regex("<!ENTITY[^>]*[%&]")

    fun matches(bytes: ByteArray): Boolean {
        val head = if (isGzip(bytes)) runCatching { unzip(bytes, HEAD) }.getOrNull() ?: return false else bytes
        val text = String(head, 0, minOf(head.size, HEAD), Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        return text.startsWith("<") && root.containsMatchIn(text)
    }

    fun decode(url: String, bytes: ByteArray, edge: Int): PicturePreview.Ready {
        require(bytes.size <= MAX_BYTES)
        val data = if (isGzip(bytes)) unzip(bytes, MAX_BYTES + 1).also { require(it.size <= MAX_BYTES) } else bytes
        require(!nestedEntity.containsMatchIn(String(data, Charsets.UTF_8)))
        val svg = SVG.getFromInputStream(ByteArrayInputStream(data))
        val box: RectF? = svg.documentViewBox?.takeIf { it.width() > 0f && it.height() > 0f }
        var w = svg.documentWidth
        var h = svg.documentHeight
        // Размера в файле может не быть или он в процентах: тогда пропорции из viewBox, а без него 300 × 150, как на странице.
        val aspect = if (box != null) box.width() / box.height() else 2f
        if (w <= 0f && h <= 0f) {
            w = box?.width() ?: 300f
            h = box?.height() ?: 150f
        } else if (w <= 0f) w = h * aspect
        else if (h <= 0f) h = w / aspect
        require(w.isFinite() && h.isFinite() && w > 0f && h > 0f)
        if (box == null) svg.setDocumentViewBox(0f, 0f, w, h)
        svg.setDocumentWidth("100%")
        svg.setDocumentHeight("100%")

        val k = minOf(edge, RASTER_EDGE) / maxOf(w, h)
        val bitmap = createBitmap((w * k).roundToInt().coerceAtLeast(1), (h * k).roundToInt().coerceAtLeast(1))
        try {
            svg.renderToCanvas(TimedCanvas(bitmap), RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()))
        } catch (e: StackOverflowError) {
            throw IllegalArgumentException("SVG ссылается сам на себя", e)
        }
        return PicturePreview.Ready(
            url, bitmap.asImageBitmap(), w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1),
            vector = true, backdrop = PictureBackdrop.under(bitmap),
        )
    }

    private fun isGzip(b: ByteArray) = b.size > 2 && b[0] == 0x1f.toByte() && b[1] == 0x8b.toByte()

    private fun unzip(bytes: ByteArray, limit: Int): ByteArray = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBounded(limit) }

    private class TimedCanvas(bitmap: Bitmap) : Canvas(bitmap) {
        private val end = System.nanoTime() + DRAW_LIMIT_NS
        private fun tick() = check(System.nanoTime() < end) { "SVG рисуется слишком долго" }
        override fun save(): Int { tick(); return super.save() }
        override fun drawPath(path: Path, paint: Paint) { tick(); super.drawPath(path, paint) }
    }
}

/** Подложка под картинку с прозрачным фоном: чёрный логотип не должен пропадать на чёрном, белый на белом. */
internal object PictureBackdrop {
    const val LIGHT = 0xFFFFFFFF
    const val DARK = 0xFF2B2C31
    private const val GRID = 192

    /** null, если прозрачности нет. [bitmap] не должен быть аппаратным. */
    fun under(bitmap: Bitmap): Long? {
        if (!bitmap.hasAlpha()) return null
        val stepX = maxOf(1, bitmap.width / GRID)
        val stepY = maxOf(1, bitmap.height / GRID)
        var clear = 0
        var total = 0
        var weight = 0.0
        var light = 0.0
        for (y in 0 until bitmap.height step stepY) for (x in 0 until bitmap.width step stepX) {
            val c = bitmap.getPixel(x, y)
            val a = c ushr 24
            total++
            if (a < 250) clear++
            if (a < 32) continue
            weight += a
            light += a * (0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)) / 255.0
        }
        if (clear * 200 < total) return null
        return if (weight > 0.0 && light / weight > 0.72) DARK else LIGHT
    }
}

/** Картинка, которая уже лежит в самой странице: data: (в base64 или обычным текстом). */
internal object InlinePicture {
    const val MAX_CHARS = 16_000_000

    class Data(val mime: String, val bytes: ByteArray)

    fun parse(uri: String): Data? {
        if (uri.length >= MAX_CHARS || !uri.startsWith("data:image/", ignoreCase = true)) return null
        val comma = uri.indexOf(',')
        if (comma < 0) return null
        val head = uri.substring(5, comma)
        val body = percentDecode(uri.substring(comma + 1))
        val base64 = head.trimEnd().endsWith(";base64", ignoreCase = true)
        val bytes = if (base64) runCatching { android.util.Base64.decode(body, android.util.Base64.DEFAULT) }.getOrNull() ?: return null else body
        return Data(head.substringBefore(';').trim().lowercase(), bytes)
    }

    /** Не URLDecoder: тот превращает «+» в пробел и падает на одиночном «%». */
    private fun percentDecode(text: String): ByteArray {
        val raw = text.toByteArray(Charsets.UTF_8)
        if (raw.none { it == '%'.code.toByte() }) return raw
        val out = ByteArray(raw.size)
        var n = 0
        var i = 0
        while (i < raw.size) {
            val hi = if (raw[i] == '%'.code.toByte() && i + 2 < raw.size) Character.digit(raw[i + 1].toInt(), 16) else -1
            val lo = if (hi >= 0) Character.digit(raw[i + 2].toInt(), 16) else -1
            if (lo >= 0) { out[n++] = (hi * 16 + lo).toByte(); i += 3 } else out[n++] = raw[i++]
        }
        return out.copyOf(n)
    }

    fun extension(mime: String) = when (mime) {
        "image/svg+xml" -> "svg"
        "image/jpeg" -> "jpg"
        "image/x-icon", "image/vnd.microsoft.icon" -> "ico"
        else -> mime.substringAfter('/').filter(Char::isLetterOrDigit).take(5).ifEmpty { "png" }
    }
}
