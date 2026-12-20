package com.hrips.browser

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

class DownloadService : Service() {
    private val handler = MainThread.handler
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastStartId = 0
    private var renewedAt = 0L
    private val downloads get() = (application as HripsApp).downloads

    private fun listen() {
        downloads.serviceChanged = {
            handler.removeCallbacks(tick)
            handler.post(tick)
        }
    }

    private fun detach() {
        downloads.serviceChanged = null
        handler.removeCallbacks(tick)
        releaseWake()
    }

    private val tick = object : Runnable {
        override fun run() {
            val running = downloads.items.filter(downloads::isActive)
            if (running.isEmpty()) {
                detach()
                ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf(lastStartId)
                return
            }
            // Для ожидания сети есть NetworkCallback, для повтора — отдельный таймер.
            val transferring = running.any { it.status == DlStatus.RUNNING }
            if (transferring) acquireWake() else releaseWake()
            val key = notificationKey(running)
            if (key != shownKey) {
                runCatching { getSystemService(NotificationManager::class.java).notify(ID, build(running)) }
                    .onSuccess { shownKey = key }
            }
            if (transferring) handler.postDelayed(this, TICK_MS)
        }
    }

    private var shownKey: List<Any?>? = null

    // Система всё равно пропускает обновления уведомления чаще ~раза в секунду, а каждое стоит IPC и перерисовки шторки.
    private fun notificationKey(running: List<DownloadItem>): List<Any?> {
        val total = if (running.all { it.total > 0 }) running.sumOf { it.total } else 0L
        val done = running.sumOf { it.done }
        return listOf(
            running.size,
            running.firstOrNull()?.name,
            running.all { it.isPrivate },
            running.any { it.canPause },
            running.map { it.status },
            running.firstOrNull { it.waitReason != null }?.waitReason,
            if (total > 0) (100.0 * done / total).toInt() else done shr 20,
            running.sumOf { it.speed } shr 15,
        )
    }

    private fun acquireWake() {
        val wl = wakeLock ?: (getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hrips:download")
            ?.also { it.setReferenceCounted(false); wakeLock = it }
            ?: return
        val now = SystemClock.elapsedRealtime()
        if (wl.isHeld && now - renewedAt < WAKE_TIMEOUT_MS / 2) return
        runCatching { wl.acquire(WAKE_TIMEOUT_MS) }.onSuccess { renewedAt = now }
    }

    private fun releaseWake() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
    }

