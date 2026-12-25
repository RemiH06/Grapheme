package com.irofactory.grapheme

import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import org.json.JSONArray

// Puerto de scoreTracing() en frontend/src/utils/strokeMatch.js, donde se explican los valores.
// TracingTest exige los mismos resultados: un cambio aquí va también allá.

private const val POINTS = 12
private const val DIST_FOR_ZERO_SCORE = 0.32
private const val SKIP_COST = 0.22

/** Trazos reales de strokes.json. El archivo pesa 7.6 MB: en vez de leerlo todo se busca cada glifo en el texto. */
class StrokeLibrary(private val json: String) {
    /** En orden de escritura y en un cuadrado de 0 a 1, o null si no hay datos de ese glifo. */
    fun of(glyph: String): List<Stroke>? {
        val key = "\"$glyph\":"
        val at = json.indexOf(key)
        if (at < 0) return null
        val start = at + key.length
        val end = json.indexOf("]]]", start) + 3
        val strokes = JSONArray(json.substring(start, end))
        return List(strokes.length()) { i ->
            val points = strokes.getJSONArray(i)
            DoubleArray(points.length() * 2) { points.getJSONArray(it / 2).getDouble(it % 2) }
        }
    }
}

/** [overall] y [perStroke] van de 0 a 100; un trazo de sobra vale 0. */
class TracingScore(val overall: Int, val perStroke: List<Int>)

private fun resample(s: Stroke): Stroke {
    val n = s.size / 2
    val lengths = DoubleArray(n - 1) { hypot(s[2 * it + 2] - s[2 * it], s[2 * it + 3] - s[2 * it + 1]) }
    val total = lengths.sum()
    val out = DoubleArray(2 * POINTS)
    fun put(k: Int, x: Double, y: Double) {
        out[2 * k] = x
        out[2 * k + 1] = y
    }
    if (total == 0.0) {
        for (k in 0 until POINTS) put(k, s[0], s[1])
        return out
    }
    put(0, s[0], s[1])
    val step = total / (POINTS - 1)
    var i = 0
    var walked = 0.0
    for (k in 1 until POINTS - 1) {
        val target = k * step
        while (i < lengths.size && walked + lengths[i] < target) walked += lengths[i++]
        if (i >= lengths.size) {
            put(k, s[2 * n - 2], s[2 * n - 1])
            continue
        }
        val f = if (lengths[i] > 0) (target - walked) / lengths[i] else 0.0
        put(k, s[2 * i] + (s[2 * i + 2] - s[2 * i]) * f, s[2 * i + 1] + (s[2 * i + 3] - s[2 * i + 1]) * f)
    }
    put(POINTS - 1, s[2 * n - 2], s[2 * n - 1])
    return out
}

private fun normalize(strokes: List<Stroke>): List<Stroke> {
    var minX = Double.POSITIVE_INFINITY
    var maxX = Double.NEGATIVE_INFINITY
    var minY = Double.POSITIVE_INFINITY
    var maxY = Double.NEGATIVE_INFINITY
    for (s in strokes) for (i in s.indices step 2) {
        minX = min(minX, s[i])
        maxX = max(maxX, s[i])
        minY = min(minY, s[i + 1])
        maxY = max(maxY, s[i + 1])
    }
    val span = max(maxX - minX, maxY - minY).let { if (it == 0.0) 1.0 else it }
    val cx = (minX + maxX) / 2
    val cy = (minY + maxY) / 2
    return strokes.map { s ->
        val r = resample(s)
        DoubleArray(r.size) { (r[it] - (if (it % 2 == 0) cx else cy)) / span + 0.5 }
    }
}

/** Empezar un trazo por el otro extremo no cuenta como error. */
private fun distance(a: Stroke, b: Stroke): Double {
    var forward = 0.0
    var backward = 0.0
    for (i in 0 until POINTS) {
        val r = POINTS - 1 - i
        forward += hypot(a[2 * i] - b[2 * i], a[2 * i + 1] - b[2 * i + 1])
        backward += hypot(a[2 * i] - b[2 * r], a[2 * i + 1] - b[2 * r + 1])
    }
    return min(forward / POINTS, backward / POINTS)
}

// Como Math.round de JS: los empates van hacia arriba
private fun roundUp(x: Double) = floor(x + 0.5).toInt()

/**
 * Califica un trazado contra los trazos reales. Importa el orden: los trazos se alinean sin
 * reordenarlos, pero uno partido o faltante no arruina la comparación de los que siguen.
 */
fun scoreTracing(raw: List<Stroke>, reference: List<Stroke>): TracingScore {
    val drawn = normalize(raw.filter { it.size > 2 })
    val n = drawn.size
    val m = reference.size
    val d = Array(n) { i -> DoubleArray(m) { j -> distance(drawn[i], reference[j]) } }
    val cost = Array(n + 1) { i -> DoubleArray(m + 1) { j -> if (j == 0) i * SKIP_COST else if (i == 0) j * SKIP_COST else 0.0 } }
    for (i in 1..n) for (j in 1..m) {
        cost[i][j] = min(
            cost[i - 1][j - 1] + d[i - 1][j - 1],
            min(cost[i - 1][j] + SKIP_COST, cost[i][j - 1] + SKIP_COST),
        )
    }
    val perStroke = IntArray(n)
    var sum = 0.0
    var matched = 0
    var i = n
    var j = m
    while (i > 0 || j > 0) {
        if (i > 0 && j > 0 && cost[i][j] == cost[i - 1][j - 1] + d[i - 1][j - 1]) {
            i--
            j--
            perStroke[i] = max(0, roundUp(100 * (1 - d[i][j] / DIST_FOR_ZERO_SCORE)))
            sum += perStroke[i]
            matched++
        } else if (i > 0 && cost[i][j] == cost[i - 1][j] + SKIP_COST) {
            i--
        } else {
            j--
        }
    }
    // De sobra y faltantes; un trazo en mal orden es uno de cada uno
    val penalty = min(40, (n + m - 2 * matched) * 15)
    val base = if (matched > 0) sum / matched else 0.0
    return TracingScore(max(0, roundUp(base - penalty)), perStroke.toList())
}
