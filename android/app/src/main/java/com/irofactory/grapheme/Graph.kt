package com.irofactory.grapheme

import org.json.JSONArray
import org.json.JSONObject

enum class Kind { RADICAL, COMPOUND, EXTRA }

/** Filtro de idioma, igual que en la web. */
enum class Lang(val label: String) { ALL("Ambos"), JA("日本語"), ZH("中文") }

class Node(
    val id: String,
    val glyph: String,
    val kind: Kind,
    val category: String?,
    val meaning: String?,
    val onyomi: String?,
    val kunyomi: String?,
    val pinyin: String?,
    val jlpt: String?,
    val hsk: Int?,
    val freqJa: Int?,
    val freqZh: Int?,
    val strokeCount: Int?,
    val strokeTypeName: String?,
    val variants: List<String>,
    val langs: List<String>,
    val isCharacter: Boolean,
) {
    val hasJa get() = onyomi != null || kunyomi != null || jlpt != null
    val hasZh get() = pinyin != null || hsk != null
    val hasReading get() = onyomi != null || kunyomi != null || pinyin != null

    /** Oculta lo exclusivo del otro idioma; lo compartido y lo que no tiene idioma siempre se ve. */
    fun matches(lang: Lang): Boolean = when {
        lang == Lang.ALL -> true
        kind == Kind.COMPOUND -> (if (lang == Lang.JA) "ja" else "zh") in langs
        hasJa == hasZh -> true
        else -> if (lang == Lang.JA) hasJa else hasZh
    }

    /** Idioma en el que se lee y se dibuja: 直 o 骨 cambian de forma entre Japón y China. */
    fun localeTag(lang: Lang): String = when {
        hasJa && hasZh -> if (lang == Lang.ZH) "zh-CN" else "ja-JP"
        hasZh -> "zh-CN"
        else -> "ja-JP"
    }

    fun readings(lang: Lang): String = listOfNotNull(
        onyomi.takeIf { lang != Lang.ZH },
        kunyomi.takeIf { lang != Lang.ZH },
        pinyin.takeIf { lang != Lang.JA },
    ).joinToString(" · ")
}

/** Conexión vista desde un nodo: [node] es su pieza o algo que lo contiene. [role] es null si no aporta nada. */
class Link(val node: Node, val role: String?)

class Graph(val nodes: List<Node>, edges: List<Triple<String, String, String>>) {
    /** Los glifos no se repiten, así que sirven de clave; los id cambian al regenerar el grafo. */
    val byGlyph: Map<String, Node> = nodes.associateBy { it.glyph }

    private val pieces = HashMap<String, MutableList<Link>>()
    private val owners = HashMap<String, MutableList<Link>>()

    init {
        val byId = nodes.associateBy { it.id }
        for ((from, to, role) in edges) {
            val piece = byId.getValue(from)
            val owner = byId.getValue(to)
            // Un trazo suelto o la pieza de un radical no aporta ni significado ni sonido, aunque el dato diga "sem"
            val shown = role.takeIf { owner.kind == Kind.COMPOUND && piece.strokeCount != 1 }
            pieces.getOrPut(to) { mutableListOf() }.add(Link(piece, shown))
            owners.getOrPut(from) { mutableListOf() }.add(Link(owner, shown))
        }
        for (links in pieces.values + owners.values) links.sortByDescending { degree(it.node) }
    }

    private fun degree(n: Node) = (pieces[n.id]?.size ?: 0) + (owners[n.id]?.size ?: 0)

    fun componentsOf(n: Node, lang: Lang) = pieces[n.id].orEmpty().filter { it.node.matches(lang) }

    fun usedIn(n: Node, lang: Lang) = owners[n.id].orEmpty().filter { it.node.matches(lang) }

    /** Índice de radicales por número de trazos, como en un diccionario de papel. */
    val radicalsByStrokes: Map<Int, List<Node>> =
        nodes.filter { it.kind == Kind.RADICAL }.groupBy { it.strokeCount ?: 0 }.toSortedMap()

    companion object {
        fun parse(json: String): Graph {
            val root = JSONObject(json)
            val nodes = root.getJSONArray("radicals").objects().map { it.toNode(Kind.RADICAL) } +
                root.getJSONArray("characters").objects().map { it.toNode(Kind.COMPOUND) } +
                root.getJSONArray("extras").objects().map { it.toNode(Kind.EXTRA) }
            val edges = root.getJSONArray("edges").objects()
                .map { Triple(it.getString("from"), it.getString("to"), it.getString("role")) }
            return Graph(nodes, edges)
        }
    }
}

private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

private fun JSONArray?.strings() = if (this == null) emptyList() else List(length()) { getString(it) }

// En Android optString devuelve el texto "null" cuando el valor es null
private fun JSONObject.text(key: String) = if (isNull(key)) null else getString(key).ifBlank { null }

private fun JSONObject.int(key: String) = if (isNull(key)) null else getDouble(key).toInt()

private fun JSONObject.toNode(kind: Kind) = Node(
    id = getString("id"),
    glyph = getString("glyph"),
    kind = kind,
    category = text("category"),
    meaning = text("meaning"),
    onyomi = text("onyomi"),
    kunyomi = text("kunyomi"),
    pinyin = text("pinyin"),
    jlpt = text("jlpt"),
    hsk = int("hsk"),
    freqJa = int("freqJa"),
    freqZh = int("freqZh"),
    strokeCount = int("strokeCount"),
    strokeTypeName = text("strokeTypeName"),
    variants = optJSONArray("variants").strings(),
    langs = optJSONArray("langs").strings(),
    isCharacter = optBoolean("isCharacter"),
)
