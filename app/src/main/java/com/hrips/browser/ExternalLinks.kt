package com.hrips.browser

import androidx.core.net.toUri
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class ExternalRequest(
    val uri: String,
    val intent: Intent,
    val fallback: String?,
    val appLabel: String? = null,
    val web: Boolean = false,
)

class ExternalLinks(private val context: Context, private val openInAppsMode: () -> Int = { MODE_ASK }) {
    var pending by mutableStateOf<ExternalRequest?>(null)
        private set

    // Страница, с которой уходят по ссылкам, одна на много нажатий: её приложение не ищем в системе каждый раз.
    private var fromUrlSeen: String? = null
    private var fromPackage: String? = null
    private var fromSeenAt = 0L

    private fun packageOf(url: String): String? {
        val now = SystemClock.elapsedRealtime()
        if (url != fromUrlSeen || now - fromSeenAt > FROM_TTL_MS) {
            fromPackage = PageActions.appFor(context, url, loadIcon = false)?.packageName
            fromUrlSeen = url
            fromSeenAt = now
        }
        return fromPackage
    }

    fun handle(uri: String, hasUserGesture: Boolean, fromUrl: String? = null): Boolean {
        val scheme = uri.toUri().scheme?.lowercase() ?: return false
        if (scheme == "http" || scheme == "https") return handleWeb(uri, hasUserGesture, fromUrl)
        if (scheme in WEB) return false
        if (!hasUserGesture) return true
        val intent = build(uri)
        if (intent == null) {
            Notices.show("Не удалось открыть ссылку")
            return true
        }
        if (scheme in DIRECT) {
            if (!start(intent)) Notices.show("Нет приложения для открытия ссылки")
        } else {
            pending = ExternalRequest(uri, intent, intent.getStringExtra("browser_fallback_url"))
        }
        return true
    }

    private fun handleWeb(uri: String, hasUserGesture: Boolean, fromUrl: String?): Boolean {
        if (!hasUserGesture || fromUrl.isNullOrBlank()) return false
        val mode = openInAppsMode()
        if (mode == MODE_NEVER) return false
        val target = uri.toUri()
        val host = target.host?.lowercase() ?: return false
        val fromHost = fromUrl.toUri().host?.lowercase()
        val app = PageActions.appFor(context, uri, loadIcon = false) ?: return false
        // Let an ordinary page link to a dedicated app route on the same site,
        // without intercepting every click on sites whose app claims the whole domain.
        if (fromHost != null && sameSite(host, fromHost) &&
            packageOf(fromUrl) == app.packageName) return false
        val intent = Intent(Intent.ACTION_VIEW, target).addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(app.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (mode == MODE_ALWAYS) return start(intent)
        pending = ExternalRequest(uri, intent, uri, appLabel = app.label, web = true)
        return true
    }

    private fun sameSite(a: String, b: String): Boolean {
        if (a == b || a.endsWith(".$b") || b.endsWith(".$a")) return true
        fun root(h: String) = h.split('.').takeLast(2).joinToString(".")
        return root(a) == root(b)
    }

    fun dismiss() {
        pending = null
    }

    fun open(req: ExternalRequest, onFail: (String) -> Unit) {
        pending = null
        if (start(req.intent)) return
        val fb = req.fallback?.takeIf(::isSafeFallback)
        if (fb != null) onFail(fb) else Notices.show("Приложение для этой ссылки не найдено")
    }

    private fun start(intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        AppLog.w(TAG, "Не удалось открыть внешнюю ссылку", e)
        false
    }

    private fun isSafeFallback(uri: String): Boolean = runCatching {
        val u = uri.trim().toUri()
        (u.scheme.equals("https", true) || u.scheme.equals("http", true)) && !u.host.isNullOrBlank()
    }.getOrDefault(false)

    private fun build(uri: String): Intent? = try {
        val i = if (uri.startsWith("intent:", ignoreCase = true)) {
            Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
        } else {
            Intent(Intent.ACTION_VIEW, uri.toUri())
        }
        i.addCategory(Intent.CATEGORY_BROWSABLE)
        i.component = null
        i.selector = null
        i.flags = Intent.FLAG_ACTIVITY_NEW_TASK
        if (i.scheme.equals("http", true) || i.scheme.equals("https", true)) {
            i.addFlags(Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER)
        }
        i
    } catch (e: Exception) {
        null
    }

    companion object {
        const val MODE_NEVER = 0
        const val MODE_ASK = 1
        const val MODE_ALWAYS = 2
        private const val TAG = "ExternalLinks"
        private const val FROM_TTL_MS = 60_000L

        private val WEB = setOf(
            "http", "https", "about", "data", "blob", "file", "javascript",
            "resource", "moz-extension", "view-source", "ws", "wss", "moz-icon",
        )

        private val DIRECT = setOf("tel", "mailto", "sms", "smsto", "geo")
    }
}
