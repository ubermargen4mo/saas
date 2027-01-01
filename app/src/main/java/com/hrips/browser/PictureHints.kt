package com.hrips.browser

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

/** Session-bound metadata only, without the tablet-only theme observer. */
internal object PictureHints {
    private const val NATIVE_APP = "hripsPicture"
    private const val EXTENSION_ID = "picture@hrips.app"

    private class Binding(val tabId: String) {
        val image = MutableStateFlow<PictureHint?>(null)

        fun offer(msg: JSONObject) {
            val arr = msg.optJSONArray("options") ?: return
            val hint = PictureHint(
                msg.optString("page"), msg.optString("current"), msg.optString("src"),
                maxOf(msg.optInt("width"), msg.optInt("height")).coerceAtLeast(0),
                List(minOf(arr.length(), 8)) { arr.optString(it) }, SystemClock.elapsedRealtime(),
                msg.optString("link"), msg.optString("data").takeIf { it.isNotEmpty() && it.length < InlinePicture.MAX_CHARS },
            )
            image.value = hint
            MainThread.handler.postDelayed({ image.compareAndSet(hint, null) }, PictureHint.TTL)
        }
    }

    suspend fun take(session: GeckoSession, tabId: String, page: String, image: String, loading: Boolean, wait: Long = if (loading) 1_000L else 650L): PictureHint? {
        val binding = sessions[session]?.takeIf { it.tabId == tabId } ?: return null
        // Gecko and the WebExtension deliver independently. The menu need not wait to open.
        // A pointer-down hint may precede currentSrc / the player's artwork on a loading page.
        // Wait for one richer event there only. Never wait for page completion or poll the DOM.
        var fallback: PictureHint? = null
        val hint = withTimeoutOrNull(wait) {
            binding.image.first { next ->
                if (next?.matches(page, image, SystemClock.elapsedRealtime()) != true) return@first false
                fallback = next
                !loading || next.options.isNotEmpty()
            }
        } ?: fallback
        if (hint != null) binding.image.compareAndSet(hint, null)
        return hint
    }

    /**
     * A hold on a link that covers an image (search grids, galleries): Gecko reports only the link, while the
     * page script finds the picture under the finger. Waits briefly for that hint, matched by page and link.
     */
    suspend fun underLink(session: GeckoSession, tabId: String, page: String, link: String): PictureHint? {
        val binding = sessions[session]?.takeIf { it.tabId == tabId } ?: return null
        val hint = withTimeoutOrNull(350L) {
            binding.image.first { next ->
                next != null && next.fresh(page, SystemClock.elapsedRealtime()) && next.link.isNotBlank() &&
                    next.link.substringBefore('#') == link.substringBefore('#')
            }
        }
        return hint
    }

    private val sessions = java.util.WeakHashMap<GeckoSession, Binding>()
    private var extension: WebExtension? = null

    fun install(runtime: GeckoRuntime) {
        runtime.webExtensionController.ensureBuiltIn("resource://android/assets/picture/", EXTENSION_ID).accept(
            { ext -> if (ext != null) MainThread.handler.post { ready(ext) } },
            { AppLog.i("PictureHints") { "Подсказки размеров недоступны" } },
        )
    }

    private fun ready(ext: WebExtension) {
        extension = ext
        sessions.entries.toList().forEach { (s, b) -> attach(s, b, ext) }
    }

    fun register(session: GeckoSession, tabId: String) {
        val binding = Binding(tabId)
        sessions[session] = binding
        extension?.let { attach(session, binding, it) }
    }

    fun forget(session: GeckoSession) {
        sessions.remove(session)
    }

    private fun attach(session: GeckoSession, binding: Binding, ext: WebExtension) {
        runCatching {
            session.webExtensionController.setMessageDelegate(
                ext,
                object : WebExtension.MessageDelegate {
                    override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
                        if (nativeApp != NATIVE_APP || message !is JSONObject) return null
                        if (message.optString("kind") == "picture" && sender.session === session && sender.isTopLevel) {
                            MainThread.run { if (sessions[session] === binding) binding.offer(message) }
                            return GeckoResult.fromValue(true)
                        }
                        return null
                    }
                },
                NATIVE_APP,
            )
        }
    }
}
