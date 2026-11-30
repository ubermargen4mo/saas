package com.hrips.browser.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.hrips.browser.BarPalette
import com.hrips.browser.BarPill
import com.hrips.browser.CapsuleGlass
import com.hrips.browser.GlassFrame
import com.hrips.browser.HripsTheme
import com.hrips.browser.THEME_MODE_LIGHT
import java.io.File
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ru-rRU-w411dp-h914dp-normal-long-notround-any-420dpi-keyshidden-nonav", application = android.app.Application::class)
class GlassFixtureScreens : Tour("review") {
    private val blur = CapsuleGlass.Companion.javaClass.getDeclaredMethod("blur", Bitmap::class.java, Int::class.javaPrimitiveType).apply { isAccessible = true }
    private val colors = listOf(Color(0xFF004AD8), Color(0xFFFFC037), Color(0xFF9525D4), Color(0xFF06BA8F))
    private fun fixture(w: Int, h: Int): Bitmap {
        val pixels = IntArray(w*h) { colors[((it % w) * 16 / w + (it / w) * 6 / h) % colors.size].toArgb() }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
    }

    @Test fun outdatedGlassFrameIsOnlyKeptForFadeAndClearedOnReset() {
        var epoch = 0
        val glass = CapsuleGlass(currentScrollEpoch = { epoch })
        val frame = GlassFrame(fixture(8, 8).asImageBitmap(), 0, 0, 40, 40)
        setState(glass, "frame", frame)
        assertSame(frame, glass.currentFrame())
        epoch++
        assertNull(glass.currentFrame())
        assertSame(frame, glass.frame)
        glass.reset()
        assertNull(glass.frame)
    }

    @Test fun glassWithBlurredSample() {
        val bmp = fixture(216, 90)
        val original = bmp.getPixel(13, 15)
        blur.invoke(CapsuleGlass.Companion, bmp, 3)
        assertNotEquals(original, bmp.getPixel(13, 15))
        val glass = CapsuleGlass()
        setState(glass, "frame", GlassFrame(bmp.asImageBitmap(), 0, 0, 1080, 2400))
        compose.setContent {
            HripsTheme(mode = THEME_MODE_LIGHT) {
                Box(Modifier.fillMaxSize()) {
                    Canvas(Modifier.fillMaxSize()) {
                        for (row in 0..5) for (col in 0..15) {
                            val w = size.width / 16
                            val h = size.height / 6
                            drawRect(colors[(row + col) % colors.size], Offset(col*w, row*h), Size(w+1, h+1))
                        }
                    }
                    Text("Тестовая подложка", Modifier.align(Alignment.TopCenter).padding(top = 36.dp), color = Color.White)
                    BarPill(BarPalette(Color(0xFFF6F6F8), Color(0xFF16171A), Color.Black.copy(alpha = .14f)), Modifier.align(Alignment.BottomCenter).padding(bottom = 44.dp), glass = glass) {
                        Text("example.com", Modifier.padding(horizontal = 100.dp, vertical = 16.dp), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        shot("07_glass_fixture")
    }

    @Test fun blurWorkerMicrobenchmark() {
        val out = File(System.getProperty("roborazzi.output.dir"), "review/blur.tsv")
        out.parentFile?.mkdirs()
        out.printWriter().use { report ->
            report.println("width\theight\tmedian_ms\tp95_ms\tloops\tworking_bytes_lower_bound")
            for ((w,h) in listOf(180 to 85, 216 to 90, 240 to 106)) {
                val bmp = fixture(w,h)
                repeat(80) { blur.invoke(CapsuleGlass.Companion, bmp, 3) }
                val samples = List(120) {
                    val start = System.nanoTime()
                    blur.invoke(CapsuleGlass.Companion, bmp, 3)
                    (System.nanoTime() - start) / 1_000_000.0
                }.sorted()
                report.println("$w\t$h\t${(samples[59]+samples[60])/2}\t${samples[113]}\t120\t${w*h*12}")
                bmp.recycle()
            }
        }
    }
}
