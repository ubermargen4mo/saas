package com.hrips.browser

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class DownloadTransferTest {
    private val old = "\"v1\""
    private val range = mapOf("etag" to old, "content-range" to "bytes 5-8/9", "content-length" to "4")

    @Test fun weakEtagCannotValidateARange() {
        val weak = mapOf("etag" to "W/$old")
        assertNull(resumeValidator(weak))
        assertEquals("Sat, 25 Jul 2026 17:00:00 GMT", resumeValidator(weak + ("last-modified" to "Sat, 25 Jul 2026 17:00:00 GMT")))
    }

    @Test fun validRangeAppendsOnlyTheRequestedPart() {
        assertEquals(TransferPlan(5, 4, 9, old), transferPlan(206, range, 5, 9, old))
    }

    @Test fun partialResponseMayHaveAShorterWindowThanTotal() {
        val p = transferPlan(206, range + ("content-range" to "bytes 5-8/99"), 5, 99, old)
        assertEquals(99, p.total)
        assertEquals(4, p.bodyBytes)
    }

    @Test fun noAppendWhenEntityChanges() {
        val full = transferPlan(200, mapOf("content-length" to "6"), 5, 9, old)
        assertEquals(TransferPlan(0, 6, 6, null), full)
        assertThrows(InvalidRange::class.java) { transferPlan(206, range + ("etag" to "\"v2\""), 5, 9, old) }
        assertThrows(InvalidRange::class.java) { transferPlan(206, range, 5, 9, null) }
    }

    @Test fun conflictingOrMalformedRangeIsRejected() {
        listOf("bytes 4-8/9", "bytes 5-9/9", "bytes 5-4/9", "bytes 5-8/10", "bytes 5-7/9",
            "bytes 5-8/99999999999999999999999", "bytes */9", "5-8/9", "").forEach { raw ->
            assertThrows(raw, InvalidRange::class.java) { transferPlan(206, range + ("content-range" to raw), 5, 9, old) }
        }
    }

    @Test fun compressedBodyIsNotReportedAsAWrongSize() {
        val h = range + ("content-encoding" to "br")
        assertEquals(TransferPlan(0, -1, -1, null), transferPlan(200, h, 0, -1, null))
        assertThrows(InvalidRange::class.java) { transferPlan(206, h, 5, 9, old) }
    }

    @Test fun fileLargerThanFourGibibytes() {
        val p = transferPlan(206, range + ("content-range" to "bytes 5000000000-5000000003/5000000004"), 5_000_000_000, 5_000_000_004, old)
        assertEquals(5_000_000_004, p.total)
        assertEquals(5_000_000_000, p.offset)
    }

    @Test fun shortReadsAndUnspecifiedLengths() {
        val bytes = ByteArray(400_101) { it.toByte() }
        listOf(-1L, bytes.size.toLong()).forEach { length ->
            val out = ByteArrayOutputStream()
            val count = pumpDownload(bytes.inputStream(), out, ByteArray(31), length, {}) { }
            assertArrayEquals(bytes, out.toByteArray())
            assertEquals(bytes.size.toLong(), count)
        }
    }

    @Test fun truncatedOrOverlongFileNeverFinishes() {
        val data = ByteArray(129)
        val output = ByteArrayOutputStream()
        assertThrows(EOFException::class.java) { pumpDownload(data.inputStream(), output, ByteArray(17), 130, {}) {} }
        output.reset()
        assertThrows(InvalidRange::class.java) { pumpDownload(data.inputStream(), output, ByteArray(16), 128, {}) {} }
        assertEquals(128, output.size())
    }

    @Test fun stalledStreamCannotSpinForever() {
        val bad = object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray, off: Int, len: Int) = 0
        }
        assertThrows(IOException::class.java) { pumpDownload(bad, ByteArrayOutputStream(), ByteArray(8), -1L, {}) {} }
    }

    @Test fun pauseBetweenReadAndWriteDiscardsLastBuffer() {
        val out = ByteArrayOutputStream()
        var checks = 0
        assertThrows(IOException::class.java) {
            pumpDownload(ByteArrayInputStream(ByteArray(16)), out, ByteArray(8), 16, {
                if (++checks == 4) throw IOException("Пауза")
            }) {}
        }
        assertEquals(8, out.size())
    }

    @Test fun rapidUpdatesAreCoalescedAndCountTheExistingPrefix() {
        val meter = TransferMeter(1250L, 0L)
        val updates = mutableListOf<Pair<Long,Long>>()
        for (ms in 1L..1000L) meter.update(ms * 8, ms * 1_000_000) { d, s -> updates.add(d to s) }
        assertEquals(4, updates.size)
        assertEquals(9250L to 8000L, updates.last())
    }
}
