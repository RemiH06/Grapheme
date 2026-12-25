package com.irofactory.grapheme

import java.io.File
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Los casos salen de frontend/scripts/tracing-cases.mjs. */
class TracingTest {
    private val library = StrokeLibrary(File("../../backend/app/data/strokes.json").readText())

    @Test fun `califica el trazado igual que la web`() {
        val cases = JSONArray(File("src/test/resources/tracing_cases.json").readText())
        assertTrue(cases.length() > 150)
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val name = "caso $i, ${c.getString("glyph")} ${c.getString("kind")}"
            val drawn = c.getJSONArray("strokes").let { s ->
                List(s.length()) { k -> s.getJSONArray(k).let { a -> DoubleArray(a.length()) { a.getDouble(it) } } }
            }
            val score = scoreTracing(drawn, library.of(c.getString("glyph"))!!)
            assertEquals(name, c.getInt("overall"), score.overall)
            assertEquals(name, c.getJSONArray("perStroke").let { a -> List(a.length()) { a.getInt(it) } }, score.perStroke)
        }
    }

    @Test fun `encuentra los trazos de cada glifo`() {
        assertEquals(4, library.of("水")!!.size)
        assertEquals(1, library.of("一")!!.size)
        assertNull(library.of("𠂉"))
        assertNull(library.of("no existe"))
    }

    @Test fun `sin dibujo la calificación es cero`() {
        assertEquals(0, scoreTracing(emptyList(), library.of("水")!!).overall)
    }
}
