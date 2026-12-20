package com.hrips.browser

import androidx.core.net.toUri
import androidx.core.content.edit
import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import org.mozilla.geckoview.WebResponse
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.BufferedOutputStream
import java.util.Locale
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

private val CONTENT_DISPOSITION_FILENAME_EXT = Regex("filename\\*\\s*=\\s*[^']*''([^;]+)", RegexOption.IGNORE_CASE)
private val CONTENT_DISPOSITION_FILENAME = Regex("filename\\s*=\\s*\"?([^\";]+)\"?", RegexOption.IGNORE_CASE)
private const val TAG = "Downloads"
private const val START_FAILED = "Не удалось начать загрузку. Проверьте соединение и повторите"

private fun Map<String, String>.mimeType() = this["content-type"]?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()

enum class DlStatus { QUEUED, RUNNING, PAUSED, WAITING, DONE, FAILED, CANCELLED }

class DownloadItem(val id: Int, val name: String, val mime: String) {
    var total by mutableLongStateOf(-1L)
    var done by mutableLongStateOf(0L)
    var status by mutableStateOf(DlStatus.QUEUED)
    var error by mutableStateOf<String?>(null)
    var waitReason by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false)
    var uri: Uri? = null
    var speed by mutableLongStateOf(0L)
    var startedAt = System.currentTimeMillis()
    var finishedAt by mutableLongStateOf(0L)

    var url: String? = null
    var referrer: String? = null
    @Volatile var validator: String? = null
    internal var partial: File? = null
    internal var opener: (() -> InputStream)? = null

    @Volatile var cancelled = false
    @Volatile var paused = false
    @Volatile internal var resumePending = false
    @Volatile internal var disk = 0L
    @Volatile internal var lastReadAt = 0L
    @Volatile internal var failures = 0
    @Volatile internal var lastProgressMark = 0L
    @Volatile internal var waitingForNet = false
    internal val running = AtomicBoolean(false)
    @Volatile internal var task: Runnable? = null
    @Volatile internal var fetching: CompletableFuture<WebResponse?>? = null
    @Volatile internal var publishing = false
    @Volatile internal var restart = false
    @Volatile internal var firstLength = -1L
    internal val stopped get() = cancelled || paused || resumePending
    @Volatile internal var input: InputStream? = null
    var isPrivate = false
    @Volatile internal var onDone: (() -> Unit)? = null
    internal val doneDelivered = AtomicBoolean(false)

    val canPause: Boolean get() = url != null && total > 0 && !saving && !publishing
    val canRetry: Boolean get() = url != null
}

class PendingDownload(
    val body: InputStream,
    val name: String,
    val mime: String,
    val total: Long,
    val host: String?,
    val onDone: (() -> Unit)?,
    val isPrivate: Boolean = false,
    val url: String? = null,
    val validator: String? = null,
    val referrer: String? = null,
    val bodyBytes: Long = total,
)

class Downloads(private val context: Context) {
    val items = mutableStateListOf<DownloadItem>()
    val pending = mutableStateListOf<PendingDownload>()
    val fx = DownloadFx()

    private val main = MainThread.handler
    private val prefs = context.getSharedPreferences("hrips", Context.MODE_PRIVATE)
    private val nextId = AtomicInteger(1000)
    private val io = ThreadPoolExecutor(
        3, 3,
        30L, TimeUnit.SECONDS,
        ArrayBlockingQueue(24),
        { runnable ->
            Thread(runnable, "hrips-download").apply { isDaemon = true }
        },
    ).apply { allowCoreThreadTimeOut(true) }

    // Отдельная очередь: закрытие заблокированного потока не ждёт окончания самих загрузок.
    private val closer = ThreadPoolExecutor(2, 2, 30L, TimeUnit.SECONDS, LinkedBlockingQueue()) {
        Thread(it, "hrips-download-close").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }
    internal var serviceChanged: (() -> Unit)? = null
    private var watchingNetwork = false
    private var privateDownloadsVisible = true
    private var watchdogOn = false
    private var persistQueued = false
    private val writeSeq = AtomicInteger()
    private val stateLock = Any()
    private var writtenSeq = 0

    private val partialDir: File by lazy {
        File(context.getExternalFilesDir(null) ?: context.filesDir, "partial").also { it.mkdirs() }
    }
    private val stateFile: File by lazy { File(context.filesDir, "downloads.json") }

    var requestNotifications: (() -> Unit)? = null

    private var ready = false
    private val afterRestore = ArrayDeque<() -> Unit>()

    internal fun whenRestored(block: () -> Unit) {
        if (ready) block() else afterRestore.addLast(block)
    }

