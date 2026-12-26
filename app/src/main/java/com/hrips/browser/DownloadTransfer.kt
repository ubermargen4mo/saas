package com.hrips.browser

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Диапазоны HTTP включают правую границу. Внутри используем только длины и смещения. */
internal data class TransferPlan(
    val offset: Long,
    val bodyBytes: Long,
    val total: Long,
    val validator: String?,
)

internal class InvalidRange : IOException("Сервер вернул неверный диапазон байтов")
private val rangeHeader = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)

/** If-Range разрешает только сильный ETag или дату Last-Modified, но не W/ETag. */
internal fun resumeValidator(headers: Map<String, String>): String? {
    val tag = headers["etag"]?.trim()
    if (tag != null && tag.length >= 2 && tag.first() == '"' && tag.last() == '"') return tag
    return headers["last-modified"]?.trim()?.takeIf { it.isNotEmpty() }
}

/** Не склеиваем куски разных версий. Новый полный 200 заменяет старую часть, даже если запрошен 206. */
internal fun transferPlan(
    status: Int,
    headers: Map<String, String>,
    requested: Long,
    knownTotal: Long,
    validator: String?,
): TransferPlan {
    val encoded = headers["content-encoding"]?.trim()?.let { it.isNotEmpty() && !it.equals("identity", true) } == true
    val size = headers["content-length"]?.trim()?.toLongOrNull()?.takeIf { it >= 0 } ?: -1L
    val next = resumeValidator(headers)
    if (status != 206) {
        // Gecko отдаёт уже распакованный поток, его длина не равна Content-Length на проводе.
        if (encoded) return TransferPlan(0, -1, -1, null)
        return TransferPlan(0, size, size, next)
    }
    if (encoded) throw InvalidRange()
    val match = rangeHeader.matchEntire(headers["content-range"]?.trim().orEmpty()) ?: throw InvalidRange()
    val start = match.groupValues[1].toLongOrNull() ?: throw InvalidRange()
    val end = match.groupValues[2].toLongOrNull() ?: throw InvalidRange()
    val rawTotal = match.groupValues[3]
    val total = if (rawTotal == "*") knownTotal else rawTotal.toLongOrNull() ?: throw InvalidRange()
    if (start != requested || end < start || end >= total) throw InvalidRange()
    val length = end - start + 1
    if (size >= 0 && length != size) throw InvalidRange()
    if (start > 0) {
        if (knownTotal >= 0 && knownTotal != total) throw InvalidRange()
        if (validator == null || (next != null && next != validator)) throw InvalidRange()
    }
    return TransferPlan(start, length, total, next ?: validator)
}

/** Общий цикл для HTTP, файлов и потоков без докачки. Нет выделений памяти на каждый блок. */
internal inline fun pumpDownload(
    source: InputStream,
    destination: OutputStream,
    buffer: ByteArray,
    expected: Long,
    checkActive: () -> Unit,
    advanced: (Long) -> Unit,
): Long {
    var written = 0L
    while (true) {
        checkActive()
        val n = source.read(buffer)
        if (n == -1) break
        if (n == 0) throw IOException("Пустой блок при чтении")
        checkActive()
        if (expected >= 0 && n > expected - written) throw InvalidRange()
        destination.write(buffer, 0, n)
        written += n
        advanced(written)
    }
    checkActive()
    if (expected >= 0 && written != expected) throw EOFException("Передача прервана: $written из $expected байт")
    return written
}

/** Интервал между обновлениями UI не зависит от частоты мелких блоков сети. */
internal class TransferMeter(private val start: Long, nowNs: Long) {
    private var at = nowNs
    private var bytes = 0L
    private var smoothed = 0L
    fun update(written: Long, now: Long, report: (Long, Long) -> Unit) {
        val ns = now - at
        if (ns < 250_000_000L) return
        val current = ((written - bytes) * 1e9 / ns).toLong()
        smoothed = if (smoothed == 0L) current else (smoothed * 3 + current) / 4
        report(start + written, smoothed)
        bytes = written
        at = now
    }
}
