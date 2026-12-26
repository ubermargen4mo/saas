package com.hrips.browser

import android.util.Log
import org.mozilla.geckoview.GeckoPreferenceController

object NetworkTuning {
    private const val TAG = "NetworkTuning"

    private val prefs: Map<String, Any> = mapOf(
        "network.http.http3.enable" to true,
        // Не устраивать дублирующий запрос в гонке с дисковым кэшем на мобильном устройстве.
        "network.http.rcwn.enabled" to false,
        "network.ssl_tokens_cache_enabled" to true,
        "network.early-hints.enabled" to true,
        "network.early-hints.preconnect.enabled" to true,
        // network.http.speculative-parallel-limit не трогаем: прежнее значение 3 было ниже, чем у движка, и задерживало
        // preconnect, которые просит сама страница.
        // Время жизни DNS и темп HTTP оставляем движку: сеть часто меняется (Wi-Fi ↔ LTE).
    )

    @androidx.annotation.OptIn(markerClass = [org.mozilla.geckoview.ExperimentalGeckoViewApi::class])
    fun apply() {
        val branch = GeckoPreferenceController.PREF_BRANCH_DEFAULT
        for ((pref, value) in prefs) {
            val result = when (value) {
                is Boolean -> GeckoPreferenceController.setGeckoPref(pref, value, branch)
                is Int -> GeckoPreferenceController.setGeckoPref(pref, value, branch)
                else -> continue
            }
            result.accept({ }, { e -> Log.w(TAG, "Не удалось выставить $pref", e) })
        }
    }
}
