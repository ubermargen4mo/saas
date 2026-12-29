package com.hrips.browser

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import org.mozilla.geckoview.WebExtension
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Действия с файлами расширений, которым нужен системный выбор файла. */
internal class ExtFileActions(
    val pickFile: () -> Unit,
    val pickFolder: () -> Unit,
    val export: (WebExtension) -> Unit,
    val backup: () -> Unit,
)

@Composable
internal fun rememberExtFileActions(extensions: Extensions): ExtFileActions {
    val context = LocalContext.current.applicationContext
    // Система может пересоздать активность, пока открыт выбор файла: идентификатор переживает это.
    var exporting by rememberSaveable { mutableStateOf<String?>(null) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) ExtensionFiles.import(context, extensions, uri, tree = false)
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) ExtensionFiles.import(context, extensions, uri, tree = true)
    }
    val saveOne = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-xpinstall")) { uri ->
        val id = exporting
        exporting = null
        if (uri != null && id != null) ExtensionFiles.export(context, id, uri)
    }
    val saveAll = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) ExtensionFiles.backup(context, extensions, uri)
    }
    return remember(extensions, open, folder, saveOne, saveAll) {
        fun launch(block: () -> Unit) {
            runCatching(block).onFailure { Notices.show("Не удалось открыть выбор файла") }
        }
        ExtFileActions(
            // У .xpi нет общепринятого типа: разные файловые менеджеры отдают его по-разному.
            pickFile = { launch { open.launch(arrayOf("*/*")) } },
            pickFolder = { launch { folder.launch(null) } },
            export = { ext ->
                exporting = ext.id
                launch { saveOne.launch(ExtensionPackages.safeFileName(displayName(ext), ext.metaData.version, "xpi")) }
            },
            backup = { launch { saveAll.launch("panda-extensions.zip") } },
        )
    }
}

internal object ExtensionFiles {
    private const val MAX_TREE_FILES = 20_000
    private const val MAX_DEPTH = 24
    private val SKIP = setOf("node_modules", ".git", ".svn", ".idea", ".DS_Store")

    private fun workDir(context: Context) = File(context.cacheDir, "extensions").apply { mkdirs() }

