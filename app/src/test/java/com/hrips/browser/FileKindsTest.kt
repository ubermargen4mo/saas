package com.hrips.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FileKindsTest {
    private fun kind(name: String, mime: String = "application/octet-stream") = fileKind(name, mime)

    @Test fun extensionDecidesWhenTheServerSendsAGenericType() {
        val files = mapOf(
            "фото.HEIC" to FileKind.IMAGE, "фильм.mkv" to FileKind.VIDEO, "песня.flac" to FileKind.AUDIO, "серия.srt" to FileKind.SUBTITLES,
            "отчёт.pdf" to FileKind.PDF, "письмо.docx" to FileKind.DOC, "смета.xlsx" to FileKind.SHEET, "доклад.pptx" to FileKind.SLIDES,
            "роман.fb2" to FileKind.BOOK, "app.apk" to FileKind.APK, "setup.exe" to FileKind.PROGRAM, "ublock.xpi" to FileKind.EXTENSION,
            "backup.tar.gz" to FileKind.ARCHIVE, "ubuntu.iso" to FileKind.DISK, "ubuntu.torrent" to FileKind.TORRENT, "data.json" to FileKind.CODE,
            "Inter.ttf" to FileKind.FONT, "логотип.psd" to FileKind.DESIGN, "деталь.stl" to FileKind.MODEL, "без расширения" to FileKind.OTHER,
        )
        files.forEach { (name, expected) -> assertEquals(name, expected, kind(name)) }
        assertEquals(FileKind.entries.toSet(), files.values.toSet())
    }

    @Test fun containerTypeDoesNotHideTheRealFile() {
        assertEquals(FileKind.BOOK, kind("роман.epub", "application/zip"))
        assertEquals(FileKind.DOC, kind("письмо.docx", "application/zip"))
        assertEquals(FileKind.APK, kind("app.apk", "application/zip"))
    }

    @Test fun typeDecidesWhenTheNameSaysNothing() {
        assertEquals(FileKind.IMAGE, kind("download", "image/png"))
        assertEquals(FileKind.CODE, kind("download", "application/json; charset=utf-8"))
        assertEquals(FileKind.SHEET, kind("download", "text/csv"))
        assertEquals(FileKind.FONT, kind("download", "font/woff2"))
        assertEquals(FileKind.DOC, kind("download", "text/plain"))
        assertEquals(FileKind.ARCHIVE, kind("download", "application/x-7z-compressed"))
    }

    @Test fun tsIsVideoOnlyWhenTheServerSaysSo() {
        assertEquals(FileKind.VIDEO, kind("запись.ts", "video/mp2t"))
        assertEquals(FileKind.CODE, kind("index.ts"))
    }

    @Test fun filtersGoFromTheMostCommonKind() {
        assertEquals(
            listOf(FileKind.BOOK, FileKind.IMAGE, FileKind.PDF, FileKind.OTHER),
            kindsByCount(listOf(FileKind.OTHER, FileKind.BOOK, FileKind.PDF, FileKind.BOOK, FileKind.IMAGE, FileKind.BOOK)),
        )
        assertEquals(emptyList<FileKind>(), kindsByCount(emptyList()))
    }

    @Test fun everyKindHasItsOwnIconAndLabel() {
        assertEquals(FileKind.entries.size, FileKind.entries.map { kindIcon(it).name }.toSet().size)
        assertEquals(FileKind.entries.size, FileKind.entries.map { it.label }.toSet().size)
        assertTrue(FileKind.entries.all { it.label.isNotBlank() })
    }
}
