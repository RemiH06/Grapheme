package com.irofactory.grapheme

import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import org.json.JSONArray

// Puerto de frontend/src/utils/recognizer.js: ahí se explica el método. Mismos pesos y mismos
// resultados, comprobado con los casos de RecognizerTest. Un cambio aquí va también allá.

private const val GRID = 8
private const val SIGNED = 8
private const val CHANNELS = 12
private const val FEATURES = GRID * GRID * CHANNELS
private const val DIRECTION_WEIGHT = 0.12
private const val STROKE_POINTS = 8
private const val SHORTLIST = 80
private const val REVERSED_PENALTY = 0.05
private val BLUR = doubleArrayOf(0.25, 0.5, 0.25)

/** Un trazo: x0, y0, x1, y1... */
typealias Stroke = DoubleArray

private val Stroke.points get() = size / 2

/** Recorre puntos a distancia pareja a lo largo del trazo, con su dirección. */
private inline fun resample(s: Stroke, step: Double, emit: (x: Double, y: Double, angle: Double) -> Unit) {
    var px = s[0]
    var py = s[1]
    var next = step / 2
    var any = false
    for (i in 1 until s.points) {
        val dx = s[2 * i] - px
        val dy = s[2 * i + 1] - py
        val len = hypot(dx, dy)
        if (len < 1e-9) continue
        val angle = atan2(dy, dx)
        while (next <= len) {
            emit(px + dx * next / len, py + dy * next / len, angle)
            any = true
            next += step
        }
        next -= len
        px = s[2 * i]
        py = s[2 * i + 1]
    }
    if (!any) {
        val x = s[s.size - 2]
        val y = s[s.size - 1]
        emit((s[0] + x) / 2, (s[1] + y) / 2, atan2(y - s[1], x - s[0]))
    }
}

private fun normalize(strokes: List<Stroke>): List<Stroke> {
    var total = 0.0
    var mx = 0.0
    var my = 0.0
    fun eachSegment(use: (x: Double, y: Double, w: Double, dx: Double, dy: Double) -> Unit) {
        for (s in strokes) {
            if (s.points == 1) use(s[0], s[1], 1e-3, 0.0, 0.0)
            for (i in 1 until s.points) {
                val dx = s[2 * i] - s[2 * i - 2]
                val dy = s[2 * i + 1] - s[2 * i - 1]
                use((s[2 * i] + s[2 * i - 2]) / 2, (s[2 * i + 1] + s[2 * i - 1]) / 2, hypot(dx, dy) + 1e-6, dx, dy)
            }
        }
    }
    eachSegment { x, y, w, _, _ ->
        total += w
        mx += x * w
        my += y * w
    }
    mx /= total
    my /= total
    var vx = 0.0
    var vy = 0.0
    eachSegment { x, y, w, dx, dy ->
        vx += w * ((x - mx) * (x - mx) + dx * dx / 12)
        vy += w * ((y - my) * (y - my) + dy * dy / 12)
    }
    val sx = sqrt(vx / total)
    val sy = sqrt(vy / total)
    val big = max(sx, sy).let { if (it == 0.0) 1.0 else it }
    val ratio = sqrt(sin(PI / 2 * (min(sx, sy) / big)))
    val kBig = 1 / (4 * big)
    val kSmall = min(2 / big, ratio / (4 * max(min(sx, sy), 1e-6 * big)))
    val kx = if (sx >= sy) kBig else kSmall
    val ky = if (sy >= sx) kBig else kSmall
    return strokes.map { s ->
        DoubleArray(s.size) { i -> if (i % 2 == 0) (s[i] - mx) * kx + 0.5 else (s[i] - my) * ky + 0.5 }
    }
}

