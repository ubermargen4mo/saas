package com.hrips.browser

import androidx.core.net.toUri
import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate

class SiteNotifications(private val app: Application) {
    private val main = MainThread.handler
    private val shown = HashMap<Int, WebNotification>()
    private val byKey = HashMap<String, Int>()
    private var nextId = 5000
    private var channelReady = false

    val delegate = object : WebNotificationDelegate {
        override fun onShowNotification(notification: WebNotification) {
            main.post { show(notification) }
        }

        override fun onCloseNotification(notification: WebNotification) {
            main.post { close(notification) }
        }
    }

    private fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel() {
        if (channelReady) return
        app.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Уведомления сайтов", NotificationManager.IMPORTANCE_DEFAULT))
        channelReady = true
    }

    private fun show(n: WebNotification) {
        if (!canNotify() || (app as? HripsApp)?.store?.siteNotifications == false) {
            n.dismiss()
            return
        }
        ensureChannel()
        val key = n.source.orEmpty() + "|" + n.tag.orEmpty()
        val id = if (!n.tag.isNullOrEmpty()) byKey.getOrPut(key) { nextId++ } else nextId++
        shown[id]?.let { old -> if (old !== n) old.dismiss() }
        shown[id] = n

        val tap = PendingIntent.getActivity(
            app, id,
            Intent(app, MainActivity::class.java)
                .putExtra(EXTRA_ID, id)
                .apply { if (!n.privateBrowsing) putExtra(EXTRA_SOURCE, n.source) }
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val host = n.source?.let { it.toUri().host ?: it }
        val notification = Notification.Builder(app, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(n.title.orEmpty().ifBlank { host ?: "Сайт" })
            .setContentText(n.text)
            .setSubText(host)
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        app.getSystemService(NotificationManager::class.java).notify(id, notification)
    }

    private fun close(n: WebNotification) {
        val id = shown.entries.firstOrNull { it.value === n }?.key ?: return
        shown.remove(id)
        byKey.entries.removeAll { it.value == id }
        app.getSystemService(NotificationManager::class.java).cancel(id)
        n.dismiss()
    }

    fun clicked(id: Int, browser: Browser, source: String? = null) {
        val n = shown.remove(id)
        if (n == null) {
            // Процесс успел завершиться после показа (типично для push): самого уведомления движка уже нет,
            // поэтому просто открываем сайт, от которого оно пришло.
            openSource(source, browser)
            return
        }
        byKey.entries.removeAll { it.value == id }
        app.getSystemService(NotificationManager::class.java).cancel(id)
        browser.focusSite(n.source)
        n.click()
        n.dismiss()
    }

    private fun openSource(source: String?, browser: Browser) {
        val uri = source?.let { runCatching { it.toUri() }.getOrNull() } ?: return
        if (uri.scheme != "https" && uri.scheme != "http") return
        val key = siteKey(source) ?: return
        if (browser.tabs.any { it.siteHost() == key }) browser.focusSite(source)
        else browser.newTab(uri.toString(), returnToPrevious = false)
    }

    companion object {
        const val EXTRA_ID = "site_notification_id"
        const val EXTRA_SOURCE = "site_notification_source"
        private const val CHANNEL = "site_notifications"
    }
}