    private fun action(code: Int, action: String): PendingIntent = PendingIntent.getService(
        this, code,
        Intent(this, DownloadService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun build(running: List<DownloadItem>): Notification {
        val title = when {
            running.isEmpty() -> "Загрузки"
            running.all { it.isPrivate } ->
                if (running.size == 1) "Приватная загрузка" else "Приватные загрузки: ${running.size}"
            running.size == 1 -> running[0].name
            else -> "Загрузки: ${running.size}"
        }
        val allWaiting = running.isNotEmpty() && running.all { it.status == DlStatus.WAITING }
        val canPause = running.any { it.canPause }
        val b = NotificationCompat.Builder(this, Downloads.CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentIntent(downloads.openPageIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (canPause) b.addAction(android.R.drawable.ic_media_pause, "Пауза", action(1002, ACTION_PAUSE_ALL))
        b.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Отменить", action(1001, ACTION_CANCEL_ALL))

        val known = running.filter { it.total > 0 }
        val totalKnown = known.size == running.size && known.isNotEmpty()
        val doneBytes = running.sumOf { it.done }
        val speed = running.sumOf { it.speed }
        b.setContentText(
            when {
                allWaiting -> running.firstOrNull { it.waitReason != null }?.waitReason ?: "Ожидание"
                totalKnown -> {
                    val s = Formatter.formatShortFileSize(this, doneBytes) + " из " +
                        Formatter.formatShortFileSize(this, known.sumOf { it.total })
                    if (speed > 0) s + " • " + Formatter.formatShortFileSize(this, speed) + "/с" else s
                }
                else -> Formatter.formatShortFileSize(this, doneBytes)
            },
        )
        if (totalKnown) {
            val total = known.sumOf { it.total }
            b.setProgress(100, (100.0 * doneBytes / total).toInt().coerceIn(0, 100), false)
        } else {
            b.setProgress(0, 0, !allWaiting)
        }
        return b.build()
    }

    private fun showPaused(downloads: Downloads) {
        val paused = downloads.items.filter { it.status == DlStatus.PAUSED }
        val nm = getSystemService(NotificationManager::class.java)
        if (paused.isEmpty()) {
            nm.cancel(PAUSED_ID)
            return
        }
        val title = when {
            paused.all { it.isPrivate } -> "Загрузки приостановлены"
            paused.size == 1 -> paused[0].name
            else -> "Загрузки приостановлены: ${paused.size}"
        }
        val n = NotificationCompat.Builder(this, Downloads.CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(if (paused.all { it.validator != null }) "Приостановлено. Прогресс сохранён" else "Приостановлено. Без докачки файл загрузится заново")
            .setContentIntent(downloads.openPageIntent())
            .addAction(android.R.drawable.ic_media_play, "Продолжить", action(1003, ACTION_RESUME_ALL))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Отменить", action(1001, ACTION_CANCEL_ALL))
            .setOnlyAlertOnce(true)
            .setAutoCancel(false)
            .build()
        runCatching { nm.notify(PAUSED_ID, n) }
    }

    private fun stopForegroundNow() {
        detach()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        try {
            // Если процесс запущен кнопкой в старом уведомлении, дождаться очереди уже в foreground.
            if (intent?.action != null) {
                ServiceCompat.startForeground(this, ID, build(emptyList()), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                downloads.whenRestored {
                    try {
                        dispatch(intent, startId)
                    } catch (e: Exception) {
                        AppLog.w("Downloads", "Не удалось выполнить действие с загрузками", e)
                        detach()
                        stopSelf(startId)
                    }
                }
                return START_NOT_STICKY
            }
            return dispatch(intent, startId)
        } catch (e: Exception) {
            // Лимит dataSync на Android 15+ или запуск из фона: не роняем весь браузер.
            AppLog.w("Downloads", "Не удалось запустить фоновую службу", e)
            detach()
            stopSelf(startId)
            return START_NOT_STICKY
        }
    }

    private fun dispatch(intent: Intent?, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        listen()
        when (intent?.action) {
            ACTION_CANCEL_ALL -> {
                downloads.cancelAll()
                nm.cancel(PAUSED_ID)
                stopForegroundNow()
                stopSelf(startId)
                return START_NOT_STICKY
            }
            ACTION_PAUSE_ALL -> {
                downloads.pauseAll()
                showPaused(downloads)
                // В очереди могут остаться потоки без паузы и файлы на этапе сохранения.
                if (downloads.items.none(downloads::isActive)) {
                    stopForegroundNow()
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            }
            ACTION_RESUME_ALL -> {
                nm.cancel(PAUSED_ID)
                downloads.resumeAll()
            }
            else -> nm.cancel(PAUSED_ID)
        }
        val queue = downloads.items.filter(downloads::isActive)
        ServiceCompat.startForeground(this, ID, build(queue), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        shownKey = notificationKey(queue)
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        detach()
        downloads.pauseFromServiceTimeout()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        detach()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val ID = 1
        const val PAUSED_ID = 2
        const val WAKE_TIMEOUT_MS = 2L * 60L * 1000L
        const val TICK_MS = 1_000L
        const val ACTION_CANCEL_ALL = "com.hrips.browser.DOWNLOAD_CANCEL_ALL"
        const val ACTION_PAUSE_ALL = "com.hrips.browser.DOWNLOAD_PAUSE_ALL"
        const val ACTION_RESUME_ALL = "com.hrips.browser.DOWNLOAD_RESUME_ALL"
    }
}