private fun shapeFeature(strokes: List<Stroke>): FloatArray {
    val raw = DoubleArray(FEATURES)
    for (s in strokes) resample(s, 0.03) { x, y, angle ->
        val gx = (x * GRID - 0.5).coerceIn(0.0, GRID - 1.001)
        val gy = (y * GRID - 0.5).coerceIn(0.0, GRID - 1.001)
        val ix = gx.toInt()
        val iy = gy.toInt()
        val fx = gx - ix
        val fy = gy - iy
        val d = (angle / (2 * PI) + 1) * SIGNED % SIGNED
        val d0 = d.toInt()
        val fd = d - d0
        for (cy in 0..1) for (cx in 0..1) {
            val w = (if (cx == 1) fx else 1 - fx) * (if (cy == 1) fy else 1 - fy)
            val cell = ((iy + cy) * GRID + ix + cx) * CHANNELS
            for (k in 0..1) {
                val dir = (d0 + k) % SIGNED
                val v = w * (if (k == 1) fd else 1 - fd)
                raw[cell + dir] += v
                raw[cell + SIGNED + dir % 4] += v
            }
        }
    }
    val out = DoubleArray(FEATURES)
    var norm = 0.0
    for (y in 0 until GRID) for (x in 0 until GRID) {
        val cell = (y * GRID + x) * CHANNELS
        for (j in -1..1) for (i in -1..1) {
            if (x + i !in 0 until GRID || y + j !in 0 until GRID) continue
            val w = BLUR[i + 1] * BLUR[j + 1]
            val from = ((y + j) * GRID + x + i) * CHANNELS
            for (c in 0 until CHANNELS) out[cell + c] += w * raw[from + c]
        }
        for (c in 0 until CHANNELS) {
            out[cell + c] = sqrt(out[cell + c])
            norm += out[cell + c] * out[cell + c]
        }
    }
    norm = sqrt(norm).let { if (it == 0.0) 1.0 else it }
    return FloatArray(FEATURES) { (out[it] / norm).toFloat() }
}

/** Nube de puntos (x, y y dirección, 4 valores por punto); [owner] dice de qué trazo salió cada uno. */
private class Cloud(strokes: List<Stroke>, step: Double) {
    val size: Int
    val data: DoubleArray
    val owner: IntArray

    init {
        var values = DoubleArray(256)
        var owners = IntArray(64)
        var n = 0
        strokes.forEachIndexed { i, s ->
            resample(s, step) { x, y, a ->
                if (n == owners.size) {
                    values = values.copyOf(values.size * 2)
                    owners = owners.copyOf(owners.size * 2)
                }
                values[4 * n] = x
                values[4 * n + 1] = y
                values[4 * n + 2] = DIRECTION_WEIGHT * cos(2 * a)
                values[4 * n + 3] = DIRECTION_WEIGHT * sin(2 * a)
                owners[n++] = i
            }
        }
        size = n
        data = values.copyOf(4 * n)
        owner = owners.copyOf(n)
    }
}

private class Nearest(a: Cloud, b: Cloud) {
    val which = IntArray(a.size)
    val mean: Double
    val worst: Double

    init {
        var sum = 0.0
        var top = 0.0
        val p = a.data
        val q = b.data
        for (i in 0 until a.size) {
            var best = Double.POSITIVE_INFINITY
            for (j in 0 until b.size) {
                val d0 = p[4 * i] - q[4 * j]
                val d1 = p[4 * i + 1] - q[4 * j + 1]
                val d2 = p[4 * i + 2] - q[4 * j + 2]
                val d3 = p[4 * i + 3] - q[4 * j + 3]
                val d = d0 * d0 + d1 * d1 + d2 * d2 + d3 * d3
                if (d < best) {
                    best = d
                    which[i] = j
                }
            }
            val dist = sqrt(best)
            sum += dist
            top = max(top, dist)
        }
        mean = sum / a.size
        worst = top
    }
}

