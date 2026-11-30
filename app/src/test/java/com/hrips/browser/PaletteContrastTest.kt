package com.hrips.browser

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PaletteContrastTest {
    private fun verify(fg: Color, bg: Color) {
        val a = fg.luminance()
        val b = bg.luminance()
        val ratio = (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
        assertTrue("Contrast $ratio for $fg on $bg", ratio >= 4.5f)
    }

    @Test fun statusPairsMeetTextContrast() {
        for (dark in listOf(false, true)) for (kind in StatusKind.entries) {
            val p = statusColors(kind, dark)
            verify(p.foreground, p.container)
        }
    }

    @Test fun customAccentTextMeetsContrast() {
        val levels = listOf(0, 64, 128, 192, 255)
        for (dark in listOf(false, true)) for (r in levels) for (g in levels) for (b in levels) {
            val p = seedScheme(Color(r, g, b), dark)
            verify(p.onPrimary, p.primary)
            verify(p.onSecondary, p.secondary)
            verify(p.onTertiary, p.tertiary)
            verify(p.onSurface, p.surfaceContainerHigh)
        }
    }
}