    init {
        val channel = NotificationChannel(CHANNEL, "Загрузки", NotificationManager.IMPORTANCE_LOW)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        watchNetwork()
        // Не читать историю, не обходить каталог и не делать stat по каждому .part из onCreate.
        io.execute {
            val saved = runCatching { readSaved() }.getOrElse {
                AppLog.w(TAG, "state not restored", it)
                emptyList()
            }
            main.post {
                items.addAll(saved)
                ready = true
                while (afterRestore.isNotEmpty()) afterRestore.removeFirst().invoke()
                saved.filter { it.status == DlStatus.WAITING && it in items }.forEach { scheduleRetry(it) }
                serviceChanged?.invoke()
            }
        }
    }

    fun toast(msg: String) = Notices.show(msg)

    fun isActive(item: DownloadItem): Boolean =
        item.status == DlStatus.QUEUED || item.status == DlStatus.RUNNING || item.status == DlStatus.WAITING

    fun isOngoing(item: DownloadItem): Boolean = isActive(item) || item.status == DlStatus.PAUSED

    fun aggregateProgress(): Float {
        val active = items.filter(::isActive)
        if (active.isEmpty()) return 1f
        if (active.any { it.total <= 0 }) return -1f
        val total = active.sumOf { it.total }
        if (total <= 0L) return -1f
        val done = active.sumOf { it.done }
        return (done.toFloat() / total).coerceIn(0f, 1f)
    }

    internal fun discard(response: WebResponse?) = closeAsync(response?.body)

    fun request(response: WebResponse, isPrivate: Boolean = false, referrer: String? = null, onDone: (() -> Unit)? = null) {
        try {
            val body = response.body
            if (body == null) {
                toast("Не удалось начать загрузку: нет данных")
                onDone?.let { main.post(it) }
                return
            }
            val headers = response.headers.mapKeys { it.key.lowercase() }
            val headerMime = headers.mimeType()
            val name = fileName(headers["content-disposition"], response.uri, headerMime)
            val mime = if (headerMime.isBlank() || headerMime == "application/octet-stream") {
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                    ?: "application/octet-stream"
            } else headerMime
            val plan = transferPlan(response.statusCode, headers, 0, -1, null)
            val host = plainHost(response.uri)
            val p = PendingDownload(body, name, mime, plan.total, host, onDone, isPrivate, response.uri,
                plan.validator, referrer, plan.bodyBytes)
            main.post {
                if (pending.size >= MAX_PENDING) {
                    closeAsync(p.body)
                    toast("Слишком много ожидающих загрузок")
                    p.onDone?.let { it() }
                    return@post
                }
                if (isPrivate) privateDownloadsVisible = true
                pending.add(p)
                if ((context.applicationContext as? HripsApp)?.store?.askBeforeDownload == false) accept(p, name)
            }
        } catch (e: Exception) {
            closeAsync(response.body)
            AppLog.w(TAG, "download failed to start", e)
            toast(START_FAILED)
            onDone?.let { main.post(it) }
        }
    }

    fun accept(p: PendingDownload, name: String) = whenRestored {
        if (!pending.remove(p)) return@whenRestored
        val safeName = sanitizeFilename(name, p.mime)
        val item = DownloadItem(nextId.getAndIncrement(), safeName, p.mime)
        item.onDone = p.onDone
        try {
            item.total = p.total
            item.firstLength = p.bodyBytes
            item.isPrivate = p.isPrivate
            item.url = p.url?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            item.referrer = p.referrer
            item.validator = p.validator
            item.partial = newPartial(item)
            items.add(0, item)
            askNotificationPermissionOnce()
            item.input = p.body
            startWorker(item, p.body)
            persist()
        } catch (e: Exception) {
            AppLog.w(TAG, "download failed to start", e)
            toast(START_FAILED)
            closeAsync(p.body)
            item.task = null
            item.input = null
            item.status = DlStatus.FAILED
            item.error = e.message ?: e.javaClass.simpleName
            item.finishedAt = System.currentTimeMillis()
            notifyFinished(item)
            deliverDone(item)
        }
    }

    fun saveStream(name: String, mime: String, isPrivate: Boolean = false, open: () -> InputStream) {
        val safeMime = mime.trim().lowercase(Locale.ROOT).takeIf { it.contains('/') } ?: "application/octet-stream"
        val safeName = sanitizeFilename(name, safeMime)
        main.post {
            whenRestored {
                val item = DownloadItem(nextId.getAndIncrement(), safeName, safeMime)
                item.isPrivate = isPrivate
                item.opener = open
                item.partial = newPartial(item)
                items.add(0, item)
                startWorker(item, null)
            }
        }
    }

    fun decline(p: PendingDownload) {
        if (!pending.remove(p)) return
        closeAsync(p.body)
        p.onDone?.let { main.post(it) }
    }

    private fun newPartial(item: DownloadItem) = File(partialDir, "${item.id}.part")