private fun strokeKey(s: Stroke): DoubleArray {
    val acc = DoubleArray(s.points)
    for (i in 1 until s.points) acc[i] = acc[i - 1] + hypot(s[2 * i] - s[2 * i - 2], s[2 * i + 1] - s[2 * i - 1])
    val out = DoubleArray(2 * STROKE_POINTS)
    var j = 1
    for (k in 0 until STROKE_POINTS) {
        val t = acc.last() * k / (STROKE_POINTS - 1)
        while (j < s.points - 1 && acc[j] < t) j++
        val a = j - 1
        val b = if (j < s.points) j else a
        val span = acc[b] - acc[a]
        val f = if (span > 0) (t - acc[a]) / span else 0.0
        out[2 * k] = s[2 * a] + (s[2 * b] - s[2 * a]) * f
        out[2 * k + 1] = s[2 * a + 1] + (s[2 * b + 1] - s[2 * a + 1]) * f
    }
    return out
}

private fun strokeDistance(a: DoubleArray, b: DoubleArray): Double {
    var forward = 0.0
    var backward = 0.0
    for (i in 0 until STROKE_POINTS) {
        val r = STROKE_POINTS - 1 - i
        forward += hypot(a[2 * i] - b[2 * i], a[2 * i + 1] - b[2 * i + 1])
        backward += hypot(a[2 * i] - b[2 * r], a[2 * i + 1] - b[2 * r + 1])
    }
    return min(forward / STROKE_POINTS, backward / STROKE_POINTS + REVERSED_PENALTY)
}

/** Emparejamiento de costo mínimo (método húngaro). Filas <= columnas. */
private fun assign(cost: Array<DoubleArray>): IntArray {
    val n = cost.size
    val m = cost[0].size
    val u = DoubleArray(n + 1)
    val v = DoubleArray(m + 1)
    val row = IntArray(m + 1)
    val way = IntArray(m + 1)
    for (i in 1..n) {
        row[0] = i
        var j0 = 0
        val best = DoubleArray(m + 1) { Double.POSITIVE_INFINITY }
        val used = BooleanArray(m + 1)
        do {
            used[j0] = true
            val i0 = row[j0]
            var delta = Double.POSITIVE_INFINITY
            var j1 = 0
            for (j in 1..m) {
                if (used[j]) continue
                val c = cost[i0 - 1][j - 1] - u[i0] - v[j]
                if (c < best[j]) {
                    best[j] = c
                    way[j] = j0
                }
                if (best[j] < delta) {
                    delta = best[j]
                    j1 = j
                }
            }
            for (j in 0..m) {
                if (used[j]) {
                    u[row[j]] += delta
                    v[j] -= delta
                } else {
                    best[j] -= delta
                }
            }
            j0 = j1
        } while (row[j0] != 0)
        do {
            row[j0] = row[way[j0]]
            j0 = way[j0]
        } while (j0 != 0)
    }
    val out = IntArray(n)
    for (j in 1..m) if (row[j] != 0) out[row[j] - 1] = j - 1
    return out
}

private class Drawing(raw: List<Stroke>) {
    val strokes = normalize(raw)
    val shape = shapeFeature(strokes)
    val cloud = Cloud(strokes, 0.07)
    val keys = strokes.map(::strokeKey)
}

private class Piece(val strokes: IntArray, whole: Drawing) {
    val cloud by lazy { Cloud(normalize(strokes.map { whole.strokes[it] }), 0.1) }
}

private class Template(val glyph: String, val node: String, val drawing: Drawing, val pieces: List<Piece>)

/** [glyph] es la forma reconocida (氵) y [node] el nodo al que lleva (水); [share] reparte la confianza, de 0 a 1. */
class Match(val node: String, val glyph: String, val share: Double)

class Recognizer private constructor(private val templates: List<Template>) {