    fun cleanup(context: Context) {
        workDir(context).listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun fail(what: String, e: Exception) {
        AppLog.w("Extensions", what, e)
        Notices.show((e as? ExtPackageException)?.message ?: what, NoticeKind.ERROR)
    }

    fun import(context: Context, extensions: Extensions, uri: Uri, tree: Boolean) {
        val developer = extensions.developerMode
        AppExecutors.startThread("hrips-ext-import", onError = { fail("Не удалось прочитать расширение", it) }) {
            val stamp = System.nanoTime()
            val raw = File(workDir(context), "$stamp.raw")
            try {
                if (tree) packTree(context, uri, raw) else readTo(context, uri, raw)
                val items = if (tree) null else ExtensionPackages.readBackup(raw)
                if (items != null) {
                    val files = items.mapIndexed { i, item ->
                        val out = File(workDir(context), "$stamp-$i.xpi")
                        ExtensionPackages.extract(raw, item.file, out)
                        item to out
                    }
                    MainThread.handler.post { extensions.restore(files) }
                    return@startThread
                }
                val out = File(workDir(context), "$stamp.xpi")
                val info = ExtensionPackages.prepare(raw, out, uri.toString(), developer)
                if (!info.signed && !developer) {
                    out.delete()
                    MainThread.handler.post { extensions.error = UNSIGNED }
                    return@startThread
                }
                if (!info.signed) {
                    // Без постоянного доступа кнопка «Перезагрузить» перестанет работать после перезапуска.
                    runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                }
                MainThread.handler.post {
                    extensions.installFile(out, info.id, if (info.signed) null else ExtSource(uri.toString(), tree))
                }
            } finally {
                raw.delete()
            }
        }
    }

    fun reload(context: Context, extensions: Extensions, id: String) {
        val source = extensions.sourceOf(id) ?: return
        AppExecutors.startThread("hrips-ext-reload", onError = { fail("Не удалось перечитать расширение. Выберите файл или папку заново", it) }) {
            val stamp = System.nanoTime()
            val raw = File(workDir(context), "$stamp.raw")
            try {
                if (source.tree) packTree(context, source.uri.toUri(), raw) else readTo(context, source.uri.toUri(), raw)
                val out = File(workDir(context), "$stamp.xpi")
                val info = ExtensionPackages.prepare(raw, out, source.uri, developer = true)
                MainThread.handler.post { extensions.installFile(out, info.id, source, reload = info.id == id) }
            } finally {
                raw.delete()
            }
        }
    }

    fun export(context: Context, id: String, uri: Uri) {
        AppExecutors.startThread("hrips-ext-export", onError = { discard(context, uri); fail("Не удалось сохранить расширение", it) }) {
            val file = ExtensionPackages.installedFile(context.filesDir, id) ?: throw ExtPackageException("Файл расширения не найден")
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("файл не открывается")
            out.use { o -> file.inputStream().use { it.copyTo(o) } }
            Notices.show("Расширение сохранено", NoticeKind.SUCCESS)
        }
    }

    fun backup(context: Context, extensions: Extensions, uri: Uri) {
        val list = extensions.installed.filter { !it.isBuiltIn }
            .map { Triple(it.id, it, extensions.isPinned(it.id)) }
        AppExecutors.startThread("hrips-ext-backup", onError = { discard(context, uri); fail("Не удалось создать копию", it) }) {
            val items = list.mapIndexedNotNull { i, (id, ext, pinned) ->
                val file = ExtensionPackages.installedFile(context.filesDir, id) ?: return@mapIndexedNotNull null
                ExtBackupItem(id, displayName(ext), ext.metaData.version, ext.metaData.enabled, pinned, "extensions/$i.xpi") to file
            }
            if (items.isEmpty()) throw ExtPackageException("Нет расширений для копии")
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("файл не открывается")
            out.use { ExtensionPackages.writeBackup(it, items) }
            Notices.show("Сохранено расширений: ${items.size} из ${list.size}", if (items.size == list.size) NoticeKind.SUCCESS else NoticeKind.INFO)
        }
    }

    /** Системный выбор уже создал пустой файл: после ошибки он не нужен. */
    private fun discard(context: Context, uri: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
    }

    private fun readTo(context: Context, uri: Uri, out: File) {
        val input = context.contentResolver.openInputStream(uri) ?: error("файл не открывается")
        input.use { i -> out.outputStream().use { o -> ExtensionPackages.copy(i, o, 0, ExtensionPackages.MAX_BACKUP_BYTES) } }
    }

    private fun packTree(context: Context, tree: Uri, out: File) {
        val resolver = context.contentResolver
        var total = 0L
        var count = 0
        ZipOutputStream(out.outputStream().buffered()).use { zip ->
            fun walk(docId: String, prefix: String, depth: Int) {
                if (depth > MAX_DEPTH) throw ExtPackageException("Слишком много вложенных папок")
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
                val columns = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                )
                val found = ArrayList<Triple<String, String, Boolean>>()
                resolver.query(children, columns, null, null, null)?.use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(1) ?: continue
                        found += Triple(c.getString(0), name, c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR)
                    }
                }
                found.forEach { (id, name, dir) ->
                    if (name in SKIP || '/' in name) return@forEach
                    if (dir) {
                        walk(id, "$prefix$name/", depth + 1)
                        return@forEach
                    }
                    if (++count > MAX_TREE_FILES) throw ExtPackageException("В папке слишком много файлов")
                    zip.putNextEntry(ZipEntry(prefix + name))
                    resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id))?.use {
                        total = ExtensionPackages.copy(it, zip, total, ExtensionPackages.MAX_PACKAGE_BYTES)
                    }
                    zip.closeEntry()
                }
            }
            walk(DocumentsContract.getTreeDocumentId(tree), "", 0)
        }
    }

    const val UNSIGNED = "Расширение не подписано Mozilla. Чтобы установить его, включите режим разработчика внизу страницы расширений."
}
