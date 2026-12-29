package com.hrips.browser

import androidx.core.net.toUri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File
import java.util.WeakHashMap

class ExtPrompt(
    val extension: WebExtension,
    val kind: Kind,
    val permissions: List<String>,
    val origins: List<String>,
    val dataCollection: List<String>,
    val answer: (allow: Boolean, privateAllowed: Boolean) -> Unit,
) {
    enum class Kind { INSTALL, UPDATE, OPTIONAL }
}

class ExtPopup(val extension: WebExtension, val session: GeckoSession)

/** Откуда поставлено расширение разработчика: файл или папка. По этому адресу его можно перечитать. */
class ExtSource(val uri: String, val tree: Boolean)

/** Что расширениям разрешено делать с вкладками. */
interface ExtTabHost {
    fun close(session: GeckoSession): Boolean
    fun select(session: GeckoSession)
    fun setMuted(session: GeckoSession, muted: Boolean)
}

internal fun displayName(ext: WebExtension) = ext.metaData.name?.takeIf { it.isNotBlank() } ?: ext.id

class Extensions(private val runtime: GeckoRuntime, private val store: Store) {
    val installed = mutableStateListOf<WebExtension>()

    val actions = mutableStateMapOf<String, WebExtension.Action>()

    var prompt by mutableStateOf<ExtPrompt?>(null)
        private set
    var popup by mutableStateOf<ExtPopup?>(null)
        private set

    val installing = mutableStateListOf<String>()
    var error by mutableStateOf<String?>(null)

    var openTab: (url: String, active: Boolean, engineWillLoad: Boolean) -> GeckoSession? = { _, _, _ -> null }

    private val controller get() = runtime.webExtensionController
    private val main = MainThread.handler
    private var refreshGen = 0

    /** Расширение, об удалении которого спрашивает окно. */
    var removing by mutableStateOf<WebExtension?>(null)

    val usbDebug: Boolean get() = store.extUsbDebug

    var tabHost: ExtTabHost? = null

    /** Значок и счётчик у каждой вкладки свои, например число заблокированных запросов. */
    private val sessionActions = WeakHashMap<GeckoSession, SnapshotStateMap<String, WebExtension.Action>>()

    /** Идёт ручная проверка обновлений. */
    var updating by mutableStateOf(false)
        private set

    /** Перезагрузка расширения разработчика: на те же права второй раз не спрашиваем. */
    private val reloading = HashMap<String, Set<String>>()

    private var ready = false

    val developerMode: Boolean get() = store.extDeveloperMode

    /** Расширения, которые видит пользователь: служебные части браузера сюда не входят. */
    val visible: List<WebExtension> get() = installed.filter { !it.isBuiltIn || it.id == AdBlock.EXTENSION_ID }

    fun actionFor(id: String, session: GeckoSession?): WebExtension.Action? {
        val base = actions[id]
        val own = session?.let { sessionActions[it]?.get(id) } ?: return base
        return if (base == null) own else runCatching { own.withDefault(base) }.getOrDefault(base)
    }

    fun isPinned(id: String) = id in store.extPins

    fun togglePin(id: String) = store.toggleExtPin(id)

    fun sourceOf(id: String): ExtSource? = store.extSource(id)

