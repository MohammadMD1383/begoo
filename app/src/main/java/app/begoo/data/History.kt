package app.begoo.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class HistoryItem(
    val id: Long,
    val text: String,
    val language: String,
    val app: String?,
    val createdAt: Long,
    val speechMillis: Long,
)

/** Past dictations, kept on the phone only. The newest [LIMIT] stay. */
class History(context: Context, private val scope: CoroutineScope) {
    private val db = object : SQLiteOpenHelper(context.applicationContext, "history.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE dictation (id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT NOT NULL, language TEXT NOT NULL, " +
                    "app TEXT, created_at INTEGER NOT NULL, speech_ms INTEGER NOT NULL)",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    private val io = Dispatchers.IO.limitedParallelism(1)
    private val _items = MutableStateFlow<List<HistoryItem>>(emptyList())

    /** Newest first. */
    val items: StateFlow<List<HistoryItem>> = _items

    init {
        scope.launch(io) { refresh() }
    }

    fun add(text: String, language: String, app: String?, speechMillis: Long) = write {
        insert("dictation", null, ContentValues().apply {
            put("text", text)
            put("language", language)
            put("app", app)
            put("created_at", System.currentTimeMillis())
            put("speech_ms", speechMillis)
        })
        execSQL("DELETE FROM dictation WHERE id NOT IN (SELECT id FROM dictation ORDER BY id DESC LIMIT $LIMIT)")
    }

    fun restore(item: HistoryItem) = write {
        insert("dictation", null, ContentValues().apply {
            put("id", item.id)
            put("text", item.text)
            put("language", item.language)
            put("app", item.app)
            put("created_at", item.createdAt)
            put("speech_ms", item.speechMillis)
        })
    }

    fun delete(id: Long) = write { delete("dictation", "id = ?", arrayOf(id.toString())) }

    fun clear() = write { delete("dictation", null, null) }

    private fun write(block: SQLiteDatabase.() -> Unit) {
        scope.launch(io) {
            db.writableDatabase.block()
            refresh()
        }
    }

    private fun refresh() {
        _items.value = db.readableDatabase.rawQuery(
            "SELECT id, text, language, app, created_at, speech_ms FROM dictation ORDER BY id DESC", null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    HistoryItem(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4), c.getLong(5)),
                )
            }
        }
    }

    private companion object {
        const val LIMIT = 500
    }
}
