package com.hrips.browser

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class GlassPersistenceTest {
    private val app = ApplicationProvider.getApplicationContext<HripsApp>()
    @Test fun offForUpgradesAndPersistsWhenOptedIn() {
        val store = Store(app)
        assertEquals(GlassStyle(), store.glass)
        store.updateGlass(GlassStyle(true, 52, 18, false, tabsFirst = true, keepExpanded = true, refraction = 35, dispersion = 70, panels = true))
        assertEquals(GlassStyle(true, 52, 18, false, tabsFirst = true, keepExpanded = true, refraction = 35, dispersion = 70, panels = true), Store(app).glass)
        store.updateGlass(store.glass.copy(enabled = false))
        assertEquals(GlassStyle(false, 52, 18, false, tabsFirst = true, keepExpanded = true, refraction = 35, dispersion = 70, panels = true), Store(app).glass)
    }

    @Test fun clampsValuesBeforeTheyReachRendering() {
        Store(app).updateGlass(GlassStyle(true, -30, 52))
        assertEquals(GlassStyle(true, 0, 24), Store(app).glass)
    }
}
