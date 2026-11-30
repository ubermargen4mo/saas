package com.hrips.browser

import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

object ThemeColor {
    private const val NATIVE_APP = "hripsThemeColor"
    private const val EXTENSION_ID = "themecolor@hrips.app"

    private class Binding(val onColor: (String, Color?, Color?) -> Unit)

    private val sessions = java.util.WeakHashMap<GeckoSession, Binding>()
    private var extension: WebExtension? = null

    fun install(runtime: GeckoRuntime) {
        val controller = runtime.webExtensionController
        controller.ensureBuiltIn("resource://android/assets/themecolor/", EXTENSION_ID).accept(
            { ext ->
                if (ext == null) return@accept
                if (ext.metaData.allowedInPrivateBrowsing) {
                    MainThread.handler.post { ready(ext) }
                } else {
                    controller.setAllowedInPrivateBrowsing(ext, true).accept(
                        { updated -> MainThread.handler.post { ready(updated ?: ext) } },
                        { MainThread.handler.post { ready(ext) } },
                    )
                }
            },
            { AppLog.i("ThemeColor") { "расширение не загрузилось" } },
        )
    }

    private fun ready(ext: WebExtension) {
        extension = ext
        sessions.entries.toList().forEach { (s, b) -> attach(s, b, ext) }
    }

    fun register(session: GeckoSession, onColor: (String, Color?, Color?) -> Unit) {
        val binding = Binding(onColor)
        sessions[session] = binding
        extension?.let { attach(session, binding, it) }
    }

    fun forget(session: GeckoSession) {
        sessions.remove(session)
    }

    private fun parseColor(hex: String): Color? = if (hex.length == 7 && hex[0] == '#') {
        runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull()
    } else null

    private fun attach(session: GeckoSession, binding: Binding, ext: WebExtension) {
        runCatching {
            session.webExtensionController.setMessageDelegate(
                ext,
                object : WebExtension.MessageDelegate {
                    override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
                        val payload = message as? JSONObject ?: return null
                        val page = payload.optString("url")
                        val top = parseColor(payload.optString("color"))
                        val bottom = parseColor(payload.optString("bottom")) ?: top
                        MainThread.handler.post {
                            if (sessions[session] === binding) binding.onColor(page, top, bottom)
                        }
                        return null
                    }
                },
                NATIVE_APP,
            )
        }
    }
}
