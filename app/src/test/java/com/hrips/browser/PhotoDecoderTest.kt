package com.hrips.browser

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [31])
class PhotoDecoderTest {
    @Test fun reportsOriginalSizeButDecodesOnlyForScreen() {
        val input = Bitmap.createBitmap(1600, 1000, Bitmap.Config.ARGB_8888)
        input.eraseColor(0xffac37b1.toInt())
        val bytes = ByteArrayOutputStream().also { input.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val photo = PictureLoader.decode("test", bytes, 800)
        assertEquals("1600 × 1000", photo.resolution)
        assertEquals(800, photo.bitmap.width)
        assertEquals(500, photo.bitmap.height)
    }

    @Test fun unreadableAndOversizedFilesAreRejected() {
        assertTrue(runCatching { PictureLoader.decode("test", ByteArray(28), 1080) }.isFailure)
        assertTrue(runCatching { PictureLoader.decode("test", ByteArray(PictureSource.MAX_BYTES + 1), 1080) }.isFailure)
    }

    @Test fun largerArtWinsOverAValid320pxFile() = runBlocking {
        val requests = mutableListOf<String>()
        val result = PictureLoader.choose(listOf("medium", "full", "held"), 1900, 58) { url, _ ->
            requests.add(url)
            val n = if (url == "medium") 320 else 1280
            val bitmap = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            PictureLoader.decode(url, bytes, 1900)
        } as PicturePreview.Ready
        assertEquals(listOf("medium", "full"), requests)
        assertEquals("full", result.url)
        assertEquals(1280, result.bitmap.width)
    }

    @Test fun aFailedUpgradeDoesNotEraseTheBestValidImage() = runBlocking {
        val image = Bitmap.createBitmap(86, 86, Bitmap.Config.ARGB_8888).asImageBitmap()
        val fallback = PicturePreview.Ready("thumb", image, 86, 86)
        val result = PictureLoader.choose(listOf("broken", "timeout", "thumb"), 1080, 86) { url, _ ->
            fallback.takeIf { url == "thumb" }
        }
        assertSame(fallback, result)
        assertSame(fallback, PictureLoader.choose(listOf("thumb", "broken", "original"), 1080, 56) { url, _ ->
            fallback.takeIf { url == "thumb" }
        })
    }
}
