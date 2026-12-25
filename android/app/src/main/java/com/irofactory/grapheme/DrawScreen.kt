package com.irofactory.grapheme

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke as Ink
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_WITH_PIECE = 40

/** Un resultado: el nodo, la forma reconocida (氵 para 水) y la confianza. */
private class Found(val node: Node, val glyph: String, val share: Double?)

/**
 * Dibujar para encontrar. Reconoce al levantar el dedo; si solo se recuerda una parte, las piezas
 * filtran los caracteres que la contienen.
 */
@Composable
fun DrawScreen(graph: Graph, lang: Lang, onBack: () -> Unit, onOpen: (Node) -> Unit) {
    val context = LocalContext.current.applicationContext
    val recognizer by produceState<Recognizer?>(null) {
        value = withContext(Dispatchers.Default) { Library.recognizer(context) }
    }
    // Trazos terminados, en 0..1 del lienzo; se conservan al volver de una ficha o girar la pantalla
    var strokes by rememberSaveable { mutableStateOf(listOf<DoubleArray>()) }
    var pieceGlyph by rememberSaveable { mutableStateOf<String?>(null) }
    var matches by remember { mutableStateOf(listOf<Match>()) }
    var rows by remember { mutableStateOf(listOf<Found>()) }

    LaunchedEffect(recognizer, strokes, pieceGlyph) {
        val r = recognizer ?: return@LaunchedEffect
        val piece = pieceGlyph?.let { graph.byGlyph[it] }
        val drawn = strokes
        val (best, found) = withContext(Dispatchers.Default) {
            val best = r.recognize(drawn)
            best to if (piece == null) {
                best.mapNotNull { m -> graph.byGlyph[m.node]?.let { Found(it, m.glyph, m.share) } }
            } else {
                withPiece(graph, r, drawn, best, piece)
            }
        }
        matches = best
        rows = found
    }
    fun change(next: List<DoubleArray>) {
        strokes = next
        pieceGlyph = null
    }

    val board = @Composable { side: Dp ->
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Board(strokes, side, "Lienzo para dibujar el carácter") { change(strokes + listOf(it)) }
            Row {
                TextButton({ change(strokes.dropLast(1)) }, enabled = strokes.isNotEmpty()) { Text("Deshacer") }
                TextButton({ change(emptyList()) }, enabled = strokes.isNotEmpty()) { Text("Borrar") }
            }
        }
    }
    val list = @Composable { modifier: Modifier ->
        Column(modifier) {
            val hint = when {
                recognizer == null -> "Preparando el identificador..."
                strokes.isEmpty() -> "Dibuja un carácter, o solo la parte que recuerdas."
                else -> null
            }
            if (hint != null) {
                Text(
                    hint,
                    Modifier.fillMaxWidth().padding(16.dp),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val pieces = remember(matches) { piecesFrom(graph, matches) }
            if (pieces.isNotEmpty()) {
                LazyRow(
                    Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item { Text("Que contenga", style = MaterialTheme.typography.bodyMedium) }
                    items(pieces, key = { it.glyph }) { p ->
                        FilterChip(
                            selected = pieceGlyph == p.glyph,
                            onClick = { pieceGlyph = if (pieceGlyph == p.glyph) null else p.glyph },
                            label = { Text(p.glyph, style = MaterialTheme.typography.titleLarge) },
                        )
                    }
                }
            }
            // Sin llaves: con ellas la lista seguiría al resultado anterior y escondería el mejor
            val scroll = rememberLazyListState()
            LaunchedEffect(rows) { scroll.scrollToItem(0) }
            LazyColumn(state = scroll) {
                items(rows) { f ->
                    val note = listOfNotNull(
                        "forma de ${f.node.glyph}".takeIf { f.glyph != f.node.glyph },
                        f.share?.takeIf { it >= 0.01 }?.let { "${Math.round(it * 100)} %" },
                    ).joinToString(" · ")
                    NodeRow(f.node, lang, note.ifEmpty { null }, onOpen, glyph = f.glyph)
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        IconAction(R.drawable.ic_back, "Volver", onBack)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth > maxHeight
            val side = if (wide) minOf(maxHeight - 56.dp, 360.dp) else minOf(maxWidth - 32.dp, maxHeight / 2, 360.dp)
            if (wide) {
                Row(Modifier.padding(start = 16.dp)) {
                    board(side)
                    list(Modifier.weight(1f))
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    board(side)
                    list(Modifier.widthIn(max = 600.dp))
                }
            }
        }
    }
}

private fun withPiece(graph: Graph, r: Recognizer, drawn: List<DoubleArray>, best: List<Match>, piece: Node): List<Found> {
    val owners = graph.usedIn(piece, Lang.ALL).map { it.node }.distinct()
    // Si lo dibujado es la pieza misma, parecerse a ella no ordena nada: van los más usados primero
    if (piece.glyph == best.firstOrNull()?.node) {
        return owners.sortedByDescending { maxOf(it.freqJa ?: 0, it.freqZh ?: 0) }.take(MAX_WITH_PIECE)
            .map { Found(it, it.glyph, null) }
    }
    return r.recognize(drawn, MAX_WITH_PIECE, owners.mapTo(HashSet()) { it.glyph })
        .map { Found(graph.byGlyph.getValue(it.node), it.glyph, null) }
}

/** El mejor candidato (quizá solo se dibujó esa parte) y las piezas de los dos primeros, sin trazos sueltos. */
private fun piecesFrom(graph: Graph, matches: List<Match>): List<Node> {
    val top = matches.take(2).mapNotNull { graph.byGlyph[it.node] }
    val pieces = top.take(1) + top.flatMap { n -> graph.componentsOf(n, Lang.ALL).map { it.node } }
    return pieces.distinct().filter { it.strokeCount != 1 && graph.usedIn(it, Lang.ALL).isNotEmpty() }.take(6)
}

/**
 * Hoja con guías. Sin [onStroke] solo muestra: [colors] pinta cada trazo y [numbered] marca en
 * qué orden van (y deja margen, porque los trazos de referencia llegan al borde).
 */
@Composable
internal fun Board(
    strokes: List<DoubleArray>,
    side: Dp,
    description: String,
    colors: List<Color>? = null,
    numbered: Boolean = false,
    onStroke: ((DoubleArray) -> Unit)? = null,
) {
    val current = remember { mutableStateListOf<Offset>() }
    val ink = MaterialTheme.colorScheme.onSurface
    val guide = MaterialTheme.colorScheme.outlineVariant
    val add by rememberUpdatedState(onStroke)
    val text = rememberTextMeasurer()
    val numberStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.primary)
    Canvas(
        Modifier.size(side).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface)
            .semantics { contentDescription = description }
            .pointerInput(onStroke != null) {
                if (onStroke == null) return@pointerInput
                awaitEachGesture {
                    val finger = awaitFirstDown()
                    finger.consume()
                    current.clear()
                    fun take(p: Offset) = current.add(Offset(p.x / size.width, p.y / size.height))
                    take(finger.position)
                    var lifted = false
                    while (!lifted) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == finger.id } ?: break
                        change.historical.forEach { take(it.position) }
                        take(change.position)
                        change.consume()
                        lifted = !change.pressed
                    }
                    val points = current.toList()
                    current.clear()
                    if (lifted && points.distinct().size > 1) {
                        add?.invoke(DoubleArray(points.size * 2) { i -> (if (i % 2 == 0) points[i / 2].x else points[i / 2].y).toDouble() })
                    }
                }
            },
    ) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
        drawLine(guide, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1.dp.toPx(), pathEffect = dash)
        drawLine(guide, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.dp.toPx(), pathEffect = dash)
        val margin = if (numbered) 0.12f else 0f
        fun at(p: Offset) = Offset((margin + p.x * (1 - 2 * margin)) * size.width, (margin + p.y * (1 - 2 * margin)) * size.height)
        val width = (side / 50).toPx()
        fun line(points: List<Offset>, color: Color) {
            if (points.isEmpty()) return
            val path = Path()
            at(points[0]).let { path.moveTo(it.x, it.y) }
            points.forEach { p -> at(p).let { path.lineTo(it.x, it.y) } }
            drawPath(path, color, style = Ink(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        strokes.forEachIndexed { i, s ->
            line(List(s.size / 2) { Offset(s[2 * it].toFloat(), s[2 * it + 1].toFloat()) }, colors?.getOrNull(i) ?: ink)
        }
        line(current, ink)
        if (numbered) {
            strokes.forEachIndexed { i, s ->
                val number = text.measure("${i + 1}", numberStyle)
                val start = at(Offset(s[0].toFloat(), s[1].toFloat()))
                // Detrás del inicio, según hacia dónde avanza: dos trazos que nacen juntos no enciman su número
                val k = 2 * min(3, s.size / 2 - 1)
                val ahead = at(Offset(s[k].toFloat(), s[k + 1].toFloat())) - start
                val center = start - ahead * (number.size.height * 0.6f / max(ahead.getDistance(), 1f))
                val x = (center.x - number.size.width / 2).coerceIn(0f, size.width - number.size.width)
                val y = (center.y - number.size.height / 2).coerceIn(0f, size.height - number.size.height)
                drawText(number, topLeft = Offset(x, y))
            }
        }
    }
}
