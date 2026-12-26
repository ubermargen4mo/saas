package com.hrips.browser

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.*
import org.junit.Test

class GlassPipelineTest {
    private val page = Rect(0f, 100f, 1080f, 2300f)

    @Test fun frostIsSmallerOnlyWhenBlurHidesIt() {
        assertNull(FrostSpec.of(0f))
        assertEquals(1f, FrostSpec.of(2.75f)!!.scale)
        assertEquals(2.75f, FrostSpec.of(2.75f)!!.radius, 0.01f)
        assertEquals(0.5f, FrostSpec.of(9f)!!.scale)
        assertEquals(0.25f, FrostSpec.of(66f)!!.scale)
        for (px in 1..120) assertTrue(FrostSpec.of(px.toFloat())!!.radius > 0f)
    }

    @Test fun frostCoversTheCapsulesAndStaysInsideThePage() {
        val lenses = listOf(Rect(33f, 2100f, 176f, 2243f), Rect(904f, 2100f, 1047f, 2243f))
        val area = frostBounds(lenses, page, 14f)!!
        for (l in lenses) assertTrue(area.left <= l.left && area.right >= l.right && area.top <= l.top - 14f && area.bottom >= l.bottom + 14f)
        assertTrue(area.left >= page.left && area.right <= page.right && area.bottom <= page.bottom)
        assertNull(frostBounds(emptyList(), page, 14f))
        assertNull(frostBounds(lenses, Rect.Zero, 14f))
        assertNull(frostBounds(listOf(Rect(0f, 5000f, 100f, 5100f)), page, 14f))
    }

    @Test fun compactBarNeedsASmallFrostWithASteadyWidth() {
        val a = frostBounds(listOf(Rect(400f, 2180f, 680f, 2260f)), page, 14f)!!
        val b = frostBounds(listOf(Rect(405f, 2180f, 675f, 2260f)), page, 14f)!!
        assertTrue(a.width < 480f)
        assertEquals(a, b)
    }

    @Test fun opaqueCapsuleFollowsTheSiteAndStaysReadable() {
        val levels = listOf(0, 32, 64, 96, 128, 160, 192, 224, 255)
        for (r in levels) for (g in levels) for (b in levels) {
            val site = Color(r, g, b)
            val (fill, ink) = siteCapsule(site)
            val x = fill.luminance()
            val y = ink.luminance()
            val ratio = (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
            assertTrue("Contrast $ratio on $site", ratio >= 4f)
            assertEquals(1f, fill.alpha)
        }
        assertNotEquals(siteCapsule(Color(0xFFFFDD2D)).first, siteCapsule(Color(0xFF2D7DFF)).first)
    }
}
