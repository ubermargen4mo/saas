package com.hrips.browser

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ExtensionPackagesTest {
    @get:Rule val dir = TemporaryFolder()

    private val plain = """{"manifest_version":2,"name":"Тест","version":"1.0"}"""
    private val withId = """{"manifest_version":3,"name":"Тест","version":"1.0","browser_specific_settings":{"gecko":{"id":"a@b.c"}}}"""

    private fun zip(vararg files: Pair<String, String>): File = dir.newFile().also { f ->
        ZipOutputStream(f.outputStream()).use { z ->
            files.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() }
        }
    }

    private fun entries(f: File) = ZipFile(f).use { z -> z.entries().asSequence().associate { it.name to z.getInputStream(it).readBytes().toString(Charsets.UTF_8) } }

    @Test fun onlyHttpsLinksToXpiAreIntercepted() {
        assertTrue(ExtensionPackages.isXpiUrl("https://addons.mozilla.org/firefox/downloads/file/1/a.xpi"))
        assertTrue(ExtensionPackages.isXpiUrl("https://addons.mozilla.org/firefox/downloads/file/1/a.XPI?src=x#y"))
        assertFalse(ExtensionPackages.isXpiUrl("http://addons.mozilla.org/a.xpi"))
        assertFalse(ExtensionPackages.isXpiUrl("https://site.test/page?file=a.xpi"))
        assertFalse(ExtensionPackages.isXpiUrl("file:///sdcard/a.xpi"))
    }

    @Test fun signedPackageIsNotTouched() {
        val f = zip("manifest.json" to plain, "META-INF/mozilla.rsa" to "x", "a.js" to "1")
        val out = dir.newFile()
        val info = ExtensionPackages.prepare(f, out, "s", developer = true)
        assertTrue(info.signed)
        assertArrayEquals(f.readBytes(), out.readBytes())
    }

    @Test fun githubFolderIsUnwrappedAndGetsStableId() {
        val f = zip("repo-main/manifest.json" to plain, "repo-main/js/a.js" to "1", "readme.txt" to "нет", "repo-main/../evil.js" to "x")
        val a = dir.newFile(); val b = dir.newFile()
        val one = ExtensionPackages.prepare(f, a, "content://x", developer = true)
        val two = ExtensionPackages.prepare(f, b, "content://x", developer = true)
        assertEquals(one.id, two.id)
        assertNotEquals(one.id, ExtensionPackages.generatedId("content://y"))
        val got = entries(a)
        assertEquals(setOf("manifest.json", "js/a.js"), got.keys)
        assertEquals(one.id, JSONObject(got.getValue("manifest.json")).getJSONObject("browser_specific_settings").getJSONObject("gecko").getString("id"))
    }

    @Test fun ownIdIsKept() {
        assertEquals("a@b.c", ExtensionPackages.inspect(zip("manifest.json" to withId)).id)
        assertEquals("a@b.c", ExtensionPackages.prepare(zip("x/manifest.json" to withId), dir.newFile(), "s", true).id)
    }

    @Test fun badFilesGiveClearErrors() {
        val junk = dir.newFile().apply { writeText("не архив") }
        assertThrows(ExtPackageException::class.java) { ExtensionPackages.inspect(junk) }
        assertThrows(ExtPackageException::class.java) { ExtensionPackages.inspect(zip("a.js" to "1")) }
        assertThrows(ExtPackageException::class.java) { ExtensionPackages.inspect(zip("manifest.json" to "{")) }
    }

    @Test fun backupRoundTrip() {
        val xpi = zip("manifest.json" to withId)
        val out = dir.newFile()
        val item = ExtBackupItem("a@b.c", "Тест", "1.0", enabled = false, pinned = true, file = "extensions/0.xpi")
        out.outputStream().use { ExtensionPackages.writeBackup(it, listOf(item to xpi)) }
        val back = ExtensionPackages.readBackup(out)!!.single()
        assertEquals("a@b.c", back.id); assertFalse(back.enabled); assertTrue(back.pinned)
        val restored = dir.newFile()
        ExtensionPackages.extract(out, back.file, restored)
        assertArrayEquals(xpi.readBytes(), restored.readBytes())
        assertNull(ExtensionPackages.readBackup(xpi))
    }

    @Test fun backupSkipsMissingAndUnsafeFiles() {
        val f = zip(ExtensionPackages.BACKUP_INDEX to """{"version":1,"extensions":[{"id":"a","file":"../a.xpi"},{"id":"b","file":"нет.xpi"}]}""")
        assertEquals(0, ExtensionPackages.readBackup(f)!!.size)
        assertThrows(ExtPackageException::class.java) { ExtensionPackages.readBackup(zip(ExtensionPackages.BACKUP_INDEX to """{"version":9}""")) }
    }

    @Test fun installedFileIsFoundOnlyInsideProfile() {
        val xpi = File(dir.root, "mozilla/abc.default/extensions/a@b.c.xpi").apply { parentFile!!.mkdirs(); writeText("x") }
        assertEquals(xpi, ExtensionPackages.installedFile(dir.root, "a@b.c"))
        assertNull(ExtensionPackages.installedFile(dir.root, "../a@b.c"))
        assertNull(ExtensionPackages.installedFile(dir.root, "другое"))
    }

    @Test fun fileNamesAreSafe() {
        assertEquals("a b-1.0.xpi", ExtensionPackages.safeFileName("a/b", "1.0", "xpi"))
        assertEquals("extension.xpi", ExtensionPackages.safeFileName("///", "", "xpi"))
    }

    @Test fun updatesOnceADay() {
        val day = 24 * 3600 * 1000L
        assertTrue(Extensions.updatesDue(0, day)); assertFalse(Extensions.updatesDue(day, day + 1)); assertTrue(Extensions.updatesDue(2 * day, day))
    }
}
