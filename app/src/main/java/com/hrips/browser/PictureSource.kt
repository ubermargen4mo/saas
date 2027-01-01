package com.hrips.browser

import java.net.URI
import kotlin.math.roundToInt

/** Short-lived, in-memory suggestions. A page can only suggest variants for the actual held image. */
internal data class PictureHint(
    val document: String,
    val current: String,
    val src: String,
    val naturalSide: Int,
    val options: List<String>,
    val receivedAt: Long,
    /** The link around the picture, when there is one. Lets a link-only hold over an image grid find it. */
    val link: String = "",
    /** The file itself as a data: address, for a blob: picture that exists only inside the page. */
    val data: String? = null,
) {
    fun matches(page: String, image: String, now: Long) = fresh(page, now) &&
        image.isNotBlank() && (image == current || image == src)

    fun fresh(page: String, now: Long) = now - receivedAt in 0L..TTL &&
        page.isNotBlank() && page.substringBefore('#') == document.substringBefore('#')

    companion object { const val TTL = 3_000L }
}

internal object PictureSource {
    const val MAX_BYTES = 24 * 1024 * 1024
    const val MAX_PIXELS = 100_000_000L
    /** Decoded for zooming, not just for the card: up to 4096 px and 16 Mpx, downsampled during decode. */
    const val MAX_EDGE = 4096
    const val MAX_DECODED = 16_000_000L
    const val MAX_VARIANTS = 4
    private val imagePath = Regex("\\.(avif|bmp|gif|heic|jpe?g|png|webp)$", RegexOption.IGNORE_CASE)
    private val searchParams = listOf("img_url", "imgurl", "mediaurl", "image_url", "imgsrc", "media_url")

    private data class Origin(val scheme: String, val host: String, val port: Int)

    private fun origin(url: String): Origin? {
        if (url.length !in 1..4096) return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "https" && scheme != "http" || uri.rawUserInfo != null) return null
        val host = uri.host?.lowercase()?.trim('[', ']') ?: return null
        val port = if (uri.port != -1) uri.port else if (scheme == "https") 443 else 80
        return Origin(scheme, host, port)
    }

    /** A page may name a file anywhere on the public web, never a device on the local network. */
    private fun public(o: Origin): Boolean {
        if (o.port != 443 && o.port != 80) return false
        val h = o.host
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".localhost") || h.endsWith(".internal") || !h.contains('.') && !h.contains(':')) return false
        val v4 = h.split('.').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 && h.count { c -> c == '.' } == 3 }
        if (v4 != null) {
            val (a, b) = v4[0] to v4[1]
            if (a == 10 || a == 127 || a == 0 || a == 169 && b == 254 || a == 172 && b in 16..31 || a == 192 && b == 168 || a == 100 && b in 64..127) return false
        }
        if (h.contains(':') && (h == "::1" || h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe80"))) return false
        return true
    }

    /** The original a search result or image link points at: `img_url`, `imgurl`, `mediaurl`, or the file itself. */
    fun linkOriginals(link: String?): List<String> {
        if (link == null || link.length > 8192) return emptyList()
        val uri = runCatching { URI(link) }.getOrNull() ?: return emptyList()
        val found = uri.rawQuery.orEmpty().split('&').mapNotNull { pair ->
            val name = pair.substringBefore('=').lowercase()
            if (name !in searchParams) return@mapNotNull null
            val value = runCatching { java.net.URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8") }.getOrNull()
            value?.let { if (it.startsWith("//")) "https:$it" else it }?.takeIf { it.isNotBlank() }
        }
        if (found.isNotEmpty()) return found
        return if (uri.path?.let { imagePath.containsMatchIn(it) } == true) listOf(link) else emptyList()
    }

    /**
     * Larger variants the page itself declares for the held image (srcset, data attributes, the link around it,
     * a search result's original), best first, then the held URL. Nothing is guessed from file names.
     * Plain http is used only when neither the page nor the image is https.
     */
    fun candidates(page: String, image: String, link: String?, hint: PictureHint?, now: Long, privateTab: Boolean): List<String> {
        if (privateTab) return emptyList()
        val original = origin(image) ?: return emptyList()
        val secure = original.scheme == "https" || origin(page)?.scheme == "https"
        val suggested = hint?.takeIf { it.matches(page, image, now) }
        val variants = linkedSetOf<String>()
        fun consider(url: String) {
            if (url == image || variants.size == MAX_VARIANTS) return
            val candidate = origin(url) ?: return
            if (!public(candidate)) return
            if (candidate.scheme != "https" && secure) return
            variants.add(url)
        }
        linkOriginals(link).forEach { consider(it) }
        suggested?.options?.take(8)?.forEach { consider(it) }
        suggested?.let { consider(it.current) }
        return variants.toList() + image
    }

    /** Target in physical pixels. Never inflate a low-resolution file, including on high-density displays. */
    fun fit(w: Int, h: Int, maxW: Int, maxH: Int): Pair<Int, Int>? {
        if (w <= 0 || h <= 0 || w.toLong() * h > MAX_PIXELS || maxW < 1 || maxH < 1) return null
        val scale = minOf(1.0, maxW.toDouble() / w, maxH.toDouble() / h)
        return (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
    }

    /** Fills [maxW]×[maxH] keeping the aspect, upscaling a small file at most [upscale] times. For display only. */
    fun contain(w: Int, h: Int, maxW: Int, maxH: Int, upscale: Float = 3f): Pair<Int, Int>? {
        if (w <= 0 || h <= 0 || maxW < 1 || maxH < 1) return null
        val scale = minOf(upscale.toDouble(), maxW.toDouble() / w, maxH.toDouble() / h)
        return (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
    }

    /** Decode size: at most [MAX_EDGE] per side and [MAX_DECODED] pixels, never larger than the file. */
    fun decodeSize(w: Int, h: Int, edge: Int = MAX_EDGE): Pair<Int, Int>? {
        val (fw, fh) = fit(w, h, edge, edge) ?: return null
        val pixels = fw.toLong() * fh
        if (pixels <= MAX_DECODED) return fw to fh
        val k = kotlin.math.sqrt(MAX_DECODED.toDouble() / pixels)
        return (fw * k).roundToInt().coerceAtLeast(1) to (fh * k).roundToInt().coerceAtLeast(1)
    }
}