    /** Future.cancel до запуска не выполнял finally и оставлял running=true навсегда. */
    private fun interruptTransfer(item: DownloadItem) {
        item.fetching?.cancel(false)
        closeAsync(item.input)
        val task = item.task ?: return
        if (io.remove(task)) {
            item.task = null
            item.input = null
            item.running.set(false)
            deliverDone(item)
        }
    }

    fun pause(item: DownloadItem) {
        if (!isActive(item) || !item.canPause) return
        item.paused = true
        item.resumePending = false
        main.removeCallbacksAndMessages(item)
        item.status = DlStatus.PAUSED
        item.speed = 0L
        item.waitReason = null
        interruptTransfer(item)
        persist()
    }

    fun pauseAll() {
        items.filter { isActive(it) && it.canPause }.forEach { pause(it) }
    }

    fun resume(item: DownloadItem) {
        val st = item.status
        if (st != DlStatus.PAUSED && st != DlStatus.WAITING && st != DlStatus.FAILED && st != DlStatus.CANCELLED) return
        if (item.url == null) return
        if (item.running.get()) {
            // Дождаться закрытия старого дескриптора. Не снимать флаг остановки преждевременно.
            item.resumePending = true
            return
        }
        main.removeCallbacksAndMessages(item)
        if (item.partial == null) item.partial = newPartial(item)
        if (st == DlStatus.CANCELLED) {
            item.validator = null
            item.done = 0L
            item.restart = true
        }
        item.cancelled = false
        item.paused = false
        item.error = null
        item.waitReason = null
        item.waitingForNet = false
        item.failures = 0
        item.finishedAt = 0L
        item.disk = item.done
        item.lastProgressMark = item.done
        item.status = DlStatus.QUEUED
        askNotificationPermissionOnce()
        startWorker(item, null)
        persist()
    }

    fun resumeAll() {
        items.filter { it.status == DlStatus.PAUSED || it.status == DlStatus.WAITING }.forEach { resume(it) }
    }

    fun cancel(item: DownloadItem) {
        if (!isOngoing(item)) return
        item.cancelled = true
        item.opener = null
        item.paused = false
        item.resumePending = false
        main.removeCallbacksAndMessages(item)
        interruptTransfer(item)
        item.status = DlStatus.CANCELLED
        item.speed = 0L
        item.waitReason = null
        item.finishedAt = System.currentTimeMillis()
        if (!item.running.get()) item.partial?.let { deleteQuiet(it) }
        deliverDone(item)
        persist()
    }

    internal fun cancelAll() {
        items.filter(::isOngoing).forEach { cancel(it) }
    }

    internal fun pauseFromServiceTimeout() {
        main.post {
            val active = items.filter(::isActive)
            if (active.isEmpty()) return@post
            active.forEach { if (it.canPause) pause(it) else cancel(it) }
            Notices.show("Система остановила загрузки в фоне. Продолжите их в списке загрузок")
        }
    }

    fun remove(item: DownloadItem, deleteFile: Boolean) {
        if (isOngoing(item)) cancel(item)
        item.partial?.let { if (!item.running.get()) deleteQuiet(it) }
        if (deleteFile) item.uri?.let { uri -> closer.execute { delete(uri) } }
        items.remove(item)
        persist()
    }

    fun clearPrivate() {
        privateDownloadsVisible = false
        items.filter { it.isPrivate && !isActive(it) }.forEach { remove(it, false) }
    }

    fun clearFinished() = whenRestored {
        items.filter { !isOngoing(it) }.forEach { remove(it, false) }
    }

    private class PermanentFailure(message: String) : IOException(message)
    private class Remote(val stream: InputStream, val plan: TransferPlan)

    private fun startWorker(item: DownloadItem, first: InputStream?) {
        if (item.cancelled) {
            closeAsync(first)
            return
        }
        if (!item.running.compareAndSet(false, true)) {
            item.resumePending = true
            return
        }
        item.paused = false
        item.resumePending = false
        item.lastReadAt = SystemClock.elapsedRealtime()
        try {
            val task = Runnable { worker(item, first) }
            item.task = task
            io.execute(task)
        } catch (e: RejectedExecutionException) {
            item.running.set(false)
            item.task = null
            closeAsync(first)
            deliverDone(item)
            item.input = null
            if (item.url == null) {
                failItem(item, "Слишком много загрузок сразу. Повторите чуть позже", keepPartial = false)
                return
            }
            item.paused = true
            item.status = DlStatus.PAUSED
            toast("Слишком много загрузок сразу. Продолжите эту чуть позже")
            persist()
            return
        }
        if (serviceChanged == null) startService() else serviceChanged?.invoke()
    }

