package com.irofactory.grapheme

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

/** Accesos de la pantalla inicial: repaso pendiente, notas y sincronización. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeActions(store: Store, syncer: Syncer, onStudy: () -> Unit, onNotes: () -> Unit, onSync: () -> Unit) {
    val today = LocalDate.now()
    val due = store.cards.values.count { it.isDue(today) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onStudy) { Text(if (due == 0) "Repaso al día" else "Repasar ($due)") }
        OutlinedButton(onNotes) { Text("Notas") }
        OutlinedButton(onSync) {
            Text(
                when {
                    syncer.url.isEmpty() -> "Sincronizar"
                    syncer.state == Syncer.State.RUNNING -> "Sincronizando..."
                    syncer.state == Syncer.State.OK -> "Sincronizado"
                    else -> "Sin sincronizar"
                },
            )
        }
    }
}

/** Repaso de hoy, con las mismas técnicas que la web: mostrar la respuesta o escribir el significado. */
@Composable
fun StudyScreen(
    graph: Graph,
    store: Store,
    lang: Lang,
    typing: Boolean,
    onTyping: (Boolean) -> Unit,
    onBack: () -> Unit,
    onSpeak: (Node) -> Unit,
    onFinished: () -> Unit,
) {
    val today = LocalDate.now()
    val queue = rememberSaveable {
        store.cards.values.filter { it.isDue(today) && it.glyph in graph.byGlyph }.map { it.glyph }.shuffled()
    }
    // Calificar una tarjeta la saca de las pendientes; también si se repasó en otro lado mientras tanto
    val left = queue.filter { store.cards[it]?.isDue(today) == true }
    val node = left.firstOrNull()?.let { graph.byGlyph.getValue(it) }
    LaunchedEffect(node == null) { if (node == null && queue.isNotEmpty()) onFinished() }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(R.drawable.ic_back, "Volver", onBack)
            if (node != null) {
                Text("${queue.size - left.size + 1} de ${queue.size}", Modifier.weight(1f), textAlign = TextAlign.Center)
                if (node.hasReading) {
                    IconAction(R.drawable.ic_sound, "Leer en voz alta") { onSpeak(node) }
                } else {
                    Box(Modifier.size(48.dp))
                }
            }
        }
        if (node == null) {
            Text(
                when {
                    queue.isEmpty() -> "Nada pendiente por hoy. Para agregar un carácter, abre su ficha y toca la estrella."
                    queue.size == 1 -> "Terminaste el repaso de hoy: 1 tarjeta."
                    else -> "Terminaste el repaso de hoy: ${queue.size} tarjetas."
                },
                Modifier.fillMaxWidth().padding(24.dp),
                textAlign = TextAlign.Center,
            )
            return
        }
        var revealed by rememberSaveable(node.glyph) { mutableStateOf(false) }
        var answer by rememberSaveable(node.glyph) { mutableStateOf("") }
        var answered by rememberSaveable(node.glyph) { mutableStateOf(false) }

        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = 360.dp).fillMaxWidth()) {
                listOf("Mostrar", "Escribir").forEachIndexed { i, label ->
                    SegmentedButton(
                        selected = typing == (i == 1),
                        onClick = { onTyping(i == 1) },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                        label = { Text(label) },
                    )
                }
            }
            Box(
                Modifier.size(168.dp).clip(Seal).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) { Glyph(node, lang, 108.sp, MaterialTheme.colorScheme.onPrimary) }

            if (!revealed && typing) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(node.glyph) { focus.requestFocus() }
                OutlinedTextField(
                    value = answer,
                    onValueChange = { answer = it },
                    modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth().focusRequester(focus),
                    singleLine = true,
                    shape = Seal,
                    label = { Text("Significado en inglés") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions {
                        answered = true
                        revealed = true
                    },
                )
            }
            if (revealed) {
                if (answered) {
                    val right = checkMeaning(answer, node.meaning)
                    Text(
                        if (right) "Correcto" else "Escribiste: «${answer.ifBlank { "(vacío)" }}»",
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (right) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    node.meaning ?: "Sin significado registrado",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Facts(node, lang)
            }
        }
        if (!revealed) {
            Button(
                {
                    answered = typing
                    revealed = true
                },
                Modifier.fillMaxWidth().padding(16.dp),
            ) { Text(if (typing) "Comprobar" else "Mostrar respuesta") }
        } else {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Grade.entries.forEach { grade ->
                    OutlinedButton(
                        { store.review(node.glyph, grade) },
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) { Text(grade.label, maxLines = 1) }
                }
            }
        }
    }
}

/** Nota personal de una ficha. */
@Composable
fun NoteEditor(store: Store, node: Node) = OutlinedTextField(
    value = store.noteText(node.glyph),
    onValueChange = { store.setNote(node.glyph, it) }, // se guarda en cada tecla: no hay nada que perder al salir
    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    shape = Seal,
    label = { Text("Nota personal") },
    minLines = 2,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
)

@Composable
fun NotesScreen(graph: Graph, store: Store, lang: Lang, onBack: () -> Unit, onOpen: (Node) -> Unit) {
    val rows = store.notes.values.filter { it.text.isNotBlank() }.sortedByDescending { it.changedAt }
        .mapNotNull { note -> graph.byGlyph[note.glyph]?.let { it to note.text } }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(4.dp)) { IconAction(R.drawable.ic_back, "Volver", onBack) }
        if (rows.isEmpty()) {
            Text(
                "Todavía no tienes notas. Se escriben en la ficha de cada carácter.",
                Modifier.fillMaxWidth().padding(24.dp),
                textAlign = TextAlign.Center,
            )
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(rows, key = { it.first.glyph }) { (node, text) ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(node) }.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(48.dp).clip(Seal).background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center,
                    ) { Glyph(node, lang, 28.sp) }
                    Column {
                        Text(text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        node.meaning?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SyncScreen(syncer: Syncer, onBack: () -> Unit) {
    var address by rememberSaveable { mutableStateOf(syncer.url) }
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun go() {
        focus.clearFocus()
        keyboard?.hide() // tapa el resultado
        syncer.setServer(address)
        address = syncer.url
        syncer.start()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.padding(4.dp)) { IconAction(R.drawable.ic_back, "Volver", onBack) }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                "Tus notas y repasos viven en este teléfono. Si tienes tu propio servidor de Grapheme, " +
                    "escribe su dirección para verlos también en la web.",
            )
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = Seal,
                label = { Text("Dirección del servidor") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions { go() },
            )
            Button(
                ::go,
                enabled = syncer.state != Syncer.State.RUNNING && (address.isNotBlank() || syncer.url.isNotEmpty()),
            ) {
                Text(if (address.isBlank() && syncer.url.isNotEmpty()) "Dejar de sincronizar" else "Sincronizar ahora")
            }
            val status = when {
                syncer.url.isEmpty() -> "Sin servidor: nada sale de este teléfono."
                syncer.state == Syncer.State.RUNNING -> "Sincronizando..."
                else -> syncer.problem
            }
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                if (status != null) Text(status)
                if (syncer.url.isNotEmpty() && syncer.lastOk > 0) {
                    val time = DateUtils.formatDateTime(
                        context, syncer.lastOk, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME,
                    )
                    Text("Última sincronización: $time", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(
                "Se sincroniza sola al abrir la app, al salir y al terminar un repaso. " +
                    "Si cambias lo mismo en dos lados, queda el cambio más reciente.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
