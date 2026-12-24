package com.irofactory.grapheme

import java.io.File
import java.time.LocalDate
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyTest {
    private fun cases(name: String) = JSONArray(File("src/test/resources/$name.json").readText())
        .let { a -> List(a.length()) { a.getJSONArray(it) } }

    /** Los casos salen de backend/tests/test_api.py. */
    @Test fun `agenda los repasos igual que el servidor`() {
        val cases = cases("schedule_cases")
        assertEquals(1024, cases.size)
        for (c in cases) {
            val grades = c.getJSONArray(0)
            var s = Schedule(DEFAULT_EASE, 0.0, 0)
            for (i in 0 until grades.length()) s = schedule(s.ease, s.interval, s.reps, Grade.entries[grades.getInt(i)])
            assertEquals("$grades", c.getDouble(1), s.ease, 0.0)
            assertEquals("$grades", c.getDouble(2), s.interval, 0.0)
            assertEquals("$grades", c.getInt(3), s.reps)
            assertEquals("$grades", c.getLong(4), s.days)
        }
    }

    /** Los casos salen de frontend/scripts/quiz-cases.mjs. */
    @Test fun `califica el significado igual que la web`() {
        val cases = cases("quiz_cases")
        assertTrue(cases.size > 300)
        for (c in cases) {
            val meaning = if (c.isNull(1)) null else c.getString(1)
            assertEquals("$c", c.getBoolean(2), checkMeaning(c.getString(0), meaning))
        }
    }

    @Test fun `una tarjeta calificada deja de estar pendiente hoy`() {
        val today = LocalDate.of(2027, 4, 30)
        val card = Card.new("木", today)
        assertTrue(card.isDue(today))
        for (grade in Grade.entries) {
            val next = card.reviewed(grade, today)
            assertFalse(next.isDue(today))
            assertTrue(next.isDue(LocalDate.of(2027, 5, 1)))
            assertTrue(next.changedAt > card.changedAt)
        }
        assertFalse(card.copy(deleted = true).isDue(today))
    }

    @Test fun `lo que se manda se lee igual de vuelta`() {
        val note = Note("木", "línea 1\n«comillas» \"y\" 𠂉", 1_789_898_400_000)
        val cards = listOf(Card.new("木", LocalDate.of(2026, 12, 24)), Card.new("𠂉", LocalDate.of(2026, 1, 2)).reviewed(Grade.HARD, LocalDate.of(2026, 1, 2)))
        // El servidor regresa deleted como 0 o 1
        val json = Snapshot(mapOf("木" to note), cards.associateBy { it.glyph }).toJson().replace("\"deleted\":false", "\"deleted\":0")
        val back = Snapshot.parse(json)
        assertEquals(listOf(note), back.notes.values.toList())
        assertEquals(cards.toSet(), back.cards.values.toSet())
    }

    @Test fun `lo editado mientras viajaba no se pisa`() {
        val sent = mapOf("木" to "a", "火" to "a", "水" to "a")
        val current = mapOf("木" to "editada", "火" to "a", "水" to "a", "金" to "nueva")
        val merged = mapOf("木" to "servidor 木", "火" to "servidor 火", "水" to "a", "土" to "servidor 土", "金" to "servidor 金")
        assertEquals(listOf("servidor 火", "servidor 土"), toApply(sent, current, merged))
    }
}