    private fun worker(item: DownloadItem, first: InputStream?) {
        var stream: InputStream? = first
        try {
            if (item.stopped) return
            ui {
                if (!item.stopped && (item.status == DlStatus.QUEUED || item.status == DlStatus.WAITING)) {
                    item.status = DlStatus.RUNNING
                    item.waitReason = null
                    item.error = null
                    serviceChanged?.invoke()
                    ensureWatchdog()
                }
            }
            val partial = item.partial ?: throw PermanentFailure("Нет места для временного файла")
            if (item.restart) {
                if (partial.exists() && !partial.delete()) throw PermanentFailure("Не удалось сбросить загрузку")
                item.restart = false
            }
            var plan = TransferPlan(0, item.firstLength, item.total, item.validator)
            if (stream == null) {
                val opener = item.opener
                if (opener != null) {
                    stream = opener()
                } else {
                    val have = partial.length()
                    if (have > 0 && have == item.total) {
                        // Файл целиком получен, но в прошлый раз провайдер не смог его сохранить.
                        item.disk = have
                        finish(item, partial)
                        return
                    }
                    val remote = openRemote(item, have)
                    stream = remote.stream
                    plan = remote.plan
                }
            }
            if (item.stopped) return
            val input: InputStream = stream
            item.input = input
            item.lastReadAt = SystemClock.elapsedRealtime()
            if (plan.total < 0 || item.url == null || (plan.validator == null && plan.bodyBytes == plan.total)) {
                // Непродолжаемые потоки можно сразу писать в закрытый IS_PENDING: без .part и полной второй копии.
                if (plan.total > 0 && plan.total != plan.bodyBytes) throw InvalidRange()
                val uri = writeOutput(item) { output -> pump(item, input, output, plan) }
                complete(item, uri, partial)
                return
            }
            if (plan.offset > 0 && partial.length() != plan.offset) throw InvalidRange()
            FileOutputStream(partial, plan.offset > 0).use { output -> pump(item, input, output, plan) }
            if (item.stopped) return
            if (item.disk < plan.total) {
                // Правильный 206 ограниченного размера — продолжение сразу, а не ошибка с задержкой.
                if (plan.validator == null) throw PermanentFailure("Сервер не позволяет продолжить этот файл")
                item.resumePending = true
                ui { if (!item.cancelled && !item.paused) item.status = DlStatus.QUEUED }
            } else finish(item, partial)
        } catch (e: PermanentFailure) {
            val msg = e.message ?: "Ошибка"
            ui { if (!item.stopped) failItem(item, msg, keepPartial = item.url != null) }
        } catch (e: Exception) {
            if (!item.stopped) onInterrupted(item, e)
        } finally {
            runCatching { stream?.close() }
            item.input = null
            item.fetching = null
            if (item.cancelled || item.url == null) item.partial?.let(::deleteQuiet)
            deliverDone(item)
            ui {
                // Все переходы выполняются последовательно с pause/resume на главном потоке.
                item.task = null
                item.publishing = false
                item.running.set(false)
                if (item.paused) item.done = item.disk
                if (item.resumePending && item in items) {
                    item.resumePending = false
                    if (item.status == DlStatus.QUEUED) startWorker(item, null) else resume(item)
                }
            }
        }
    }

    private fun checkTransfer(item: DownloadItem) {
        if (item.stopped) throw IOException("Загрузка остановлена")
    }

    private fun pump(item: DownloadItem, source: InputStream, out: OutputStream, plan: TransferPlan) {
        item.disk = plan.offset
        item.validator = plan.validator
        ui {
            if (!item.stopped) {
                item.total = plan.total
                item.done = plan.offset
                item.speed = 0L
                persist()
            }
        }
        val meter = TransferMeter(plan.offset, System.nanoTime())
        val report: (Long, Long) -> Unit = { done, speed ->
            ui { if (!item.stopped && item.status == DlStatus.RUNNING) { item.done = done; item.speed = speed } }
        }
        // Gecko может отдавать сеть блоками по несколько КБ. Склеиваем мелкие записи до обращения к ФС.
        val buffered = BufferedOutputStream(out, BUFFER_SIZE)
        try {
            pumpDownload(source, buffered, ByteArray(BUFFER_SIZE), plan.bodyBytes, { checkTransfer(item) }) { received ->
                item.lastReadAt = SystemClock.elapsedRealtime()
                item.disk = plan.offset + received
                meter.update(received, System.nanoTime(), report)
            }
        } finally {
            if (!item.cancelled) buffered.flush() // в том числе сохранить хвост при паузе
        }
        report(item.disk, 0)
    }

