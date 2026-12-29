package com.pennywise.app

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.pennywise.core.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

data class Tx(
    val id: Long = 0,
    val at: Long,
    val source: String,
    val rawText: String,
    val money: Money,
    val direction: Direction,
    val counterparty: String?,
    val category: String,
    val alsoFrom: String? = null,
)

data class Review(val id: Long, val at: Long, val source: String, val title: String, val text: String)

/** All storage: one SQLite file in the app's private folder. Call from a background thread. */
class Ledger private constructor(context: Context) : SQLiteOpenHelper(context, "ledger.db", null, 1) {
    /** Goes up on every write, so screens know when to reload. */
    val version = MutableStateFlow(0)

    override fun onCreate(db: SQLiteDatabase) {
        // `deleted` and `done` rows stay for a while so a notification that is still
        // showing isn't captured again after you remove it here.
        db.execSQL(
            """CREATE TABLE tx(id INTEGER PRIMARY KEY, at INTEGER NOT NULL, source TEXT NOT NULL, raw TEXT NOT NULL,
               minor INTEGER NOT NULL, currency TEXT NOT NULL, direction TEXT NOT NULL, counterparty TEXT,
               category TEXT NOT NULL, also_from TEXT, deleted INTEGER NOT NULL DEFAULT 0,
               seen_minor INTEGER NOT NULL, seen_currency TEXT NOT NULL, seen_direction TEXT NOT NULL, seen_name TEXT)""",
        )
        db.execSQL("CREATE INDEX tx_at ON tx(at)")
        db.execSQL(
            """CREATE TABLE review(id INTEGER PRIMARY KEY, at INTEGER NOT NULL, source TEXT NOT NULL,
               title TEXT NOT NULL, text TEXT NOT NULL, done INTEGER NOT NULL DEFAULT 0)""",
        )
        db.execSQL("CREATE TABLE learned(key TEXT PRIMARY KEY, category TEXT NOT NULL)")
        db.execSQL("CREATE TABLE tracked(package TEXT PRIMARY KEY)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    override fun onConfigure(db: SQLiteDatabase) {
        // Overwrites deleted text on disk. This PRAGMA returns a row, which execSQL would reject.
        db.rawQuery("PRAGMA secure_delete = ON", null).use { it.moveToFirst() }
    }

    private fun changed() = version.update { it + 1 }

    // --- Capture ---

    fun capture(source: String, kind: SourceKind, title: String, text: String, at: Long) {
        val raw = "$title\n$text".trim()
        when (val result = AlertParser.parse(Alert(kind, title, text))) {
            ParseResult.Ignored -> return
            ParseResult.NeedsReview -> addReview(source, title, text, at)
            is ParseResult.Transaction -> addCaptured(source, raw, at, result)
        }
    }

    private fun addCaptured(source: String, raw: String, at: Long, found: ParseResult.Transaction) {
        val seen = Seen(source, raw, at, found.money, found.direction, found.counterparty)
        val window = 15 * 60_000L
        // Compare with what the alert originally said, so editing an entry doesn't let its duplicate in.
        val match = readableDatabase.rawQuery(
            "SELECT * FROM tx WHERE at BETWEEN ? AND ? ORDER BY at DESC",
            arrayOf("${at - window}", "${at + window}"),
        ).rows { c ->
            Triple(
                c.long("id"),
                Seen(
                    c.string("source"), c.string("raw"), c.long("at"),
                    Money(c.long("seen_minor"), c.string("seen_currency")),
                    Direction.valueOf(c.string("seen_direction")), c.stringOrNull("seen_name"),
                ),
                c.stringOrNull("also_from"),
            )
        }.firstOrNull { (_, old, alsoFrom) ->
            // Once a second app has matched a payment, its next alert is a different payment,
            // unless it is the same alert being re-read.
            Duplicates.same(old, seen) && (old.source == source || alsoFrom == null || alsoFrom == source + "|" + raw)
        }
        if (match != null) {
            val (id, old, alsoFrom) = match
            if (old.source != source && alsoFrom == null) {
                val values = ContentValues().apply { put("also_from", "$source|$raw") }
                if (old.counterparty == null && found.counterparty != null) {
                    values.put("seen_name", found.counterparty)
                    writableDatabase.execSQL(
                        "UPDATE tx SET counterparty = ?, category = ? WHERE id = ? AND counterparty IS NULL AND category = ?",
                        arrayOf<Any?>(
                            found.counterparty, Categories.suggest(found.counterparty, found.direction, learned()),
                            id, Categories.suggest(null, found.direction),
                        ),
                    )
                }
                writableDatabase.update("tx", values, "id = ?", arrayOf("$id"))
                changed()
            }
            return
        }
        val category = Categories.suggest(found.counterparty, found.direction, learned())
        insert(Tx(0, at, source, raw, found.money, found.direction, found.counterparty, category))
        changed()
    }

    private fun addReview(source: String, title: String, text: String, at: Long) {
        val known = readableDatabase.rawQuery(
            "SELECT 1 FROM review WHERE source = ? AND title = ? AND text = ? AND ABS(at - ?) <= 60000",
            arrayOf(source, title, text, "$at"),
        ).use { it.moveToFirst() }
        if (known) return
        writableDatabase.insertOrThrow("review", null, ContentValues().apply {
            put("at", at); put("source", source); put("title", title); put("text", text)
        })
        changed()
    }

    // --- Transactions ---

    fun between(from: Long, until: Long): List<Tx> = query("at >= ? AND at < ?", "$from", "$until")

    fun everything(): List<Tx> = query("1 = 1")

    private fun query(where: String, vararg args: String): List<Tx> =
        readableDatabase.rawQuery("SELECT * FROM tx WHERE deleted = 0 AND $where ORDER BY at DESC, id DESC", args).rows { c ->
            Tx(
                c.long("id"), c.long("at"), c.string("source"), c.string("raw"),
                Money(c.long("minor"), c.string("currency")), Direction.valueOf(c.string("direction")),
                c.stringOrNull("counterparty"), c.string("category"),
                c.stringOrNull("also_from")?.substringBefore('|'),
            )
        }

    /** Saves an entry the user added or edited, and remembers their category for next time. */
    fun save(tx: Tx, fromReview: Long? = null) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (tx.id == 0L) insert(tx) else db.update("tx", userValues(tx), "id = ?", arrayOf("${tx.id}"))
            if (fromReview != null) finishReview(fromReview)
            val name = tx.counterparty
            if (name != null && Categories.suggest(name, tx.direction, learned()) != tx.category) {
                db.insertWithOnConflict("learned", null, ContentValues().apply {
                    put("key", Categories.key(name, tx.direction)); put("category", tx.category)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changed()
    }

    fun delete(id: Long) {
        writableDatabase.update("tx", ContentValues().apply { put("deleted", 1) }, "id = ?", arrayOf("$id"))
        changed()
    }

    private fun insert(tx: Tx) {
        writableDatabase.insertOrThrow("tx", null, userValues(tx).apply {
            put("source", tx.source); put("raw", tx.rawText)
            put("seen_minor", tx.money.minor); put("seen_currency", tx.money.currency)
            put("seen_direction", tx.direction.name); put("seen_name", tx.counterparty)
        })
    }

    private fun userValues(tx: Tx) = ContentValues().apply {
        put("at", tx.at); put("minor", tx.money.minor); put("currency", tx.money.currency)
        put("direction", tx.direction.name); put("counterparty", tx.counterparty); put("category", tx.category)
    }

    private fun learned(): Map<String, String> =
        readableDatabase.rawQuery("SELECT * FROM learned", null).rows { it.string("key") to it.string("category") }.toMap()

    // --- Review ---

    fun reviews(): List<Review> =
        readableDatabase.rawQuery("SELECT * FROM review WHERE done = 0 ORDER BY at DESC", null).rows {
            Review(it.long("id"), it.long("at"), it.string("source"), it.string("title"), it.string("text"))
        }

    fun dismissReview(id: Long) {
        finishReview(id)
        changed()
    }

    private fun finishReview(id: Long) {
        writableDatabase.update("review", ContentValues().apply { put("done", 1) }, "id = ?", arrayOf("$id"))
    }

    // --- Settings ---

    fun tracked(): Set<String> =
        readableDatabase.rawQuery("SELECT package FROM tracked", null).rows { it.string("package") }.toSet()

    fun isTracked(pkg: String): Boolean =
        readableDatabase.rawQuery("SELECT 1 FROM tracked WHERE package = ?", arrayOf(pkg)).use { it.moveToFirst() }

    fun setTracked(pkg: String, on: Boolean) {
        if (on) {
            writableDatabase.insertWithOnConflict(
                "tracked", null, ContentValues().apply { put("package", pkg) }, SQLiteDatabase.CONFLICT_IGNORE,
            )
        } else {
            writableDatabase.delete("tracked", "package = ?", arrayOf(pkg))
        }
        changed()
    }

    /** Erases entries that were removed more than 30 days ago for good. */
    fun purge() {
        val cutoff = arrayOf("${System.currentTimeMillis() - 30L * 24 * 3_600_000}")
        writableDatabase.delete("tx", "deleted = 1 AND at < ?", cutoff)
        writableDatabase.delete("review", "done = 1 AND at < ?", cutoff)
    }

    fun eraseAll() {
        listOf("tx", "review", "learned").forEach { writableDatabase.delete(it, null, null) }
        changed()
    }

    companion object {
        const val MANUAL = "manual"

        @Volatile private var instance: Ledger? = null

        fun get(context: Context): Ledger = instance ?: synchronized(this) {
            instance ?: Ledger(context.applicationContext).also { instance = it }
        }
    }
}

private fun <T> Cursor.rows(read: (Cursor) -> T): List<T> = use { c -> buildList { while (c.moveToNext()) add(read(c)) } }
private fun Cursor.long(name: String) = getLong(getColumnIndexOrThrow(name))
private fun Cursor.string(name: String): String = getString(getColumnIndexOrThrow(name))
private fun Cursor.stringOrNull(name: String): String? = getString(getColumnIndexOrThrow(name))
