package com.hrips.browser

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31, 34])
class KeepAliveServiceTest {
    private fun intent(privateTab: Boolean) = Intent(KeepAliveService.ACTION_HOLD)
        .putExtra(KeepAliveService.EXTRA_TITLE, "Название страницы")
        .putExtra(KeepAliveService.EXTRA_PRIVATE, privateTab)
        .putExtra(KeepAliveService.EXTRA_MINUTES, 30)

    @Test fun logoOnNormalPublicAndUpdatedNotification() {
        val ctrl = Robolectric.buildService(KeepAliveService::class.java).create()
        val service = ctrl.get()
        try {
            service.onStartCommand(intent(false), 0, 1)
            val first = shadowOf(service).lastForegroundNotification
            assertEquals(R.drawable.ic_stat_panda, first.smallIcon.resId)
            assertEquals(R.drawable.ic_stat_panda, first.publicVersion.smallIcon.resId)
            assertEquals(R.drawable.icon_preview_light, first.getLargeIcon().resId)
            assertEquals("Название страницы", first.extras.getCharSequence(Notification.EXTRA_TITLE))
            assertNotEquals("Название страницы", first.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE))
            assertTrue(first.actions.isNullOrEmpty())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(12))
            val manager = service.getSystemService(NotificationManager::class.java)
            val updated = shadowOf(manager).getNotification(shadowOf(service).lastForegroundNotificationId)
            assertEquals(R.drawable.ic_stat_panda, updated.smallIcon.resId)
            assertEquals("Освободить память", updated.actions.single().title)
        } finally { ctrl.destroy() }
    }

    @Test fun privateNotificationDoesNotContainSiteTitle() {
        val ctrl = Robolectric.buildService(KeepAliveService::class.java).create()
        val service = ctrl.get()
        try {
            service.onStartCommand(intent(true), 0, 1)
            val n = shadowOf(service).lastForegroundNotification
            assertEquals(Notification.VISIBILITY_SECRET, n.visibility)
            assertEquals("Приватная вкладка", n.extras.getCharSequence(Notification.EXTRA_TITLE))
            assertEquals(R.drawable.ic_stat_panda, n.smallIcon.resId)
            service.onStartCommand(Intent(KeepAliveService.ACTION_STOP), 0, 2)
            assertTrue(shadowOf(service).isForegroundStopped)
        } finally { ctrl.destroy() }
    }
}