    private fun openRemote(item: DownloadItem, have: Long): Remote {
        val url = item.url ?: throw PermanentFailure("Нет адреса, чтобы продолжить загрузку")
        // Без валидатора старый и новый файл одинаковой длины могут быть разными.
        var from = if (item.validator != null && (item.total < 0 || have < item.total)) have else 0L
        while (true) {
            checkTransfer(item)
            val resp = fetchBlocking(item, url, from) ?: throw IOException("Нет ответа от сервера")
            val code = resp.statusCode
            val h = resp.headers.mapKeys { it.key.lowercase(Locale.ROOT) }
            try {
                if (code == 416 && from > 0) throw InvalidRange()
                if (code in 400..499 && code != 408 && code != 429) {
                    throw PermanentFailure(when (code) {
                        401, 403 -> "Доступ закрыт (код $code). Ссылка могла устареть, скачайте файл заново"
                        404, 410 -> "Файл больше не доступен на сервере (код $code)"
                        else -> "Сервер ответил: $code"
                    })
                }
                if (code !in 200..299) throw IOException("Сервер ответил: $code")
                if (h.mimeType() == "text/html" && !item.mime.startsWith("text/")) {
                    throw PermanentFailure("Сервер вместо файла вернул страницу. Скачайте файл заново со страницы")
                }
                val plan = transferPlan(code, h, from, item.total, item.validator.takeIf { from > 0 })
                if (have > 0 && plan.offset == 0L) {
                    ui { if (!item.stopped) Notices.show("Сервер не подтвердил докачку. Загрузка начата заново") }
                }
                return Remote(resp.body ?: throw IOException("Пустой ответ сервера"), plan)
            } catch (e: Exception) {
                runCatching { resp.body?.close() }
                if (e !is InvalidRange || from == 0L) throw e
                // Не уничтожать сохранённую часть до ответа на новый запрос.
                from = 0L
            }
        }
    }

    private fun fetchBlocking(item: DownloadItem, url: String, from: Long): WebResponse? {
        val result = CompletableFuture<WebResponse?>()
        item.fetching = result
        val app = context.applicationContext as HripsApp
        main.post {
            if (result.isDone || item.stopped) {
                result.cancel(false)
                return@post
            }
            try {
                app.browser.fetchRange(
                    url, item.referrer, item.isPrivate,
                    range = if (from > 0) "bytes=$from-" else null,
                    ifRange = if (from > 0) item.validator else null,
                ) { response -> if (!result.complete(response)) closeAsync(response?.body) }
            } catch (_: Exception) {
                result.complete(null)
            }
        }
        return try {
            result.get(FETCH_TIMEOUT_S, TimeUnit.SECONDS)
        } catch (e: Exception) {
            if (!result.cancel(false) && !result.isCompletedExceptionally) closeAsync(result.getNow(null)?.body)
            throw e
        } finally {
            item.fetching = null
        }
    }

    private fun finish(item: DownloadItem, partial: File) {
        item.publishing = true
        if (item.stopped) return
        ui { if (!item.stopped) { item.saving = true; item.speed = 0L; serviceChanged?.invoke() } }
        val uri = try {
            writeOutput(item) { output -> copyPartial(item, partial, output) }
        } catch (e: Exception) {
            if (item.stopped) return
            AppLog.w(TAG, "save failed", e)
            val msg = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            ui { if (!item.stopped) failItem(item, msg, keepPartial = true) }
            return
        }
        complete(item, uri, partial)
    }

    private fun complete(item: DownloadItem, uri: Uri, partial: File) {
        deleteQuiet(partial)
        ui {
            if (item.stopped || item !in items) {
                closer.execute { delete(uri) }
                return@ui
            }
            item.saving = false
            item.uri = uri
            item.done = item.disk
            if (item.total <= 0) item.total = item.disk
            item.status = DlStatus.DONE
            item.speed = 0L
            item.waitReason = null
            item.opener = null
            item.finishedAt = System.currentTimeMillis()
            Notices.show(
                if (item.isPrivate) "Приватная загрузка завершена" else "Загружено: ${item.name}",
                "Открыть",
            ) { open(item) }
            notifyFinished(item)
            if (item.isPrivate && !privateDownloadsVisible) items.remove(item)
            persist()
        }
    }

    private fun copyPartial(item: DownloadItem, partial: File, output: OutputStream) {
        FileInputStream(partial).use { input ->
            val src = input.channel
            val size = src.size()
            if (size != item.disk) throw IOException("Неполный временный файл")
            var pos = 0L
            if (output is FileOutputStream) {
                val dst = output.channel
                while (pos < size) {
                    checkTransfer(item)
                    val n = src.transferTo(pos, minOf(COPY_CHUNK, size - pos), dst)
                    if (n <= 0L) break
                    pos += n
                }
                if (pos == size) return
                src.position(pos)
            }
            pumpDownload(input, output, ByteArray(BUFFER_SIZE), size - pos, { checkTransfer(item) }) { }
        }
    }

