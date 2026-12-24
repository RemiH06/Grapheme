package com.irofactory.grapheme

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.mutableStateMapOf
import java.time.LocalDate

/**
 * Notas y repasos del teléfono. Son pocas filas, así que viven en memoria (Compose se entera de
 * los cambios) y cada una se guarda en SQLite al cambiar. Se usa solo desde el hilo principal.
 */
class Store private constructor(context: Context) : SQLiteOpenHelper(context, "grapheme.db", null, 1) {
    private val noteMap = mutableStateMapOf<String, Note>()
    private val cardMap = mutableStateMapOf<String, Card>()

    /** Incluyen lo borrado, que la sincronización necesita. */
    val notes: Map<String, Note> get() = noteMap
    val cards: Map<String, Card> get() = cardMap

    init {
        readableDatabase.rawQuery("SELECT glyph, text, changed_at FROM notes", null).forEachRow {
            noteMap[it.getString(0)] = Note(it.getString(0), it.getString(1), it.getLong(2))
        }
        readableDatabase.rawQuery(
            "SELECT glyph, ease, interval_days, reps, next_review, last_reviewed, added_at, deleted, changed_at FROM srs",
            null,
        ).forEachRow {
            cardMap[it.getString(0)] = Card(
                it.getString(0), it.getDouble(1), it.getDouble(2), it.getInt(3), it.getString(4),
                it.getString(5), it.getString(6), it.getInt(7) != 0, it.getLong(8),
            )
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE notes (glyph TEXT PRIMARY KEY, text TEXT NOT NULL, changed_at INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE srs (glyph TEXT PRIMARY KEY, ease REAL NOT NULL, interval_days REAL NOT NULL, " +
                "reps INTEGER NOT NULL, next_review TEXT NOT NULL, last_reviewed TEXT, added_at TEXT NOT NULL, " +
                "deleted INTEGER NOT NULL, changed_at INTEGER NOT NULL)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun noteText(glyph: String) = noteMap[glyph]?.text.orEmpty()

    fun setNote(glyph: String, text: String) {
        val old = noteMap[glyph]
        if (text != old?.text.orEmpty()) put(Note(glyph, text, stamp(old?.changedAt ?: 0)))
    }

    fun inStudy(glyph: String) = cardMap[glyph]?.deleted == false

    /** Volver a agregar una tarjeta conserva el progreso que tenía. */
    fun setInStudy(glyph: String, wanted: Boolean) {
        val old = cardMap[glyph]
        when {
            old != null -> put(old.copy(deleted = !wanted, changedAt = stamp(old.changedAt)))
            wanted -> put(Card.new(glyph, LocalDate.now()))
        }
    }

    fun review(glyph: String, grade: Grade) {
        cardMap[glyph]?.let { put(it.reviewed(grade, LocalDate.now())) }
    }

    /** Guarda lo que regresó el servidor, todo o nada. */
    fun apply(notes: Collection<Note>, cards: Collection<Card>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            notes.forEach { save(db, it) }
            cards.forEach { save(db, it) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notes.forEach { noteMap[it.glyph] = it }
        cards.forEach { cardMap[it.glyph] = it }
    }

    private fun put(note: Note) {
        save(writableDatabase, note)
        noteMap[note.glyph] = note
    }

    private fun put(card: Card) {
        save(writableDatabase, card)
        cardMap[card.glyph] = card
    }

    private fun save(db: SQLiteDatabase, n: Note) = db.save("notes") {
        put("glyph", n.glyph)
        put("text", n.text)
        put("changed_at", n.changedAt)
    }

    private fun save(db: SQLiteDatabase, c: Card) = db.save("srs") {
        put("glyph", c.glyph)
        put("ease", c.ease)
        put("interval_days", c.interval)
        put("reps", c.reps)
        put("next_review", c.nextReview)
        put("last_reviewed", c.lastReviewed)
        put("added_at", c.addedAt)
        put("deleted", c.deleted)
        put("changed_at", c.changedAt)
    }

    // OrThrow: si no se pudo guardar, no debe parecer que sí
    private fun SQLiteDatabase.save(table: String, fill: ContentValues.() -> Unit) {
        replaceOrThrow(table, null, ContentValues().apply(fill))
    }

    companion object {
        private var instance: Store? = null

        fun get(context: Context): Store =
            instance ?: Store(context.applicationContext).also { instance = it }
    }
}

private inline fun Cursor.forEachRow(use: (Cursor) -> Unit) = use { while (moveToNext()) use(this) }
