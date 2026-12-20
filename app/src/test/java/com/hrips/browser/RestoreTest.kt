package com.hrips.browser

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RestoreTest {
    private val app = ApplicationProvider.getApplicationContext<HripsApp>()
    private val store = app.store
    private fun file(suffix: String = "") = File(app.filesDir, "tabs.json$suffix")
    private fun json(time: Int, id: String) = """{"savedAt":$time,"schema":1,"index":0,"tabs":[{"u":"https://$id.test","id":"$id"}]}"""

    @Test fun missingMainTakesValidBackupNotBrokenTemporaryFile() {
        store.deleteSavedTabsKeepSaving()
        file(".bak").writeText(json(4, "backup"))
        file(".tmp").writeText("{\"tabs\":[")
        assertEquals("backup", store.loadTabRestore().tabs.single().id)
    }

    @Test fun fullyWrittenNewerTempWins() {
        store.deleteSavedTabsKeepSaving()
        file().writeText(json(3, "main"))
        file(".tmp").writeText(json(4, "newer"))
        assertEquals("newer", store.loadTabRestore().tabs.single().id)
    }

    @Test fun duplicateIdsAreRepairedBeforeComposeGetsTheList() {
        store.deleteSavedTabsKeepSaving()
        file().writeText("""{"schema":1,"tabs":[{"u":"a","id":"same"},{"u":"b","id":"same"}]}""")
        val tabs = store.loadTabRestore().tabs
        assertEquals(listOf("a", "b"), tabs.map { it.url })
        assertNotEquals(tabs[0].id, tabs[1].id)
    }

    @Test fun unchangedSessionDoesNotRewriteOrDisplaceBackup() {
        store.deleteSavedTabsKeepSaving()
        repeat(2) {
            store.saveTabSnapsDeferred({ listOf(TabSnap("https://test/", "заголовок", "данные", "id")) }, 0)
            store.flushToDiskBlocking()
        }
        assertTrue(file().isFile)
        assertFalse(file(".bak").exists())
        assertEquals("данные", store.loadTabRestore().tabs.single().state)
    }
}
