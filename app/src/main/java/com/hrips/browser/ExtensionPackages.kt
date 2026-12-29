package com.hrips.browser

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Что известно о пакете расширения до установки. */
internal class ExtPackageInfo(val id: String?, val name: String, val version: String, val signed: Boolean, val root: String)

/** Одно расширение в резервной копии. */
internal class ExtBackupItem(val id: String, val name: String, val version: String, val enabled: Boolean, val pinned: Boolean, val file: String)

internal class ExtPackageException(message: String) : Exception(message)

/** Файлы расширений: разбор XPI и ZIP, упаковка папки, резервная копия. Движка не касается, поэтому проверяется тестами. */
internal object ExtensionPackages {
    const val BACKUP_INDEX = "panda-extensions.json"
    const val MAX_PACKAGE_BYTES = 200L * 1024 * 1024
    const val MAX_BACKUP_BYTES = 1024L * 1024 * 1024
    private const val MAX_ENTRIES = 20_000
    private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
    private const val BACKUP_VERSION = 1

    /** Прямая ссылка на файл расширения. */
    fun isXpiUrl(url: String): Boolean {
        val rest = url.substringBefore('#').substringBefore('?')
        return rest.startsWith("https://", ignoreCase = true) && rest.endsWith(".xpi", ignoreCase = true)
    }

    fun safeFileName(name: String, version: String, ext: String): String {
        val base = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(60).trim()
        return listOf(base.ifEmpty { "extension" }, version.filter { it.isLetterOrDigit() || it in ".-_" }).filter { it.isNotEmpty() }.joinToString("-") + ".$ext"
    }

    private fun safeEntry(name: String): Boolean =
        name.isNotEmpty() && !name.startsWith("/") && '\\' !in name && name.split('/').none { it == ".." }

    fun inspect(file: File): ExtPackageInfo = open(file) { zip -> inspect(zip).first }

    private inline fun <T> open(file: File, block: (ZipFile) -> T): T {
        val zip = try {
            ZipFile(file)
        } catch (_: Exception) {
            throw ExtPackageException("Это не файл расширения: архив не открывается")
        }
        return zip.use(block)
    }

    private fun inspect(zip: ZipFile): Pair<ExtPackageInfo, JSONObject> {
        if (zip.size() > MAX_ENTRIES) throw ExtPackageException("В архиве слишком много файлов")
        val names = zip.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList()
        // Архивы с GitHub кладут всё в одну папку. Берём манифест, который ближе всего к корню.
        val manifest = names.filter { it == "manifest.json" || it.endsWith("/manifest.json") }
            .filter { !it.startsWith("__MACOSX/") }
            .minByOrNull { n -> n.count { it == '/' } }
            ?: throw ExtPackageException("В архиве нет manifest.json")
        val root = manifest.removeSuffix("manifest.json")
        val text = zip.getInputStream(zip.getEntry(manifest)).use { it.readBounded(MAX_MANIFEST_BYTES) }.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        val json = runCatching { JSONObject(text) }.getOrNull() ?: throw ExtPackageException("manifest.json повреждён")
        val signed = root.isEmpty() && names.any { it.startsWith("META-INF/") && (it.endsWith(".rsa", true) || it.endsWith(".sig", true)) }
        return ExtPackageInfo(idOf(json), json.optString("name").ifBlank { "Расширение" }, json.optString("version"), signed, root) to json
    }

    private fun idOf(manifest: JSONObject): String? =
        sequenceOf("browser_specific_settings", "applications")
            .mapNotNull { manifest.optJSONObject(it)?.optJSONObject("gecko")?.optString("id")?.takeIf(String::isNotBlank) }
            .firstOrNull()

