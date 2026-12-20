package com.hrips.browser

import org.junit.Assert.*
import org.junit.Test

class GlassAndPhotoTest {
    private val page = "https://album.example/title"
    private val thumb = "https://img.example/cover-64.jpg"
    private val large = "https://img.example/cover-1200.jpg"
    private val original = "https://album.example/cover.png?size=1400"
    private val hint = PictureHint(page, thumb, "", 64, listOf(large, large, thumb), 120L)
    private fun picks(
        info: PictureHint? = hint, link: String? = null, at: Long = 300L,
        item: String = thumb, priv: Boolean = false,
    ) = PictureSource.candidates(page, item, link, info, at, priv)

    @Test fun noUnnecessaryRenderBackend() {
        assertFalse(GlassStyle().needsBackdrop)
        assertFalse(GlassStyle(true, blurDp = 0, refraction = 0).needsBackdrop)
        assertTrue(GlassStyle(true, blurDp = 0).needsBackdrop)
        assertFalse(GlassStyle(true, transparency = 0).needsBackdrop)
        assertTrue(GlassStyle(true).needsBackdrop)
    }

    @Test fun panelsAreOpaqueWithoutEdgeUnlessGlassAsksForIt() {
        val cs = androidx.compose.material3.lightColorScheme()
        assertFalse(GlassStyle(true).glassPanels)
        assertFalse(GlassStyle(false, panels = true).glassPanels)
        try {
            PanelGlass.on = false
            assertEquals(1f, panelFill(cs).alpha)
            assertNull(panelEdge(cs))
            PanelGlass.on = GlassStyle(true, panels = true).glassPanels
            assertTrue(panelFill(cs).alpha < 1f)
            assertNotNull(panelEdge(cs))
        } finally {
            PanelGlass.on = false
        }
    }

    @Test fun limitsProtectReadability() {
        assertEquals(GlassStyle(true, 90, 0), GlassStyle(true, Int.MAX_VALUE, -2).normalized())
        assertEquals(GlassStyle(true, 0, 24), GlassStyle(true, -88, Int.MAX_VALUE).normalized())
        assertEquals(GlassStyle(true, refraction = 100, dispersion = 0), GlassStyle(true, refraction = 400, dispersion = -1).normalized())
    }

    @Test fun useVariantsOnlyOfHeldPictureAndKeepLastResort() {
        assertEquals(listOf(original, large, thumb), picks(link = original))
        assertEquals(listOf(large, thumb), picks(hint.copy(document = "$page#artist")))
        assertEquals(listOf(thumb), picks(hint.copy(current = "$thumb?q", src = "")))
        assertEquals(listOf(thumb), picks(hint.copy(document = "https://album.example/other")))
        assertEquals(listOf(thumb), picks(at = 5_400L))
        assertEquals(listOf(thumb), picks(at = 90L))
    }

    @Test fun acceptsCurrentSrcAndFallbackSrc() {
        val other = "https://img.example/preview-128.jpg"
        assertEquals(listOf(large, other, thumb), picks(hint.copy(src = thumb, current = other)))
        assertEquals(listOf(large, other), picks(hint.copy(src = thumb, current = other, options = listOf(large)), item = other))
    }

    @Test fun declaredOriginalsOnOtherHostsButNeverLocalOrDowngraded() {
        val cdn = "https://cdn.other.example/full/cover.jpg"
        val refused = listOf("http://img.example/f.jpg", "file:///f.jpg", "https://img.example:8080/f.jpg",
            "https://localhost/f.jpg", "https://192.168.1.4/f.jpg", "https://printer.local/f.jpg", "https://10.0.0.2/f.jpg")
        assertEquals(listOf(cdn, thumb), picks(hint.copy(options = refused + cdn), link = "https://album.example/cover.png/page"))
        assertEquals(listOf(thumb), picks(null, "https://album.example/album?file=.jpg"))
        assertEquals(listOf("https://else.example/album.jpg", thumb), picks(null, "https://else.example/album.jpg"))
        assertEquals(listOf(original, thumb), picks(null, original))
        assertEquals(listOf(thumb), picks(null, null))
    }

    @Test fun searchResultLinksLeadToTheOriginal() {
        val yandex = "https://yandex.ru/images/search?pos=3&img_url=https%3A%2F%2Fphoto.site%2Fbig%2Fp.jpg&text=x"
        val google = "https://www.google.com/imgres?imgurl=https://pics.example/a.png&imgrefurl=https://pics.example/"
        val bing = "https://www.bing.com/images/search?view=detailV2&mediaurl=https%3a%2f%2fimg.example%2fhd.webp"
        assertEquals(listOf("https://photo.site/big/p.jpg"), PictureSource.linkOriginals(yandex))
        assertEquals(listOf("https://pics.example/a.png"), PictureSource.linkOriginals(google))
        assertEquals(listOf("https://img.example/hd.webp"), PictureSource.linkOriginals(bing))
        assertEquals(listOf("https://photo.site/big/p.jpg", thumb), picks(null, yandex))
        assertTrue(PictureSource.linkOriginals("https://example.org/article").isEmpty())
    }

    @Test fun smallPicturesAreEnlargedOnlyForDisplay() {
        assertEquals(168 to 120, PictureSource.contain(56, 40, 1600, 1000, upscale = 3f))
        assertEquals(1600 to 1000, PictureSource.contain(3200, 2000, 1600, 1000))
        assertEquals(4096 to 2560, PictureSource.decodeSize(8000, 5000))
        val (w, h) = PictureSource.decodeSize(4000, 4000)!!
        assertTrue(w.toLong() * h <= PictureSource.MAX_DECODED)
    }

    @Test fun variantsDoNotSendPrivateTabRequests() {
        assertTrue(picks(link = original, priv = true).isEmpty())
        assertTrue(picks(item = "blob:https://img.example/p").isEmpty())
        assertTrue(picks(item = "data:image/png;base64,AAAA").isEmpty())
        assertTrue(picks(item = "file:///p.png").isEmpty())
    }

    @Test fun urlSizeAndNumberAreBounded() {
        assertTrue(picks(item = page + "x".repeat(4100)).isEmpty())
        val many = (1..10).map { "https://img.example/v$it.jpg" }
        assertEquals(many.take(PictureSource.MAX_VARIANTS) + thumb, picks(hint.copy(options = many)))
    }

    @Test fun scaleDownOnlyInPhysicalPixels() {
        assertEquals(56 to 56, PictureSource.fit(56, 56, 800, 880))
        assertEquals(800 to 450, PictureSource.fit(3840, 2160, 800, 880))
        assertEquals(396 to 880, PictureSource.fit(1080, 2400, 800, 880))
        assertEquals(800 to 1, PictureSource.fit(60000, 1, 800, 880))
    }

    @Test fun avoidHugeOrZeroSizeDecodes() {
        assertNull(PictureSource.fit(12000, 12000, 1080, 1080))
        assertNull(PictureSource.fit(Int.MAX_VALUE, Int.MAX_VALUE, 2048, 2048))
        assertNull(PictureSource.fit(0, 320, 1080, 1080))
        assertNull(PictureSource.fit(640, 320, 0, 1080))
    }
}
