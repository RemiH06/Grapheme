package com.irofactory.grapheme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Seal = RoundedCornerShape(10.dp)

@Composable
fun SearchScreen(
    library: Library,
    lang: Lang,
    onLang: (Lang) -> Unit,
    onOpen: (Node) -> Unit,
    onDraw: () -> Unit,
    onAbout: () -> Unit,
    actions: @Composable () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val hits = remember(query, library) { library.index.search(query) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                shape = Seal,
                label = { Text("Carácter, lectura o significado") },
                trailingIcon = {
                    if (query.isNotEmpty()) IconAction(R.drawable.ic_close, "Borrar búsqueda") { query = "" }
                },
            )
            IconAction(R.drawable.ic_draw, "Encontrar por dibujo", onDraw)
            IconAction(R.drawable.ic_info, "Acerca de Grapheme", onAbout)
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Lang.entries.forEachIndexed { i, option ->
                SegmentedButton(
                    selected = option == lang,
                    onClick = { onLang(option) },
                    shape = SegmentedButtonDefaults.itemShape(i, Lang.entries.size),
                    label = { Text(option.label) },
                )
            }
        }
        when {
            query.isBlank() -> RadicalIndex(library.graph, lang, onOpen, actions)
            hits.isEmpty() -> Text(
                "Nada coincide con «${query.trim()}». Los significados están en inglés.",
                Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(hits, key = { it.glyph }) { NodeRow(it, lang, note = null, onOpen) }
            }
        }
    }
}

/** Sin búsqueda se ve el índice de radicales por trazos, como al abrir un diccionario de papel. */
@Composable
private fun RadicalIndex(graph: Graph, lang: Lang, onOpen: (Node) -> Unit, actions: @Composable () -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(52.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "actions", span = { GridItemSpan(maxLineSpan) }) { actions() }
        graph.radicalsByStrokes.forEach { (strokes, radicals) ->
            item(key = strokes, span = { GridItemSpan(maxLineSpan) }) {
                SectionTitle(if (strokes == 1) "1 trazo" else "$strokes trazos")
            }
            items(radicals, key = { it.glyph }) { r ->
                Box(
                    Modifier.height(52.dp).clip(Seal).background(MaterialTheme.colorScheme.surface)
                        .clickable(onClickLabel = r.meaning) { onOpen(r) },
                    contentAlignment = Alignment.Center,
                ) { Glyph(r, lang, 26.sp) }
            }
        }
    }
}

@Composable
fun DetailScreen(
    graph: Graph,
    store: Store,
    node: Node,
    lang: Lang,
    onBack: () -> Unit,
    onOpen: (Node) -> Unit,
    onSpeak: () -> Unit,
) {
    val components = remember(node, lang) { graph.componentsOf(node, lang) }
    val usedIn = remember(node, lang) { graph.usedIn(node, lang) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            IconAction(R.drawable.ic_back, "Volver", onBack)
            Row {
                if (node.hasReading) IconAction(R.drawable.ic_sound, "Leer en voz alta", onSpeak)
                val studying = store.inStudy(node.glyph)
                IconAction(
                    if (studying) R.drawable.ic_star_on else R.drawable.ic_star,
                    if (studying) "Quitar del repaso" else "Agregar al repaso",
                ) { store.setInStudy(node.glyph, !studying) }
            }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Header(node, lang) }
            item { Facts(node, lang) }
            item { NoteEditor(store, node) }
            links("Se compone de", components, lang, onOpen)
            if (usedIn.isEmpty()) {
                item { SectionTitle("Nada más lo usa como pieza", Modifier.padding(horizontal = 16.dp)) }
            } else {
                links("Aparece en", usedIn, lang, onOpen)
            }
        }
    }
}

private fun LazyListScope.links(title: String, links: List<Link>, lang: Lang, onOpen: (Node) -> Unit) {
    if (links.isEmpty()) return
    item { SectionTitle("$title (${links.size})", Modifier.padding(horizontal = 16.dp)) }
    // Sin key: 林 lleva 木 dos veces
    items(links) {
        val note = when (it.role) {
            "sem" -> "significado"
            "phon" -> "sonido"
            else -> null
        }
        NodeRow(it.node, lang, note, onOpen)
    }
}