    /** Постоянный идентификатор для расширения без своего: один и тот же [seed] даёт тот же идентификатор. */
    fun generatedId(seed: String): String {
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(seed.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        return "dev-$hash@panda.local"
    }

    /**
     * Готовит файл к установке. Подписанный пакет копируется байт в байт, иначе подпись сломается.
     * Неподписанный в режиме разработчика получает манифест в корне и идентификатор, если своего нет.
     */
    fun prepare(input: File, output: File, seed: String, developer: Boolean): ExtPackageInfo = open(input) { zip ->
        val (info, manifest) = inspect(zip)
        if (info.signed || !developer || (info.root.isEmpty() && info.id != null)) {
            input.copyTo(output, overwrite = true)
            return@open info
        }
        val id = info.id ?: generatedId(seed)
        if (info.id == null) {
            val settings = manifest.optJSONObject("browser_specific_settings") ?: JSONObject()
            val gecko = settings.optJSONObject("gecko") ?: JSONObject()
            manifest.put("browser_specific_settings", settings.put("gecko", gecko.put("id", id)))
        }
        var total = 0L
        ZipOutputStream(output.outputStream().buffered()).use { out ->
            out.putNextEntry(ZipEntry("manifest.json"))
            out.write(manifest.toString().toByteArray(Charsets.UTF_8))
            out.closeEntry()
            for (e in zip.entries()) {
                if (e.isDirectory || !e.name.startsWith(info.root)) continue
                val name = e.name.removePrefix(info.root)
                if (name == "manifest.json" || !safeEntry(name) || name.startsWith("META-INF/")) continue
                out.putNextEntry(ZipEntry(name))
                zip.getInputStream(e).use { total = copy(it, out, total, MAX_PACKAGE_BYTES) }
                out.closeEntry()
            }
        }
        ExtPackageInfo(id, info.name, info.version, false, "")
    }

    /** Копирует поток и считает общий объём. Архив-бомба останавливается на [limit]. */
    fun copy(input: InputStream, out: OutputStream, before: Long, limit: Long): Long {
        val buf = ByteArray(64 * 1024)
        var total = before
        while (true) {
            val n = input.read(buf)
            if (n < 0) return total
            total += n
            if (total > limit) throw ExtPackageException("Файл слишком большой")
            out.write(buf, 0, n)
        }
    }

    fun writeBackup(out: OutputStream, items: List<Pair<ExtBackupItem, File>>) {
        ZipOutputStream(out.buffered()).use { zip ->
            val list = JSONArray()
            items.forEach { (i, _) ->
                list.put(
                    JSONObject().put("id", i.id).put("name", i.name).put("version", i.version)
                        .put("enabled", i.enabled).put("pinned", i.pinned).put("file", i.file),
                )
            }
            zip.putNextEntry(ZipEntry(BACKUP_INDEX))
            zip.write(JSONObject().put("version", BACKUP_VERSION).put("extensions", list).toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            items.forEach { (i, file) ->
                zip.putNextEntry(ZipEntry(i.file))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /** Список из резервной копии или null, если это обычный пакет расширения. */
    fun readBackup(file: File): List<ExtBackupItem>? = open(file) { zip ->
        val entry = zip.getEntry(BACKUP_INDEX) ?: return@open null
        val json = runCatching { JSONObject(zip.getInputStream(entry).use { it.readBounded(MAX_MANIFEST_BYTES) }.toString(Charsets.UTF_8)) }
            .getOrNull() ?: throw ExtPackageException("Резервная копия повреждена")
        if (json.optInt("version") !in 1..BACKUP_VERSION) throw ExtPackageException("Копия сделана в более новой версии браузера")
        val arr = json.optJSONArray("extensions") ?: JSONArray()
        (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull { o ->
            val path = o.optString("file")
            val id = o.optString("id")
            if (id.isBlank() || !safeEntry(path) || zip.getEntry(path) == null) return@mapNotNull null
            ExtBackupItem(id, o.optString("name").ifBlank { id }, o.optString("version"), o.optBoolean("enabled", true), o.optBoolean("pinned"), path)
        }
    }

    fun extract(backup: File, entry: String, output: File) = open(backup) { zip ->
        val e = zip.getEntry(entry) ?: throw ExtPackageException("В копии нет файла расширения")
        zip.getInputStream(e).use { i -> output.outputStream().use { o -> copy(i, o, 0, MAX_PACKAGE_BYTES) } }
        Unit
    }

    /** Движок хранит установленный пакет в профиле: mozilla/<профиль>/extensions/<id>.xpi. */
    fun installedFile(filesDir: File, id: String): File? {
        if ('/' in id || '\\' in id || ".." in id) return null
        return File(filesDir, "mozilla").listFiles().orEmpty().filter { it.isDirectory }
            .map { File(it, "extensions/$id.xpi") }.filter { it.isFile }.maxByOrNull { it.lastModified() }
    }
}
