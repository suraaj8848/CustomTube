package app.vidora

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** A downloaded video, or one that is on its way. */
data class Saved(val item: Item, val state: Int, val done: Long, val total: Long, val height: Int, val path: String?, val at: Long, val problem: String?) {
    val sound get() = height == 0
    val percent get() = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
    companion object { const val WAITING = 0; const val LOADING = 1; const val DONE = 2; const val PAUSED = 3; const val FAILED = 4 }
}

/** What stays on the phone: where videos were stopped, and downloads. */
object Store : SQLiteOpenHelper(App.context, "vidora.db", null, 1) {
    /** Goes up with every change, so screens read again. */
    val changed = MutableStateFlow(0)

    override fun onConfigure(db: SQLiteDatabase) { db.enableWriteAheadLogging() }
    override fun onCreate(db: SQLiteDatabase) {
        val item = "id TEXT PRIMARY KEY, title TEXT NOT NULL, detail TEXT, channel TEXT, channel_id TEXT, picture TEXT, duration INTEGER NOT NULL DEFAULT 0"
        db.execSQL("CREATE TABLE place($item, position INTEGER NOT NULL DEFAULT 0, at INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX place_at ON place(at)")
        db.execSQL("CREATE TABLE file($item, state INTEGER NOT NULL, done INTEGER NOT NULL DEFAULT 0, total INTEGER NOT NULL DEFAULT 0, height INTEGER NOT NULL, path TEXT, problem TEXT, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE known(channel TEXT PRIMARY KEY, picture TEXT, at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE owner(video TEXT PRIMARY KEY, channel TEXT NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) {}

    private fun bump() = changed.update { it + 1 }
    private fun values(i: Item) = ContentValues().apply { put("id", i.id); put("title", i.title); put("detail", i.detail); put("channel", i.channel); put("channel_id", i.channelId); put("picture", i.picture); put("duration", i.durationMs) }
    private fun Cursor.text(name: String): String? = getColumnIndexOrThrow(name).let { if (isNull(it)) null else getString(it) }
    private fun Cursor.number(name: String): Long = getLong(getColumnIndexOrThrow(name))
    private fun Cursor.item() = Item(Kind.VIDEO, text("id")!!, text("title")!!, text("detail").orEmpty(), text("picture"), text("channel").orEmpty(), text("channel_id"), durationMs = number("duration"))
    private fun <T> Cursor.all(read: Cursor.() -> T): List<T> = use { c -> buildList { while (c.moveToNext()) add(c.read()) } }

    // --- Places ---

    fun keepPlace(i: Item, position: Long, length: Long) {
        // Almost at the end counts as finished.
        val at = if (length > 0 && position > length - minOf(30_000, length / 20)) 0 else position
        writableDatabase.insertWithOnConflict("place", null, values(i.copy(durationMs = if (length > 0) length else i.durationMs)).apply { put("position", at); put("at", System.currentTimeMillis()) }, SQLiteDatabase.CONFLICT_REPLACE)
        val part = if (at == 0L) 100 else if (length > 0) (at * 100 / length).toInt() else 0
        percents.update { it + (i.id to part) }
        writableDatabase.execSQL("DELETE FROM place WHERE at < (SELECT at FROM place ORDER BY at DESC LIMIT 1 OFFSET 2000)")
    }
    /** How much of each video was watched on this phone, in percent. */
    val percents = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Int>>(emptyMap())
    fun readPercents() { percents.value = watched(2000).associate { it.id to it.watched } }
    fun place(id: String): Long = readableDatabase.rawQuery("SELECT position FROM place WHERE id=?", arrayOf(id)).use { if (it.moveToFirst()) it.getLong(0) else 0 }
    /** Watched on this phone, newest first. */
    fun watched(limit: Int = 200): List<Item> = readableDatabase.rawQuery("SELECT * FROM place ORDER BY at DESC LIMIT $limit", null).all { item().let { i -> val p = number("position"); i.copy(watched = if (p == 0L) 100 else if (i.durationMs > 0) (p * 100 / i.durationMs).toInt() else 0) } }
    fun forgetPlace(id: String?) { if (id == null) writableDatabase.delete("place", null, null) else writableDatabase.delete("place", "id=?", arrayOf(id)); percents.update { if (id == null) emptyMap() else it - id }; bump() }

    // --- Downloads ---

    private fun Cursor.saved() = Saved(item().copy(file = text("path")), number("state").toInt(), number("done"), number("total"), number("height").toInt(), text("path"), number("at"), text("problem"))
    fun files(): List<Saved> = readableDatabase.rawQuery("SELECT * FROM file ORDER BY at DESC", null).all { saved() }
    fun file(id: String): Saved? = readableDatabase.rawQuery("SELECT * FROM file WHERE id=?", arrayOf(id)).all { saved() }.firstOrNull()
    fun nextFile(): Saved? = readableDatabase.rawQuery("SELECT * FROM file WHERE state IN (0,1) ORDER BY at LIMIT 1", null).all { saved() }.firstOrNull()
    fun addFile(i: Item, height: Int) { writableDatabase.insertWithOnConflict("file", null, values(i).apply { put("state", Saved.WAITING); put("height", height); put("at", System.currentTimeMillis()) }, SQLiteDatabase.CONFLICT_REPLACE); bump() }
    fun setFile(id: String, state: Int, done: Long? = null, total: Long? = null, path: String? = null, height: Int? = null, problem: String? = null) {
        writableDatabase.update("file", ContentValues().apply { put("state", state); done?.let { put("done", it) }; total?.let { put("total", it) }; path?.let { put("path", it) }; height?.let { put("height", it) }; put("problem", problem) }, "id=?", arrayOf(id))
        bump()
    }
    /** The file was moved. False if the download was removed in the meantime. */
    fun moved(id: String, path: String): Boolean { val n = writableDatabase.update("file", ContentValues().apply { put("path", path) }, "id=? AND state=2", arrayOf(id)); bump(); return n > 0 }
    /** What the loader reports. False if the user paused or removed the download in the meantime: their choice wins. */
    fun loading(id: String, done: Long? = null, total: Long? = null, height: Int? = null): Boolean {
        val n = writableDatabase.update("file", ContentValues().apply { put("state", Saved.LOADING); done?.let { put("done", it) }; total?.let { put("total", it) }; height?.let { put("height", it) }; putNull("problem") }, "id=? AND state IN (0,1)", arrayOf(id))
        bump(); return n > 0
    }
    /** Back in the line, unless the user decided something else. */
    fun waitAgain(id: String) { writableDatabase.update("file", ContentValues().apply { put("state", Saved.WAITING) }, "id=? AND state=1", arrayOf(id)); bump() }
    fun dropFile(id: String) { writableDatabase.delete("file", "id=?", arrayOf(id)); bump() }

    // --- Channel pictures ---

    /** Null if nothing is known, and an empty text if the channel has no picture. */
    fun picture(channel: String): String? = readableDatabase.rawQuery("SELECT coalesce(picture,'') FROM known WHERE channel=? AND at>?", arrayOf(channel, "${System.currentTimeMillis() - 30 * 86_400_000L}")).use { if (it.moveToFirst()) it.getString(0) else null }
    fun setPicture(channel: String, url: String?) { writableDatabase.insertWithOnConflict("known", null, ContentValues().apply { put("channel", channel); put("picture", url); put("at", System.currentTimeMillis()) }, SQLiteDatabase.CONFLICT_REPLACE) }
    fun owner(video: String): String? = readableDatabase.rawQuery("SELECT channel FROM owner WHERE video=?", arrayOf(video)).use { if (it.moveToFirst()) it.getString(0) else null }
    fun setOwner(video: String, channel: String) { writableDatabase.insertWithOnConflict("owner", null, ContentValues().apply { put("video", video); put("channel", channel) }, SQLiteDatabase.CONFLICT_REPLACE) }
}