    /** Los nodos que más se parecen a lo dibujado. Con [only], busca solo entre esos nodos. */
    fun recognize(strokes: List<Stroke>, topK: Int = 8, only: Set<String>? = null): List<Match> {
        val drawn = strokes.filter { it.isNotEmpty() }
        val pool = if (only == null) templates else templates.filter { it.node in only }
        if (drawn.isEmpty() || pool.isEmpty()) return emptyList()
        val query = Drawing(drawn)
        val shapes = DoubleArray(pool.size) { i ->
            val t = pool[i].drawing.shape
            var dot = 0.0
            for (k in 0 until FEATURES) dot += query.shape[k] * t[k]
            dot
        }
        val shortlist = pool.indices.sortedByDescending { shapes[it] }.take(SHORTLIST)
        val scores = DoubleArray(shortlist.size)
        IntStream.range(0, shortlist.size).parallel().forEach { i ->
            scores[i] = compare(query, pool[shortlist[i]], shapes[shortlist[i]])
        }
        val ranked = shortlist.indices.sortedByDescending { scores[it] }.distinctBy { pool[shortlist[it]].node }
        val weights = ranked.map { exp(scores[it] - scores[ranked[0]]) }
        val total = weights.sum()
        return ranked.take(topK).mapIndexed { i, k ->
            pool[shortlist[k]].let { Match(it.node, it.glyph, weights[i] / total) }
        }
    }

    private fun compare(query: Drawing, template: Template, shape: Double): Double {
        val real = template.drawing
        val there = Nearest(query.cloud, real.cloud)
        val back = Nearest(real.cloud, query.cloud)
        val chamfer = (there.mean + back.mean) / 2

        val n = query.keys.size
        val m = real.keys.size
        val (few, many) = if (n > m) real.keys to query.keys else query.keys to real.keys
        val cost = Array(few.size) { i -> DoubleArray(many.size) { j -> strokeDistance(few[i], many[j]) } }
        val to = assign(cost)
        val strokeMean = to.indices.sumOf { cost[it][to[it]] } / few.size

        var sum = 0.0
        var weight = 0
        for (piece in template.pieces) {
            val part = drawnPart(query, real, piece.strokes, if (n == m) to else null, there)
            val d = if (part.isEmpty()) {
                0.3
            } else {
                val own = Cloud(normalize(part), 0.1)
                (Nearest(own, piece.cloud).mean + Nearest(piece.cloud, own).mean) / 2
            }
            sum += d * piece.strokes.size
            weight += piece.strokes.size
        }
        return 198 * shape - 596 * chamfer - 31 * back.worst - 167 * strokeMean -
            29 * (abs(n - m).toDouble() / max(n, m)) -
            117 * (if (weight > 0) sum / weight else chamfer * 1.15)
    }

    /** Qué trazos dibujados forman la pieza. Si vienen ligados, decide la mayoría de sus puntos. */
    private fun drawnPart(query: Drawing, real: Drawing, wanted: IntArray, realOf: IntArray?, there: Nearest): List<Stroke> {
        if (realOf != null) return query.strokes.filterIndexed { i, _ -> realOf[i] in wanted }
        val inside = IntArray(query.strokes.size)
        val total = IntArray(query.strokes.size)
        for (i in 0 until query.cloud.size) {
            val stroke = query.cloud.owner[i]
            total[stroke]++
            if (real.cloud.owner[there.which[i]] in wanted) inside[stroke]++
        }
        return query.strokes.filterIndexed { i, _ -> inside[i] * 2 > total[i] }
    }

    companion object {
        /** Lee recognizer.json (ver data/build_recognizer.py). Tarda: llamar fuera del hilo principal. */
        fun parse(json: String): Recognizer {
            val root = JSONArray(json)
            val rows = List(root.length()) { root.getJSONArray(it) }
            return Recognizer(rows.parallelStream().map(::template).toList())
        }

        private fun template(row: JSONArray): Template {
            val strokes = row.getJSONArray(2)
            val drawing = Drawing(
                List(strokes.length()) { i ->
                    strokes.getJSONArray(i).let { s -> DoubleArray(s.length()) { s.getInt(it).toDouble() } }
                },
            )
            val pieces = row.getJSONArray(3)
            return Template(
                row.getString(0),
                row.getString(1),
                drawing,
                List(pieces.length()) { i ->
                    val idx = pieces.getJSONArray(i).getJSONArray(1)
                    Piece(IntArray(idx.length()) { idx.getInt(it) }, drawing)
                },
            )
        }
    }
}
