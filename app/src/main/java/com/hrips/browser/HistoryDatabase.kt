package com.hrips.browser

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.mutableIntStateOf
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

internal data class Visit(val id: Long, val entry: Entry)
internal data class VisitDay(val start: Long, val count: Int)

/** Local, private-to-the-app database. Migration, reads and writes share one ordered worker. */
internal class HistoryDatabase(context: Context, private val legacy: SharedPreferences, private val olderLegacy: SharedPreferences, private val loadLegacy: () -> List<Entry>) :
    SQLiteOpenHelper(context.applicationContext, "history.sqlite", null, 1) {
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "hrips-history").apply { isDaemon = true }
    }
    val revision = mutableIntStateOf(0)
    @Volatile private var ready = false

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE visits (
            id INTEGER PRIMARY KEY AUTOINCREMENT, url TEXT NOT NULL, title TEXT NOT NULL,
            visited_at INTEGER NOT NULL, visit_key TEXT NOT NULL, host TEXT NOT NULL,
            url_search TEXT NOT NULL, title_search TEXT NOT NULL)""")
        db.execSQL("CREATE INDEX visits_recent ON visits(visited_at DESC, id DESC)")
        db.execSQL("CREATE INDEX visits_key ON visits(visit_key)")
        db.execSQL("CREATE TABLE history_meta (key TEXT PRIMARY KEY)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("No history migration $oldVersion -> $newVersion")

    override fun onConfigure(db: SQLiteDatabase) {
        // Clear deleted content from database pages rather than leaving old URLs in free space.
        db.rawQuery("PRAGMA secure_delete=ON", null).use { it.moveToFirst() }
    }

    private fun db(): SQLiteDatabase {
        val db = writableDatabase
        if (!ready) {
            db.beginTransaction()
            try {
                val migrated = db.rawQuery("SELECT 1 FROM history_meta WHERE key='legacy_v1'", null).use { it.moveToFirst() }
                if (!migrated) {
                    // Reverse newest-first JSON so equal timestamps keep the previous ordering.
                    loadLegacy().asReversed().forEach { insert(db, it) }
                    db.execSQL("INSERT INTO history_meta VALUES ('legacy_v1')")
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            // Only remove the JSON after the transaction is durable. The marker prevents re-import after a crash.
            if (legacy.contains("history")) legacy.edit().remove("history").commit()
            if (olderLegacy.contains("history")) olderLegacy.edit().remove("history").commit()
            ready = true
        }
        return db
    }

    private fun visitKey(url: String) = url.substringBefore('#').trimEnd('/')
    private fun insert(db: SQLiteDatabase, entry: Entry) = db.insertOrThrow("visits", null, ContentValues().apply {
        put("url", entry.url)
        put("title", entry.title)
        put("visited_at", entry.time)
        put("visit_key", visitKey(entry.url))
        put("host", siteKey(entry.url).orEmpty())
        put("url_search", entry.url.lowercase())
        put("title_search", entry.title.lowercase())
    })

    private fun write(onDone: ((Boolean) -> Unit)? = null, block: (SQLiteDatabase) -> Unit) {
        worker.execute {
            val result = runCatching { block(db()) }.onFailure { AppLog.w("History", "Не удалось изменить историю", it) }
            if (result.isSuccess || onDone != null) MainThread.handler.post {
                if (result.isSuccess) revision.intValue++
                onDone?.invoke(result.isSuccess)
            }
        }
    }

    fun add(entry: Entry) = write { insert(it, entry) }
    fun remove(id: Long) = write { it.delete("visits", "id=?", arrayOf(id.toString())) }
    fun clear(onDone: ((Boolean) -> Unit)? = null) = write(onDone) { it.delete("visits", null, null) }

    /** Wait only on the shutdown worker, never on the UI thread. */
    fun flushBlocking() = worker.submit {}.get(10, TimeUnit.SECONDS)

    private suspend fun <T> read(block: (SQLiteDatabase) -> T): T = suspendCancellableCoroutine { continuation ->
        worker.execute {
            if (!continuation.isActive) return@execute
            try { continuation.resume(block(db())) }
            catch (e: Exception) { continuation.resumeWithException(e) }
        }
    }

    fun visited(urls: Array<String>, done: (BooleanArray) -> Unit) {
        worker.execute {
            val result = runCatching {
                val keys = urls.map(::visitKey)
                val found = HashSet<String>()
                val db = db()
                keys.distinct().chunked(400).forEach { chunk ->
                    val marks = chunk.joinToString(",") { "?" }
                    db.rawQuery("SELECT DISTINCT visit_key FROM visits WHERE visit_key IN ($marks)", chunk.toTypedArray()).use {
                        while (it.moveToNext()) found.add(it.getString(0))
                    }
                }
                BooleanArray(keys.size) { keys[it] in found }
            }.getOrElse { BooleanArray(urls.size) }
            MainThread.handler.post { done(result) }
        }
    }

    private val spaces = Regex("\\s+")
    private fun tokens(query: String) = query.trim().take(1024).lowercase().split(spaces, limit = 33)
        .filter { it.isNotEmpty() }.take(32)
    private fun tokenFilter(tokens: List<String>) = tokens.joinToString(" AND ") {
        "(instr(title_search, ?) > 0 OR instr(url_search, ?) > 0)"
    }
    private fun tokenArgs(tokens: List<String>) = tokens.flatMap { listOf(it, it) }

    suspend fun count(): Int = read { db ->
        db.rawQuery("SELECT COUNT(*) FROM visits", null).use { it.moveToFirst(); it.getInt(0) }
    }

    suspend fun days(query: String): List<VisitDay> = read { db ->
        val tokens = tokens(query)
        val where = if (tokens.isEmpty()) "" else "WHERE ${tokenFilter(tokens)}"
        // Convert the local calendar day back to epoch at local midnight (not midnight UTC).
        val dayExpr = "date(visited_at / 1000, 'unixepoch', 'localtime')"
        db.rawQuery("SELECT strftime('%s', $dayExpr, 'utc') * 1000, COUNT(*) FROM visits $where GROUP BY $dayExpr ORDER BY $dayExpr DESC",
            tokenArgs(tokens).toTypedArray()).use { cursor ->
            buildList { while (cursor.moveToNext()) add(VisitDay(cursor.getLong(0), cursor.getInt(1))) }
        }
    }

    suspend fun page(query: String, start: Long?, end: Long?, after: Visit?): List<Visit> = read { db ->
        val tokens = tokens(query)
        val clauses = mutableListOf<String>()
        val args = tokenArgs(tokens).toMutableList()
        if (tokens.isNotEmpty()) clauses += tokenFilter(tokens)
        if (start != null && end != null) {
            clauses += "visited_at >= ? AND visited_at < ?"
            args += listOf(start.toString(), end.toString())
        }
        if (after != null) {
            clauses += "(visited_at, id) < (?, ?)"
            args += listOf(after.entry.time.toString(), after.id.toString())
        }
        val where = if (clauses.isEmpty()) "" else "WHERE ${clauses.joinToString(" AND ")}"
        db.rawQuery("SELECT id, url, title, visited_at FROM visits $where ORDER BY visited_at DESC, id DESC LIMIT $PAGE_SIZE", args.toTypedArray()).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(Visit(cursor.getLong(0), Entry(cursor.getString(1), cursor.getString(2), cursor.getLong(3))))
            }
        }
    }

    suspend fun topHit(typed: String, strict: Boolean): Entry? = read { db ->
        val clause = if (strict) "instr(host, ?) = 1" else "(instr(host, ?) > 0 OR instr(title_search, ?) > 0)"
        val args = if (strict) arrayOf(typed) else arrayOf(typed, typed)
        db.rawQuery("SELECT url, title, visited_at FROM visits WHERE host != '' AND $clause ORDER BY visited_at DESC, id DESC LIMIT 1", args).use {
            if (it.moveToFirst()) Entry(it.getString(0), it.getString(1), it.getLong(2)) else null
        }
    }

    companion object { const val PAGE_SIZE = 80 }
}
