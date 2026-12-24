package com.irofactory.grapheme

import java.text.Normalizer

private val LATIN_MARKS = Regex("[\\u0300-\\u036f]")
private val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")

/**
 * Deja la consulta y los datos en la misma forma: sin mayúsculas, "he" encuentra "hé",
 * "カワ" encuentra "かわ" y "ひとつ" encuentra "ひと.つ". El dakuten no se toca: か y が son distintos.
 */
internal fun normalize(s: String): String {
    val bare = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(LATIN_MARKS, "")
    return buildString {
        for (c in Normalizer.normalize(bare, Normalizer.Form.NFC)) when (c) {
            '.', '-' -> Unit
            in 'ァ'..'ヶ' -> append(c - 0x60)
            else -> append(c)
        }
    }.trim()
}

class SearchIndex(private val graph: Graph) {
    private class Entry(val node: Node) {
        val readings = listOfNotNull(node.onyomi, node.kunyomi, node.pinyin)
            .flatMap { it.split(',') }.map(::normalize)
        val meaning = normalize(node.meaning.orEmpty())
        val words = meaning.split(SEPARATORS)
        val frequency = maxOf(node.freqJa ?: 0, node.freqZh ?: 0)
    }

    private val entries = graph.nodes.map(::Entry)

    fun search(query: String, limit: Int = 60): List<Node> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()

        // Un carácter, una variante o una palabra pegada (河川): cada uno de sus caracteres
        val direct = query.codePoints().toArray().map { String(Character.toChars(it)) }.distinct()
            .flatMap { g -> listOfNotNull(graph.byGlyph[g]) + graph.nodes.filter { g in it.variants } }

        val ranked = entries.mapNotNull { e -> rank(e, q)?.let { it to e } }
            .sortedWith(compareBy<Pair<Int, Entry>> { it.first }.thenByDescending { it.second.frequency })
            .map { it.second.node }
        return (direct + ranked).distinct().take(limit)
    }

    /** Menor es mejor; null si no coincide. */
    private fun rank(e: Entry, q: String): Int? = when {
        q in e.readings || e.meaning == q -> 0
        q in e.words -> 1
        e.words.any { it.startsWith(q) } || e.readings.any { it.startsWith(q) } -> 2
        q in e.meaning || e.readings.any { q in it } -> 3
        else -> null
    }
}
