package com.hrips.browser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context

/** «Закрыть остальные»: соседи по той же группе и тому же режиму. Закреплённые вкладки остаются, как в Safari. */
internal fun <T> othersToClose(tabs: List<T>, keep: T, sameSpace: (T) -> Boolean, pinned: (T) -> Boolean): List<T> =
    tabs.filter { it !== keep && sameSpace(it) && !pinned(it) }

internal fun Browser.othersOf(keep: Tab): List<Tab> {
    val group = store.groupOf(keep.id)
    return othersToClose(
        tabs, keep,
        sameSpace = { it.isPrivate == keep.isPrivate && (keep.isPrivate || store.groupOf(it.id) == group) },
        pinned = { store.isPinned(it.id) },
    )
}

internal fun closeOthersWithNotice(browser: Browser, keep: Tab) {
    val doomed = browser.othersOf(keep)
    if (doomed.isEmpty()) return
    val at = browser.tabs.indexOf(keep)
    if (at < 0) return
    browser.currentIndex = at
    // Пустые и приватные вкладки в «Недавно закрытые» не попадают, поэтому и возвращаются не все.
    val kept = doomed.count { !it.isPrivate && !it.home && it.url.isNotBlank() }
    doomed.forEach { tab -> browser.tabs.indexOf(tab).takeIf { it >= 0 }?.let { browser.closeTab(it) } }
    val undoable = minOf(kept, browser.closedTabs.size)
    val text = "Закрыто вкладок: ${doomed.size}"
    if (undoable == 0) Notices.show(text) else Notices.show(text, "Вернуть") {
        repeat(undoable) { browser.reopenLast() }
        browser.tabs.indexOf(keep).takeIf { it >= 0 }?.let { browser.currentIndex = it }
    }
}

internal fun soundLabel(tab: Tab) = if (tab.muted) "Включить звук вкладки" else "Выключить звук вкладки"

internal fun soundEntry(tab: Tab, onClick: () -> Unit) =
    MenuEntry(if (tab.muted) HripsIcons.Volume else HripsIcons.VolumeOff, soundLabel(tab), onClick = onClick)

internal fun copyText(context: Context, text: String, done: String) {
    val ok = runCatching {
        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("", text))
    }.isSuccess
    Notices.show(if (ok) done else "Не удалось скопировать")
}