    private fun onInterrupted(item: DownloadItem, e: Exception) {
        AppLog.w(TAG, "interrupted: #${item.id}", e)
        val msg = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        val have = item.partial?.takeIf { it.exists() }?.length() ?: 0L
        val online = isOnline(item)
        ui {
            if (item.cancelled || item.paused || item.resumePending) return@ui
            item.speed = 0L
            item.done = if (item.validator == null) 0L else have
            if (item.url == null) {
                failItem(item, msg, keepPartial = false)
                return@ui
            }
            if (have > item.lastProgressMark && item.validator != null) {
                item.lastProgressMark = have
                item.failures = 0
            } else if (online) item.failures++
            if (item.failures > MAX_FAILURES) {
                failItem(item, msg, keepPartial = true)
                return@ui
            }
            item.status = DlStatus.WAITING
            scheduleRetry(item)
            persist()
        }
    }

    private fun failItem(item: DownloadItem, msg: String, keepPartial: Boolean) {
        item.opener = null
        item.error = msg
        item.status = DlStatus.FAILED
        item.speed = 0L
        item.saving = false
        item.waitReason = null
        item.finishedAt = System.currentTimeMillis()
        if (!keepPartial && !item.running.get()) item.partial?.let { deleteQuiet(it) }
        notifyFinished(item)
        if (item.isPrivate && !privateDownloadsVisible) items.remove(item)
        persist()
    }

    private fun scheduleRetry(item: DownloadItem) {
        main.removeCallbacksAndMessages(item)
        if (!isOnline(item)) {
            item.waitingForNet = true
            item.waitReason = "Ожидание сети"
            if (!watchingNetwork) {
                main.postAtTime({ if (item.waitingForNet && item.status == DlStatus.WAITING) scheduleRetry(item) },
                    item, SystemClock.uptimeMillis() + 60_000L)
            }
            return
        }
        item.waitingForNet = false
        val delay = (1_000L shl item.failures.coerceIn(0, 5)).coerceAtMost(30_000L)
        item.waitReason = "Повторная попытка…"
        main.postAtTime(
            Runnable {
                if (item.status == DlStatus.WAITING && !item.cancelled && !item.paused) startWorker(item, null)
            },
            item,
            SystemClock.uptimeMillis() + delay,
        )
    }