    fun init() {
        controller.setPromptDelegate(object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<String>,
                origins: Array<String>,
                dataCollectionPermissions: Array<String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse>? {
                val result = GeckoResult<WebExtension.PermissionPromptResponse>()
                ask(extension, ExtPrompt.Kind.INSTALL, permissions, origins, dataCollectionPermissions) { allow, priv ->
                    result.complete(WebExtension.PermissionPromptResponse(allow, priv, false))
                }
                return result
            }

            override fun onUpdatePrompt(
                extension: WebExtension,
                newPermissions: Array<String>,
                newOrigins: Array<String>,
                newDataCollectionPermissions: Array<String>,
            ) = allowOrDeny(extension, ExtPrompt.Kind.UPDATE, newPermissions, newOrigins, newDataCollectionPermissions)

            override fun onOptionalPrompt(
                extension: WebExtension,
                permissions: Array<String>,
                origins: Array<String>,
                dataCollectionPermissions: Array<String>,
            ) = allowOrDeny(extension, ExtPrompt.Kind.OPTIONAL, permissions, origins, dataCollectionPermissions)
        })
        controller.setAddonManagerDelegate(object : WebExtensionController.AddonManagerDelegate {
            override fun onInstalled(extension: WebExtension) = installedNow(extension)
            override fun onUninstalled(extension: WebExtension) = refresh()
            override fun onEnabled(extension: WebExtension) = refresh()
            override fun onDisabled(extension: WebExtension) = refresh()
            // Адрес страницы настроек известен только после запуска расширения.
            override fun onReady(extension: WebExtension) = refresh()
            override fun onOptionalPermissionsChanged(extension: WebExtension) = refresh()

            // Кнопка на addons.mozilla.org ставит расширение силами движка: об ошибке узнаём только отсюда.
            override fun onInstallationFailed(extension: WebExtension?, installException: WebExtension.InstallException) {
                main.post { describe(installException)?.let { error = it } }
            }
        })
        applyDeveloperMode()
        refresh()
        main.postDelayed({ if (updatesDue(store.extUpdatedAt, System.currentTimeMillis())) checkUpdates(manual = false) }, UPDATE_DELAY_MS)
    }

    private fun installedNow(extension: WebExtension) {
        val fresh = ready && !extension.isBuiltIn && installed.none { it.id == extension.id }
        refresh()
        if (fresh) Notices.show("Расширение «${displayName(extension)}» установлено", NoticeKind.SUCCESS)
    }

    /**
     * Проверку подписи движок читает из своей настройки. Она записывается в профиль, иначе при следующем запуске
     * неподписанные расширения отключились бы раньше, чем мы успеем её выставить.
     */
    @androidx.annotation.OptIn(markerClass = [org.mozilla.geckoview.ExperimentalGeckoViewApi::class])
    private fun applyDeveloperMode() {
        val on = store.extDeveloperMode
        val result = if (on) GeckoPreferenceController.setGeckoPref(PREF_SIGNATURES, false, GeckoPreferenceController.PREF_BRANCH_USER)
        else GeckoPreferenceController.clearGeckoUserPref(PREF_SIGNATURES)
        result.accept({ main.post { refresh() } }, { e -> AppLog.w(TAG, "Не удалось изменить проверку подписи", e) })
        runtime.settings.setRemoteDebuggingEnabled(on && store.extUsbDebug)
    }

    fun setDeveloperMode(on: Boolean) {
        if (on == store.extDeveloperMode) return
        store.updateExtDeveloperMode(on)
        applyDeveloperMode()
    }

    fun setUsbDebug(on: Boolean) {
        store.updateExtUsbDebug(on)
        runtime.settings.setRemoteDebuggingEnabled(on && store.extDeveloperMode)
    }

    /** Подключает вкладку к расширениям: без этого не работают свой значок у вкладки, tabs.remove и tabs.update. */
    fun register(session: GeckoSession) {
        if (session in sessionActions) return
        sessionActions[session] = mutableStateMapOf()
        installed.forEach { attachSession(session, it) }
    }

    fun forget(session: GeckoSession) {
        sessionActions.remove(session) ?: return
        installed.forEach {
            session.webExtensionController.setActionDelegate(it, null)
            session.webExtensionController.setTabDelegate(it, null)
        }
    }

    private fun attachSession(session: GeckoSession, ext: WebExtension) {
        if (ext.isBuiltIn && ext.id != AdBlock.EXTENSION_ID) return
        session.webExtensionController.setActionDelegate(ext, object : WebExtension.ActionDelegate {
            override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
                if (session != null) sessionActions[session]?.put(extension.id, action)
            }

            override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action) = togglePopup(extension)
            override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? = openPopup(extension)
        })
        session.webExtensionController.setTabDelegate(ext, object : WebExtension.SessionTabDelegate {
            override fun onCloseTab(source: WebExtension?, session: GeckoSession): GeckoResult<AllowOrDeny> =
                if (tabHost?.close(session) == true) GeckoResult.allow() else GeckoResult.deny()

            override fun onUpdateTab(extension: WebExtension, session: GeckoSession, details: WebExtension.UpdateTabDetails): GeckoResult<AllowOrDeny> {
                val host = tabHost ?: return GeckoResult.deny()
                if (details.active == true || details.highlighted == true) host.select(session)
                details.muted?.let { host.setMuted(session, it) }
                return GeckoResult.allow()
            }
        })
    }

    private fun togglePopup(extension: WebExtension): GeckoResult<GeckoSession>? {
        if (popup?.extension?.id == extension.id) {
            closePopup()
            return null
        }
        return openPopup(extension)
    }

    private fun ask(
        extension: WebExtension,
        kind: ExtPrompt.Kind,
        permissions: Array<String>,
        origins: Array<String>,
        dataCollection: Array<String>,
        answer: (allow: Boolean, privateAllowed: Boolean) -> Unit,
    ) {
        val granted = reloading[extension.id]
        if (kind == ExtPrompt.Kind.INSTALL && granted != null && granted.containsAll((permissions + origins + dataCollection).toList())) {
            answer(true, installed.firstOrNull { it.id == extension.id }?.metaData?.allowedInPrivateBrowsing == true)
            return
        }
        prompt?.answer?.invoke(false, false)
        prompt = ExtPrompt(extension, kind, permissions.toList(), origins.toList(), dataCollection.toList(), answer)
    }

    private fun allowOrDeny(
        extension: WebExtension,
        kind: ExtPrompt.Kind,
        permissions: Array<String>,
        origins: Array<String>,
        dataCollection: Array<String>,
    ): GeckoResult<AllowOrDeny> {
        val result = GeckoResult<AllowOrDeny>()
        ask(extension, kind, permissions, origins, dataCollection) { allow, _ ->
            result.complete(if (allow) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
        }
        return result
    }

    fun answerPrompt(allow: Boolean, privateAllowed: Boolean) {
        val p = prompt ?: return
        prompt = null
        p.answer(allow, privateAllowed)
    }

    fun refresh() {
        val gen = ++refreshGen
        controller.list().accept({ list ->
            val all = list ?: emptyList()
            val stale = all.filter { it.id in OBSOLETE_IDS }
            if (stale.isNotEmpty()) main.post { stale.forEach { dropObsolete(it) } }
            val sorted = all.filter { it.id !in OBSOLETE_IDS }.sortedBy { (it.metaData.name ?: it.id).lowercase() }
            main.post {
                if (gen == refreshGen) applyInstalled(sorted)
            }
        }, { e -> AppLog.w(TAG, "Не удалось получить список расширений", e) })
    }

    private val droppedIds = HashSet<String>()

    private fun dropObsolete(ext: WebExtension) {
        if (!droppedIds.add(ext.id)) return
        controller.uninstall(ext).accept({ }, { e ->
            AppLog.w(TAG, "Не удалось удалить устаревшее расширение ${ext.id}, отключаем", e)
            controller.disable(ext, WebExtensionController.EnableSource.USER).accept({ }, { })
        })
    }

    private fun applyInstalled(sorted: List<WebExtension>) {
        ready = true
        val same = installed.size == sorted.size && installed.indices.all { installed[it] === sorted[it] }
        if (same) return
        installed.clear()
        installed.addAll(sorted)
        val ids = sorted.map { it.id }.toSet()
        actions.keys.filter { it !in ids }.forEach { actions.remove(it) }
        sorted.forEach { attach(it) }
        sessionActions.forEach { (session, own) ->
            own.keys.filter { it !in ids }.forEach { own.remove(it) }
            sorted.forEach { attachSession(session, it) }
        }
    }

    private fun attach(ext: WebExtension) {
        ext.setActionDelegate(object : WebExtension.ActionDelegate {
            override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
                if (extension.id == ReaderMode.EXTENSION_ID) {
                    if (session == null) ReaderMode.onAction(action)
                    return
                }
                if (session == null) actions[extension.id] = action
            }

            override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action) = togglePopup(extension)

            override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? =
                openPopup(extension)
        })
        ext.setTabDelegate(object : WebExtension.TabDelegate {
            override fun onNewTab(source: WebExtension, createDetails: WebExtension.CreateTabDetails): GeckoResult<GeckoSession>? {
                val s = openTab(createDetails.url ?: "about:blank", createDetails.active != false, true) ?: return null
                return GeckoResult.fromValue(s)
            }

            override fun onOpenOptionsPage(source: WebExtension) {
                source.metaData.optionsPageUrl?.let { openTab(it, true, false) }
            }
        })
    }

    private fun openPopup(ext: WebExtension): GeckoResult<GeckoSession> {
        closePopup()
        val s = GeckoSession()
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(session: GeckoSession) {
                if (popup?.session === session) closePopup()
            }
        }
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                openTab(uri, true, false)
                if (popup?.session === session) closePopup()
                return null
            }
        }
        s.open(runtime)
        popup = ExtPopup(ext, s)
        return GeckoResult.fromValue(s)
    }

    fun closePopup() {
        val p = popup ?: return
        popup = null
        try {
            p.session.close()
        } catch (e: Exception) {
            AppLog.w(TAG, "Не удалось закрыть окно расширения", e)
        }
    }

    fun install(guid: String, xpiUrl: String) {
        if (!isTrustedSource(xpiUrl)) {
            error = "Недопустимый источник расширения"
            return
        }
        run(guid, xpiUrl, WebExtensionController.INSTALLATION_METHOD_MANAGER)
    }

    /**
     * Нажатие на ссылку .xpi в странице. true: установкой занялись мы, страница никуда не переходит.
     * С addons.mozilla.org ставим всегда, с других сайтов только в режиме разработчика (иначе файл просто скачается).
     */
    fun handleLink(url: String, hasUserGesture: Boolean, fromUrl: String?): Boolean {
        if (!hasUserGesture || !ExtensionPackages.isXpiUrl(url)) return false
        val fromStore = isTrustedSource(url) && (fromUrl == null || isTrustedSource(fromUrl))
        if (!fromStore && !store.extDeveloperMode) return false
        if (url !in installing) Notices.show("Загружаю расширение…")
        run(url, url, WebExtensionController.INSTALLATION_METHOD_MANAGER)
        return true
    }

    fun installFile(file: File, id: String?, source: ExtSource?, reload: Boolean = false, onDone: (WebExtension?) -> Unit = {}) {
        val key = id ?: file.name
        val old = if (reload) installed.firstOrNull { it.id == id }?.metaData else null
        if (id != null && old != null) {
            reloading[id] = (old.requiredPermissions + old.requiredOrigins + old.requiredDataCollectionPermissions).toSet()
        }
        run(key, file.toUri().toString(), WebExtensionController.INSTALLATION_METHOD_FROM_FILE) { ext ->
            reloading.remove(id)
            file.delete()
            if (ext != null) {
                store.setExtSource(ext.id, source)
                if (reload) Notices.show("«${displayName(ext)}» перезагружено", NoticeKind.SUCCESS)
            }
            onDone(ext)
        }
    }

    /** Расширения из копии ставятся по одному: у каждого свой вопрос о разрешениях. */
    internal fun restore(items: List<Pair<ExtBackupItem, File>>) {
        var added = 0
        var skipped = 0
        fun next(i: Int) {
            val (item, file) = items.getOrNull(i) ?: run {
                Notices.show(
                    if (items.isEmpty()) "В копии нет расширений"
                    else "Восстановлено расширений: $added из ${items.size}" + if (skipped > 0) ", уже были: $skipped" else "",
                    if (added > 0) NoticeKind.SUCCESS else NoticeKind.INFO,
                )
                return
            }
            // Установленное не трогаем: в копии может быть более старая версия.
            if (installed.any { it.id == item.id }) {
                skipped++
                file.delete()
                next(i + 1)
                return
            }
            installFile(file, item.id, null) { ext ->
                if (ext != null) {
                    added++
                    if (item.pinned && !isPinned(ext.id)) togglePin(ext.id)
                    if (!item.enabled) setEnabled(ext, false)
                }
                next(i + 1)
            }
        }
        next(0)
    }

    private fun run(key: String, uri: String, method: String, onDone: (WebExtension?) -> Unit = {}) {
        if (key in installing) {
            onDone(null)
            return
        }
        installing.add(key)
        fun finish(ext: WebExtension?, problem: String?) = main.post {
            installing.remove(key)
            if (problem != null) error = problem
            refresh()
            onDone(ext)
        }
        try {
            controller.install(uri, method).accept({ finish(it, null) }, { e -> finish(null, describe(e)) })
        } catch (e: Exception) {
            finish(null, describe(e))
        }
    }

    /** Сам движок обновления не ищет: приложение должно спросить о каждом расширении. */
    fun checkUpdates(manual: Boolean) {
        if (updating) return
        val list = installed.filter { !it.isBuiltIn && sourceOf(it.id) == null }
        store.markExtUpdated(System.currentTimeMillis())
        if (list.isEmpty()) {
            if (manual) Notices.show("Нет расширений для обновления")
            return
        }
        updating = true
        var updated = 0
        var failed = 0
        fun next(i: Int) {
            val ext = list.getOrNull(i)
            if (ext == null) {
                updating = false
                refresh()
                if (manual) Notices.show(updateSummary(updated, failed), if (failed > 0) NoticeKind.ERROR else NoticeKind.SUCCESS)
                return
            }
            controller.update(ext).accept(
                { new -> main.post { if (new != null) updated++; next(i + 1) } },
                { e -> main.post { AppLog.w(TAG, "Не удалось обновить ${ext.id}", e); failed++; next(i + 1) } },
            )
        }
        next(0)
    }

    fun setOptional(ext: WebExtension, permissions: List<String>, origins: List<String>, on: Boolean) {
        val none = emptyArray<String>()
        val r = if (on) controller.addOptionalPermissions(ext.id, permissions.toTypedArray(), origins.toTypedArray(), none)
        else controller.removeOptionalPermissions(ext.id, permissions.toTypedArray(), origins.toTypedArray(), none)
        r.accept({ main.post { refresh() } }, { e -> main.post { fail("Не удалось изменить разрешение", e) } })
    }

    private fun isTrustedSource(xpiUrl: String): Boolean {
        if ('\\' in xpiUrl) return false
        val u = runCatching { xpiUrl.toUri() }.getOrNull() ?: return false
        val host = u.host?.lowercase() ?: return false
        return u.scheme.equals("https", true) && u.userInfo == null && (host == AMO_HOST || host.endsWith(".$AMO_HOST"))
    }

    fun uninstall(ext: WebExtension) {
        controller.uninstall(ext).accept(
            { main.post { actions.remove(ext.id); store.forgetExt(ext.id); refresh() } },
            { e -> main.post { fail("Не удалось удалить расширение", e) } },
        )
    }

    fun setEnabled(ext: WebExtension, on: Boolean) {
        val r = if (on) controller.enable(ext, WebExtensionController.EnableSource.USER)
        else controller.disable(ext, WebExtensionController.EnableSource.USER)
        r.accept(
            { main.post { refresh() } },
            { e -> main.post { fail(if (on) "Не удалось включить расширение" else "Не удалось выключить расширение", e) } },
        )
    }

    fun setAllowedInPrivate(ext: WebExtension, on: Boolean) {
        controller.setAllowedInPrivateBrowsing(ext, on).accept(
            { main.post { refresh() } },
            { e -> main.post { fail("Не удалось изменить доступ в приватных вкладках", e) } },
        )
    }

    private fun fail(message: String, e: Throwable?) {
        AppLog.w(TAG, message, e)
        error = message
    }

    private fun describe(e: Throwable?): String? {
        if (e != null) AppLog.w(TAG, "Ошибка установки расширения", e)
        val code = (e as? WebExtension.InstallException)?.code ?: return "Не удалось установить расширение"
        return when (code) {
            WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED -> null
            WebExtension.InstallException.ErrorCodes.ERROR_NETWORK_FAILURE -> "Нет соединения с каталогом расширений"
            WebExtension.InstallException.ErrorCodes.ERROR_INCOMPATIBLE -> "Расширение несовместимо с этой версией браузера"
            WebExtension.InstallException.ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED -> ExtensionFiles.UNSIGNED
            WebExtension.InstallException.ErrorCodes.ERROR_BLOCKLISTED,
            WebExtension.InstallException.ErrorCodes.ERROR_SOFT_BLOCKED -> "Mozilla заблокировала это расширение"
            WebExtension.InstallException.ErrorCodes.ERROR_CORRUPT_FILE,
            WebExtension.InstallException.ErrorCodes.ERROR_INCORRECT_HASH -> "Файл расширения повреждён"
            WebExtension.InstallException.ErrorCodes.ERROR_POSTPONED -> null
            WebExtension.InstallException.ErrorCodes.ERROR_UNSUPPORTED_ADDON_TYPE -> "Темы и словари этот браузер не поддерживает, только расширения"
            else -> "Не удалось установить расширение (код $code)"
        }
    }

    internal companion object {
        private const val TAG = "Extensions"
        private const val PREF_SIGNATURES = "xpinstall.signatures.required"
        private const val UPDATE_DELAY_MS = 60_000L
        private const val UPDATE_EVERY_MS = 24 * 3600 * 1000L
        const val STORE_URL = "https://addons.mozilla.org/android/"

        fun updatesDue(last: Long, now: Long) = last > now || now - last >= UPDATE_EVERY_MS

        fun updateSummary(updated: Int, failed: Int) = when {
            failed > 0 -> "Обновлено: $updated, не удалось: $failed"
            updated > 0 -> "Обновлено расширений: $updated"
            else -> "Все расширения последней версии"
        }

        private val OBSOLETE_IDS = setOf("site-color@hrips.app")
        private const val AMO_HOST = "addons.mozilla.org"
    }
}
