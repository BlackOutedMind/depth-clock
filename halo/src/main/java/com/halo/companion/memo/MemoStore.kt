package com.halo.companion.memo

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Memo(
    val id: Long = 0,
    val created: Long,
    val picture: String? = null,
    val text: String,
    val title: String,
    val summary: String,
    val category: Category,
    val facts: List<Fact> = emptyList(),
    val note: String = "",
)

/** Everything saved, kept in the app's private storage. */
class MemoStore(private val context: Context) : SQLiteOpenHelper(context, "memos.db", null, 1) {
    private val pictures get() = File(context.filesDir, "pictures").apply { mkdirs() }

    fun pictureFile(name: String) = File(pictures, name)

    override fun onCreate(db: SQLiteDatabase) = db.execSQL(
        "CREATE TABLE memo (id INTEGER PRIMARY KEY AUTOINCREMENT, created INTEGER, picture TEXT, " +
            "text TEXT, title TEXT, summary TEXT, category TEXT, facts TEXT, note TEXT)",
    )

    override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) = Unit

    fun add(memo: Memo): Memo = memo.copy(id = writableDatabase.insertOrThrow("memo", null, values(memo)))

    fun update(memo: Memo) {
        writableDatabase.update("memo", values(memo), "id = ?", arrayOf(memo.id.toString()))
    }

    fun delete(memo: Memo) {
        writableDatabase.delete("memo", "id = ?", arrayOf(memo.id.toString()))
        memo.picture?.let { pictureFile(it).delete() }
    }

    fun get(id: Long): Memo? =
        readableDatabase.query("memo", null, "id = ?", arrayOf(id.toString()), null, null, null)
            .use { if (it.moveToFirst()) read(it) else null }

    /** Newest first. [search] matches the title, the captured text and the note. */
    fun list(search: String = "", category: Category? = null): List<Memo> {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()
        search.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { word ->
            where += "(title || ' ' || text || ' ' || note) LIKE ? ESCAPE '\\'"
            args += "%" + word.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        }
        if (category != null) {
            where += "category = ?"
            args += category.name
        }
        return readableDatabase.query(
            "memo", null, where.joinToString(" AND ").ifEmpty { null }, args.toTypedArray(),
            null, null, "created DESC, id DESC",
        ).use { cursor -> generateSequence { if (cursor.moveToNext()) read(cursor) else null }.toList() }
    }

    private fun values(memo: Memo) = ContentValues().apply {
        put("created", memo.created)
        put("picture", memo.picture)
        put("text", memo.text)
        put("title", memo.title)
        put("summary", memo.summary)
        put("category", memo.category.name)
        put("facts", JSONArray(memo.facts.map {
            JSONObject().put("type", it.type.name).put("value", it.value).put("time", it.time)
        }).toString())
        put("note", memo.note)
    }

    private fun read(c: Cursor): Memo {
        fun string(name: String) = c.getString(c.getColumnIndexOrThrow(name))
        val facts = JSONArray(string("facts"))
        return Memo(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            created = c.getLong(c.getColumnIndexOrThrow("created")),
            picture = string("picture"),
            text = string("text"),
            title = string("title"),
            summary = string("summary"),
            category = Category.valueOf(string("category")),
            facts = (0 until facts.length()).map {
                val fact = facts.getJSONObject(it)
                Fact(FactType.valueOf(fact.getString("type")), fact.getString("value"), fact.getLong("time"))
            },
            note = string("note"),
        )
    }
}
