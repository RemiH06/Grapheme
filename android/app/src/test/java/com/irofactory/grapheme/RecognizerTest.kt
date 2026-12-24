package com.irofactory.grapheme

import java.io.File
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Los casos salen de frontend/scripts/recognizer-cases.mjs: la app debe responder lo mismo que la web. */
class RecognizerTest {
    private val recognizer = Recognizer.parse(File("../../backend/app/data/recognizer.json").readText())
    private val cases = JSONArray(File("src/test/resources/recognizer_cases.json").readText())

    private fun strokes(case: Int): List<DoubleArray> {
        val s = cases.getJSONObject(case).getJSONArray("strokes")
        return List(s.length()) { i -> s.getJSONArray(i).let { a -> DoubleArray(a.length()) { a.getDouble(it) } } }
    }

    @Test fun `reconoce igual que la web`() {
        assertTrue(cases.length() >= 30)
        for (i in 0 until cases.length()) {
            val expected = cases.getJSONObject(i).getJSONArray("nodes").let { n -> List(n.length()) { n.getString(it) } }
            val found = recognizer.recognize(strokes(i))
            assertEquals("caso $i", expected, found.map { it.node })
            assertEquals("caso $i", cases.getJSONObject(i).getDouble("share"), found[0].share, 0.002)
        }
    }

    @Test fun `con filtro solo responde esos nodos`() {
        val only = setOf("水", "火", "木")
        assertEquals(only, recognizer.recognize(strokes(5), 8, only).mapTo(HashSet()) { it.node })
    }

    @Test fun `sin trazos o con un punto no truena`() {
        assertTrue(recognizer.recognize(emptyList()).isEmpty())
        assertEquals(8, recognizer.recognize(listOf(doubleArrayOf(0.5, 0.5))).size)
    }
}