    private fun isOnline(item: DownloadItem): Boolean {
        // Локальные серверы на том же устройстве доступны и в авиарежиме.
        when (item.url?.toUri()?.host?.lowercase(Locale.ROOT)) {
            "localhost", "127.0.0.1", "[::1]", "::1" -> return true
        }
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun watchNetwork() {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return
        try {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    main.post { resumeWaitingForNet() }
                }

                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) main.post { resumeWaitingForNet() }
                }
            })
            watchingNetwork = true
        } catch (e: Exception) {
            AppLog.w(TAG, "network callback not registered", e)
        }
    }

    private fun resumeWaitingForNet() {
        for (item in items.toList()) {
            if (item.status == DlStatus.WAITING && item.waitingForNet && !item.cancelled && !item.paused) {
                main.removeCallbacksAndMessages(item)
                item.waitingForNet = false
                item.waitReason = "Повторная попытка…"
                startWorker(item, null)
            }
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            // Следующая проверка — не раньше возможного зависания самого старого чтения.
            var nextCheck = STALL_MS
            var any = false
            for (item in items.toList()) {
                if (item.status != DlStatus.RUNNING || !item.running.get() || item.publishing) continue
                any = true
                val s = item.input ?: continue
                val last = item.lastReadAt
                if (last <= 0L) continue
                val remaining = STALL_MS - (now - last)
                if (remaining <= 0L) {
                    item.lastReadAt = now
                    closeAsync(s)
                } else nextCheck = minOf(nextCheck, remaining)
            }
            if (any) main.postDelayed(this, nextCheck.coerceAtLeast(1_000L)) else watchdogOn = false
        }
    }

    private fun ensureWatchdog() {
        if (watchdogOn) return
        watchdogOn = true
        main.postDelayed(watchdog, STALL_MS)
    }

    private fun persist() {
        serviceChanged?.invoke()
        if (persistQueued) return
        persistQueued = true
        main.postDelayed({
            persistQueued = false
            writeState()
        }, 800)
    }

    private fun writeState() {
        val snapshot = items.asSequence().filterNot { it.isPrivate || it.status == DlStatus.CANCELLED }
            .take(MAX_SAVED).map { SavedDownload(it) }.toList()
        val seq = writeSeq.incrementAndGet()
        val save = {
            try {
                val arr = JSONArray()
                snapshot.forEach { arr.put(it.toJson()) }
                writeStateFile(arr.toString(), seq)
            } catch (e: Exception) {
                AppLog.w(TAG, "state not saved", e)
            }
        }
        if (!AppExecutors.tryExecute(save)) closer.execute(save)
    }

    private fun writeStateFile(text: String, seq: Int) {
        synchronized(stateLock) {
            if (seq < writtenSeq) return
            try {
                val tmp = File(stateFile.parentFile, "downloads.json.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(stateFile)) {
                    stateFile.delete()
                    tmp.renameTo(stateFile)
                }
                writtenSeq = seq
            } catch (e: Exception) {
                AppLog.w(TAG, "state not saved", e)
            }
        }
    }

    private fun readSaved(): List<DownloadItem> {
        val saved = ArrayList<DownloadItem>()
        val seen = HashSet<Int>()
        val keep = HashSet<String>()
        var maxId = nextId.get() - 1
        try {
            if (stateFile.exists()) {
                val arr = JSONArray(stateFile.readText())
                for (i in 0 until arr.length()) {
                    try {
                        val o = arr.getJSONObject(i)
                        val id = o.getInt("id")
                        if (id !in 1000 until Int.MAX_VALUE || !seen.add(id)) continue
                        val item = DownloadItem(id, o.getString("name"), o.getString("mime"))
                        item.total = o.optLong("total", -1L)
                        item.url = o.optString("url").ifEmpty { null }
                        item.referrer = o.optString("referrer").ifEmpty { null }
                        item.validator = o.optString("validator").ifEmpty { null }
                        item.uri = o.optString("uri").ifEmpty { null }?.let { it.toUri() }
                        item.error = o.optString("error").ifEmpty { null }
                        item.startedAt = o.optLong("startedAt", System.currentTimeMillis())
                        item.finishedAt = o.optLong("finishedAt", 0L)
                        val part = File(partialDir, "$id.part")
                        when (DlStatus.valueOf(o.getString("status"))) {
                            DlStatus.DONE -> {
                                item.status = DlStatus.DONE
                                item.done = o.optLong("done", 0L)
                            }
                            DlStatus.FAILED -> {
                                item.status = DlStatus.FAILED
                                if (item.url != null) {
                                    item.partial = part
                                    item.done = if (part.exists()) part.length() else 0L
                                    keep.add(part.name)
                                }
                            }
                            DlStatus.PAUSED, DlStatus.QUEUED, DlStatus.RUNNING, DlStatus.WAITING -> {
                                if (item.url == null) continue
                                val wasPaused = o.getString("status") == DlStatus.PAUSED.name
                                item.partial = part
                                item.done = if (part.exists()) part.length() else 0L
                                item.disk = item.done
                                item.lastProgressMark = item.done
                                keep.add(part.name)
                                if (wasPaused) {
                                    item.paused = true
                                    item.status = DlStatus.PAUSED
                                } else {
                                    item.status = DlStatus.WAITING
                                    item.waitReason = "Продолжится автоматически"
                                }
                            }
                            DlStatus.CANCELLED -> continue
                        }
                        if (id > maxId) maxId = id
                        saved.add(item)
                    } catch (e: Exception) {
                        AppLog.w(TAG, "skipped broken saved item #$i", e)
                    }
                }
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "state not restored", e)
        }
        nextId.set(maxId + 1)
        runCatching { partialDir.listFiles()?.forEach { if (it.name !in keep) it.delete() } }
        return saved
    }

    fun openPageIntent(): PendingIntent = PendingIntent.getActivity(
        context, REQUEST_OPEN_PAGE,
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN_PAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun askNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        if (prefs.getBoolean("notif_asked", false)) return
        prefs.edit { putBoolean("notif_asked", true) }
        requestNotifications?.let { launch -> main.post { launch() } }
    }

    private fun startService() {
        try {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        } catch (e: Exception) {
            AppLog.w("Downloads", "не удалось запустить службу загрузок", e)
        }
    }

    private fun ui(block: () -> Unit) = MainThread.run(block)

    private fun closeAsync(stream: InputStream?) {
        if (stream == null) return
        closer.execute { runCatching { stream.close() } }
    }

    private fun deliverDone(item: DownloadItem) {
        val callback = item.onDone ?: return
        if (item.doneDelivered.compareAndSet(false, true)) {
            item.onDone = null // не удерживать закрытый Tab / GeckoSession в истории загрузок
            main.post(callback)
        }
    }

    private fun notifyFinished(item: DownloadItem) {
        if (item.status == DlStatus.CANCELLED) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val ok = item.status == DlStatus.DONE
        val title = if (item.isPrivate) "Приватная загрузка" else item.name
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(if (ok) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
            .setContentTitle(title)
            .setContentText(if (ok) "Загрузка завершена" else "Ошибка загрузки")
            .setContentIntent(openPageIntent())
            .setAutoCancel(true)
            .build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(item.id, n) }
    }

    private fun createInChosenFolder(item: DownloadItem): Uri? {
        val tree = prefs.getString("dl_tree", null)?.let(Uri::parse) ?: return null
        return try {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            DocumentsContract.createDocument(
                context.contentResolver, parent, item.mime.ifBlank { "application/octet-stream" }, item.name,
            )
        } catch (e: Exception) {
            AppLog.w(TAG, "chosen folder unavailable", e)
            null
        }
    }

    private fun createPending(item: DownloadItem): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, item.name)
            put(MediaStore.Downloads.MIME_TYPE, item.mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
            put(MediaStore.Downloads.DATE_EXPIRES, System.currentTimeMillis() / 1000L + PENDING_EXPIRY_SECONDS)
        }
        return context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("Система не создала файл в Загрузках")
    }

    /** Провайдер может создать документ, а затем не открыть или не закрыть его — убрать и этот файл. */
    private fun writeOutput(item: DownloadItem, write: (OutputStream) -> Unit): Uri {
        var uri = createInChosenFolder(item) ?: createPending(item)
        while (true) {
            var opened = false
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    opened = true
                    write(out)
                } ?: throw IOException("Не удалось открыть файл для записи")
                checkTransfer(item)
                markFinished(uri)
                return uri
            } catch (e: Throwable) {
                delete(uri)
                if (opened || item.stopped || uri.authority == MediaStore.AUTHORITY || e !is Exception) throw e
                uri = createPending(item)
            }
        }
    }

    private fun markFinished(uri: Uri) {
        if (uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY) {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
                putNull(MediaStore.Downloads.DATE_EXPIRES)
            }
            val updated = context.contentResolver.update(uri, v, null, null)
            if (updated != 1) error("Не удалось завершить файл в Загрузках")
        }
    }

    private fun delete(uri: Uri) {
        runCatching {
            if (uri.scheme == "content" && uri.authority != MediaStore.AUTHORITY) {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            } else if (uri.scheme == "content") context.contentResolver.delete(uri, null, null)
            else uri.path?.let { File(it).delete() }
        }
    }

    private fun deleteQuiet(f: File) {
        runCatching { f.delete() }
    }

    private fun shareUri(uri: Uri): Uri = if (uri.scheme == "file") {
        FileProvider.getUriForFile(
            context, context.packageName + ".files", File(requireNotNull(uri.path))
        )
    } else uri

    fun share(item: DownloadItem) {
        val uri = item.uri ?: return
        val safeUri = runCatching { shareUri(uri) }.getOrElse {
            toast("Не удалось подготовить файл для передачи")
            return
        }
        val send = Intent(Intent.ACTION_SEND)
            .setType(item.mime)
            .putExtra(Intent.EXTRA_STREAM, safeUri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            toast("Нет приложения, чтобы поделиться файлом")
        }
    }

    fun open(item: DownloadItem) {
        val uri = item.uri ?: return
        val safeUri = runCatching { shareUri(uri) }.getOrElse {
            toast("Файл сохранён, но его не удалось открыть")
            return
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(safeUri, item.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            try {
                context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e2: ActivityNotFoundException) {
                toast("Файл сохранён в папке «Загрузки»")
            }
        }
    }

    private fun fileName(disposition: String?, uri: String, mime: String?): String {
        val fromHeader = disposition?.let { d ->
            CONTENT_DISPOSITION_FILENAME_EXT.find(d)
                ?.let { runCatching { Uri.decode(it.groupValues[1].trim()) }.getOrNull() }
                ?: CONTENT_DISPOSITION_FILENAME.find(d)?.groupValues?.get(1)?.trim()
        }
        val raw = listOf(fromHeader, uri.toUri().lastPathSegment).firstOrNull { !it.isNullOrBlank() } ?: "download"
        return sanitizeFilename(raw, mime)
    }

    private fun sanitizeFilename(raw: String, mime: String?): String {
        val ext = if (raw.contains('.') || mime.isNullOrBlank()) null
        else MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
        return sanitizeFileName(raw, ext)
    }

    companion object {
        const val CHANNEL = "downloads"
        const val ACTION_OPEN_PAGE = "com.hrips.browser.OPEN_DOWNLOADS"
        private const val REQUEST_OPEN_PAGE = 7
        private const val BUFFER_SIZE = 256 * 1024
        private const val COPY_CHUNK = 8L * 1024 * 1024
        private const val PENDING_EXPIRY_SECONDS = 24L * 60L * 60L
        private const val MAX_PENDING = 16
        private const val MAX_SAVED = 200
        private const val MAX_FAILURES = 8
        private const val STALL_MS = 30_000L
        private const val FETCH_TIMEOUT_S = 45L
    }
}
