package com.hrips.browser

import androidx.core.graphics.toColorInt
import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension

object ThemeColor {
    private const val NATIVE_APP = "hripsThemeColor"
    private const val EXTENSION_ID = "themecolor@hrips.app"

    private class Binding(val tabId: String, val onColor: (top: Color?, bottom: Color?) -> Unit) {
        var port: WebExtension.Port? = null
        /** CSS px of the page the bottom bar covers, and whether it is glass. Sent on connect and on change. */
        var inset = 0f
        var glass = false

        fun send() {
            val p = port ?: return
            runCatching { p.postMessage(JSONObject().put("inset", inset.toDouble()).put("glass", glass)) }
        }
    }

    /** Tells the page how much of its bottom the browser bar covers, so its own bars and inputs can rise above it. */
    fun setInset(session: GeckoSession?, cssPx: Float, glass: Boolean) {
        val b = sessions[session ?: return] ?: return
        if (b.inset == cssPx && b.glass == glass) return
        b.inset = cssPx
        b.glass = glass
        b.send()
    }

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

    fun register(session: GeckoSession, tabId: String, onColor: (top: Color?, bottom: Color?) -> Unit) {
        val binding = Binding(tabId, onColor)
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
                    override fun onConnect(port: WebExtension.Port) {
                        port.setDelegate(object : WebExtension.PortDelegate {
                            override fun onPortMessage(message: Any, port: WebExtension.Port) {}
                            override fun onDisconnect(port: WebExtension.Port) {
                                MainThread.handler.post { if (binding.port === port) binding.port = null }
                            }
                        })
                        MainThread.handler.post {
                            binding.port = port
                            binding.send()
                        }
                    }

                    override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
                        val json = message as? JSONObject
                        val color = parse(json?.optString("color").orEmpty())
                        val bottom = parse(json?.optString("bottom").orEmpty())
                        MainThread.handler.post { binding.onColor(color, bottom) }
                        return null
                    }
                },
                NATIVE_APP,
            )
        }
    }

    private fun parse(hex: String): Color? = if (hex.length == 7 && hex[0] == '#') {
        runCatching { Color(hex.toColorInt()) }.getOrNull()
    } else null
}
