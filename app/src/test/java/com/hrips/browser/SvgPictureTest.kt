package com.hrips.browser

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.graphics.asAndroidBitmap

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class SvgPictureTest {
    private fun decode(text: String) = PictureLoader.decode("https://a.example/x.svg", text.toByteArray(), PictureSource.MAX_EDGE)
    private fun svg(attrs: String, body: String) = """<svg xmlns="http://www.w3.org/2000/svg" $attrs>$body</svg>"""
    private fun PicturePreview.Ready.at(x: Float, y: Float) = bitmap.asAndroidBitmap().let { it.getPixel((it.width * x).toInt(), (it.height * y).toInt()) }

    @Test fun drawsAtScreenResolutionButReportsDeclaredSize() {
        val p = decode(svg("""width="24" height="12"""", """<rect width="12" height="12" fill="#f00"/><rect x="12" width="12" height="12" fill="#00f"/>"""))
        assertEquals("SVG · 24 × 12", p.resolution)
        assertEquals(SvgPicture.RASTER_EDGE, p.bitmap.width)
        assertEquals(SvgPicture.RASTER_EDGE / 2, p.bitmap.height)
        assertEquals(0xffff0000.toInt(), p.at(0.25f, 0.5f))
        assertEquals(0xff0000ff.toInt(), p.at(0.75f, 0.5f))
        assertNull(p.backdrop)
    }

    @Test fun sizeFallsBackToViewBoxAndThenToThePageDefault() {
        assertEquals("SVG · 80 × 40", decode(svg("""viewBox="0 0 80 40"""", "")).resolution)
        assertEquals("SVG · 80 × 40", decode(svg("""width="100%" height="100%" viewBox="0 0 80 40"""", "")).resolution)
        assertEquals("SVG · 20 × 10", decode(svg("""width="20" viewBox="0 0 80 40"""", "")).resolution)
        assertEquals("SVG · 300 × 150", decode(svg("", "")).resolution)
    }

    @Test fun recognisesPrologCommentsAndGzip() {
        val plain = "\uFEFF<?xml version=\"1.0\"?>\n<!-- Generator: ${"x".repeat(5000)} -->\n" + svg("""width="4" height="4"""", "<circle r=\"9\"/>")
        assertTrue(SvgPicture.matches(plain.toByteArray()))
        assertFalse(SvgPicture.matches("<html><body>404</body></html>".toByteArray()))
        assertFalse(SvgPicture.matches("svg".toByteArray()))
        val zip = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(svg("""width="4" height="4"""", "<rect width=\"4\" height=\"4\"/>").toByteArray()) } }.toByteArray()
        assertEquals("SVG · 4 × 4", PictureLoader.decode("z", zip, 4096).resolution)
    }

    @Test fun transparentPicturesGetAContrastingBackdrop() {
        fun icon(color: String) = decode(svg("""viewBox="0 0 24 24"""", """<circle cx="12" cy="12" r="8" fill="$color"/>""")).backdrop
        assertEquals(PictureBackdrop.LIGHT, icon("#000"))
        assertEquals(PictureBackdrop.LIGHT, icon("#c2185b"))
        assertEquals(PictureBackdrop.DARK, icon("#fff"))
    }

    @Test fun hostileFilesFailInsteadOfHanging() {
        val bomb = """<!DOCTYPE svg [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;">]>""" + svg("""width="4" height="4"""", "<text>&b;</text>")
        assertTrue(runCatching { decode(bomb) }.isFailure)
        val loop = svg("""width="4" height="4"""", """<g id="a"><use href="#b"/></g><g id="b"><use href="#a"/></g>""")
        runCatching { decode(loop) } // терпимо и то и другое, главное не упасть и не зависнуть
        val uses = (1..40).joinToString("") { """<g id="g$it"><use href="#g${it - 1}"/><use href="#g${it - 1}"/></g>""" }
        val started = System.nanoTime()
        runCatching { decode(svg("""width="4" height="4"""", """<rect id="g0" width="1" height="1"/>$uses""")) }
        assertTrue((System.nanoTime() - started) / 1e9 < 30)
        assertTrue(runCatching { decode(svg("""width="4" height="4"""", "<rect")) }.isFailure)
    }

    @Test fun illustratorEntitiesStillOpen() {
        val ai = """<!DOCTYPE svg [<!ENTITY ns_extend "http://ns.adobe.com/Extensibility/1.0/">]>""" +
            """<svg xmlns="http://www.w3.org/2000/svg" xmlns:x="&ns_extend;" width="9" height="9"><rect width="9" height="9" fill="#0f0"/></svg>"""
        assertEquals(0xff00ff00.toInt(), decode(ai).at(0.5f, 0.5f))
    }

    @Test fun inlineAddressesInEveryForm() {
        val xml = svg("""width="8" height="8"""", "<path d='M0 0h8+0v8z'/>")
        val encoded = "data:image/svg+xml;utf8," + xml.replace("<", "%3C").replace(">", "%3E").replace("\"", "%22")
        assertEquals(xml, String(InlinePicture.parse(encoded)!!.bytes))
        assertEquals(xml, String(InlinePicture.parse("data:image/svg+xml,$xml")!!.bytes))
        val base64 = java.util.Base64.getEncoder().encodeToString(xml.toByteArray())
        assertEquals(xml, String(InlinePicture.parse("data:image/svg+xml;charset=utf-8;base64,${base64.replace("=", "%3D")}")!!.bytes))
        assertEquals("svg", InlinePicture.extension(InlinePicture.parse(encoded)!!.mime))
        assertNull(InlinePicture.parse("data:text/html,hi"))
        assertEquals("100% a", String(InlinePicture.parse("data:image/png,100% a")!!.bytes))
    }

    /** Файлы из папки в HRIPS_SVG_DIR рисуются в PNG рядом: глазами сверить с браузером. */
    @Test fun realFiles() {
        val dir = System.getenv("HRIPS_SVG_DIR")?.let(::File) ?: return
        dir.listFiles { f -> f.extension == "svg" }!!.forEach { f ->
            val p = PictureLoader.decode(f.name, f.readBytes(), 640)
            println("${f.name}: ${p.resolution} backdrop=${p.backdrop?.toString(16)}")
            File(dir, f.name + ".png").outputStream().use { p.bitmap.asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
