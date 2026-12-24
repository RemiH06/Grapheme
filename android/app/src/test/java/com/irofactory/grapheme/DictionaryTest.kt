package com.irofactory.grapheme

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Corre contra el mismo graph_data.json que va en el APK. */
class DictionaryTest {
    private fun first(q: String) = index.search(q).firstOrNull()?.glyph
    private fun glyphs(q: String) = index.search(q).map { it.glyph }

    @Test fun `lee todo el grafo`() {
        assertEquals(graph.nodes.size, graph.byGlyph.size)
        assertEquals(graph.nodes.count { it.kind == Kind.RADICAL }, graph.radicalsByStrokes.values.sumOf { it.size })
        assertFalse("un null del JSON se leyó como texto", graph.nodes.any { it.pinyin == "null" || it.meaning == "null" })
    }

    @Test fun `una variante lleva a su radical`() = assertEquals("馬", first("马"))

    @Test fun `el significado exacto va primero`() = assertEquals("水", first("water"))

    @Test fun `encuentra pinyin con y sin tono`() {
        assertTrue("河" in glyphs("hé"))
        assertTrue("河" in glyphs("he"))
    }

    @Test fun `encuentra lecturas en hiragana, katakana y sin el punto de okurigana`() {
        assertTrue("河" in glyphs("かわ"))
        assertTrue("河" in glyphs("カワ"))
        assertEquals("一", first("ひとつ"))
    }

    @Test fun `el dakuten distingue lecturas`() = assertFalse(normalize("か") == normalize("が"))

    @Test fun `una palabra pegada da sus caracteres`() = assertEquals(listOf("河", "川"), glyphs("河川").take(2))

    @Test fun `sin coincidencias no inventa`() {
        assertTrue(glyphs("zzzz").isEmpty())
        assertTrue(glyphs("  ").isEmpty())
    }

    @Test fun `de un compuesto se llega a su pieza y de regreso`() {
        val river = graph.byGlyph.getValue("河")
        val water = graph.componentsOf(river, Lang.ALL).first { it.node.glyph == "水" }.node
        assertTrue(graph.usedIn(water, Lang.ALL).any { it.node === river })
    }

    @Test fun `el filtro oculta lo exclusivo del otro idioma`() {
        val water = graph.byGlyph.getValue("水")
        val clean = "浄" // solo japonés
        assertTrue(graph.usedIn(water, Lang.JA).any { it.node.glyph == clean })
        assertFalse(graph.usedIn(water, Lang.ZH).any { it.node.glyph == clean })
    }

    private companion object {
        val graph = Graph.parse(File("../../backend/app/data/graph_data.json").readText())
        val index = SearchIndex(graph)
    }
}