@Composable
private fun Header(node: Node, lang: Lang) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(112.dp).clip(Seal).background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            SelectionContainer { Glyph(node, lang, 72.sp, MaterialTheme.colorScheme.onPrimary) }
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(
                node.meaning ?: "Sin significado registrado",
                Modifier.semantics { heading() },
                style = if ((node.meaning?.length ?: 0) > 40) {
                    MaterialTheme.typography.titleMedium
                } else {
                    MaterialTheme.typography.headlineSmall
                },
            )
            Text(
                kindLine(node),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CATEGORIES[node.category]?.let { category ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val color = if (isSystemInDarkTheme()) category.dark else category.light
                    Box(Modifier.size(10.dp).background(color, CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(category.label, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

private fun kindLine(n: Node): String = when (n.kind) {
    Kind.RADICAL -> listOfNotNull(
        "Radical",
        n.strokeCount?.let { if (it == 1) "1 trazo" else "$it trazos" },
        "también se usa solo".takeIf { n.isCharacter },
    ).joinToString(" · ")
    Kind.COMPOUND -> when {
        "ja" in n.langs && "zh" in n.langs -> "Kanji y hanzi"
        "ja" in n.langs -> "Kanji"
        "zh" in n.langs -> "Hanzi"
        else -> "Carácter compuesto"
    }
    Kind.EXTRA -> "Componente fuera de la lista de radicales"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Facts(node: Node, lang: Lang) {
    val showJa = lang != Lang.ZH
    val showZh = lang != Lang.JA
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (showJa) Fact("On'yomi", node.onyomi, "ja-JP")
        if (showJa) Fact("Kun'yomi", node.kunyomi, "ja-JP")
        if (showZh) Fact("Pinyin", node.pinyin)
        val levels = listOfNotNull(
            node.jlpt?.takeIf { showJa }?.let { "JLPT $it" },
            node.hsk?.takeIf { showZh }?.let { if (it == 7) "HSK 7-9" else "HSK $it" },
        )
        Fact("Nivel", levels.joinToString(" · ").ifEmpty { null })
        Fact("Trazo base", node.strokeTypeName, "zh-CN")
        if (showJa) Frequency("Uso en japonés", node.freqJa)
        if (showZh) Frequency("Uso en chino", node.freqZh)
        if (node.variants.isNotEmpty()) {
            FlowRow(verticalArrangement = Arrangement.Center) {
                Label("Variantes")
                Text(node.variants.joinToString("  "), fontSize = 22.sp)
            }
        }
    }
}

@Composable
private fun Label(text: String) = Text(
    text,
    Modifier.width(116.dp),
    style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun Fact(label: String, value: String?, localeTag: String? = null) {
    if (value == null) return
    Row {
        Label(label)
        SelectionContainer {
            Text(value, style = MaterialTheme.typography.bodyLarge.copy(localeList = localeTag?.let { LocaleList(it) }))
        }
    }
}

@Composable
private fun Frequency(label: String, percent: Int?) {
    if (percent == null) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(label)
        LinearProgressIndicator(
            progress = { percent / 100f },
            modifier = Modifier.weight(1f),
            trackColor = MaterialTheme.colorScheme.outlineVariant,
            drawStopIndicator = {},
        )
        Text("$percent %", Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun NodeRow(node: Node, lang: Lang, note: String?, onOpen: (Node) -> Unit, glyph: String = node.glyph) {
    Row(
        Modifier.fillMaxWidth().clickable { onOpen(node) }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(48.dp).clip(Seal).background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) { Glyph(node, lang, 28.sp, glyph = glyph) }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                node.meaning ?: "Sin significado registrado",
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val readings = node.readings(lang)
            if (readings.isNotEmpty()) {
                Text(
                    readings,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (note != null) {
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun Glyph(
    node: Node,
    lang: Lang,
    size: TextUnit,
    color: Color = MaterialTheme.colorScheme.onSurface,
    glyph: String = node.glyph,
) =
    Text(glyph, color = color, style = TextStyle(fontSize = size, localeList = LocaleList(node.localeTag(lang))))

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(top = 20.dp, bottom = 6.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall,
    fontWeight = FontWeight.Bold,
)

@Composable
internal fun IconAction(icon: Int, description: String, onClick: () -> Unit) = IconButton(onClick) {
    Icon(painterResource(icon), description, tint = MaterialTheme.colorScheme.onBackground)
}

private class Source(val name: String, val use: String, val license: String, val url: String)

private val SOURCES = listOf(
    Source(
        "KanjiVG", "Trazos y piezas de los caracteres japoneses. © Ulrich Apel. Datos adaptados.",
        "CC BY-SA 3.0", "https://github.com/KanjiVG/kanjivg",
    ),
    Source(
        "makemeahanzi", "Piezas y trazos de los caracteres chinos. Deriva de Unihan, CJKlib y las fuentes de Arphic Technology. Datos adaptados.",
        "LGPL-3.0 y Arphic Public License", "https://github.com/skishore/makemeahanzi",
    ),
    Source(
        "KANJIDIC", "Lecturas, significados y frecuencia de los kanji. © Electronic Dictionary Research and Development Group. Datos adaptados.",
        "CC BY-SA 4.0", "https://www.edrdg.org/wiki/index.php/KANJIDIC_Project",
    ),
    Source(
        "kanji-data", "KANJIDIC en JSON, con los niveles JLPT de Jonathan Waller.",
        "MIT", "https://github.com/davidluzgouveia/kanji-data",
    ),
    Source(
        "chinese-hsk-and-frequency-lists", "Hanzi HSK 3.0, pinyin y frecuencia.",
        "MIT y CC BY-SA 4.0", "https://github.com/alyssabedard/chinese-hsk-and-frequency-lists",
    ),
)

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val links = LocalUriHandler.current
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(4.dp)) { IconAction(R.drawable.ic_back, "Volver", onBack) }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp)) {
            Text("Grapheme", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text("Hecho por RemLam. Código bajo AGPL-3.0. Funciona sin conexión. Solo se conecta a tu propio servidor, y solo si pones su dirección en Sincronizar.")
            SectionTitle("De dónde salen los datos")
            SOURCES.forEach { s ->
                Column(
                    Modifier.fillMaxWidth()
                        .clickable(onClickLabel = "Abrir su página") { runCatching { links.openUri(s.url) } }
                        .padding(vertical = 10.dp),
                ) {
                    Text(s.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                    Text(s.use, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        s.license,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
            }
        }
    }
}
