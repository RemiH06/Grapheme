package com.irofactory.grapheme

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class Library(val graph: Graph) {
    val index = SearchIndex(graph)

    companion object {
        @Volatile private var cached: Library? = null
        @Volatile private var cachedRecognizer: Recognizer? = null
        @Volatile private var cachedStrokes: StrokeLibrary? = null

        /** Aparte del grafo: tarda más y solo hace falta para dibujar. */
        fun recognizer(context: Context): Recognizer = cachedRecognizer ?: synchronized(Recognizer) {
            cachedRecognizer ?: Recognizer.parse(
                context.assets.open("recognizer.json").bufferedReader().use { it.readText() },
            ).also { cachedRecognizer = it }
        }

        /** Solo hace falta para repasar trazando. */
        fun strokes(context: Context): StrokeLibrary = cachedStrokes ?: synchronized(StrokeLibrary::class) {
            cachedStrokes ?: StrokeLibrary(
                context.assets.open("strokes.json").bufferedReader().use { it.readText() },
            ).also { cachedStrokes = it }
        }

        /** El grafo vive en memoria mientras viva el proceso: girar la pantalla no lo vuelve a leer. */
        fun load(context: Context): Library = cached ?: synchronized(this) {
            cached ?: Library(
                Graph.parse(context.assets.open("graph_data.json").bufferedReader().use { it.readText() }),
            ).also { cached = it }
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GraphemeTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.safeDrawingPadding()) { App() }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        Syncer.get(this).start()
    }

    override fun onStop() {
        super.onStop()
        Syncer.get(this).start()
    }
}

private const val ABOUT = "about"
private const val DRAW = "draw"
private const val STUDY = "study"
private const val NOTES = "notes"
private const val SYNC = "sync"

@Composable
private fun App() {
    val context = LocalContext.current
    val library by produceState<Library?>(null) {
        value = withContext(Dispatchers.Default) { Library.load(context.applicationContext) }
    }
    val speaker = remember { Speaker(context) { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }
    DisposableEffect(speaker) { onDispose { speaker.close() } }

    val prefs = remember { context.getSharedPreferences("ajustes", Context.MODE_PRIVATE) }
    var lang by remember {
        mutableStateOf(Lang.entries.firstOrNull { it.name == prefs.getString("lang", null) } ?: Lang.ALL)
    }

    var mode by remember {
        mutableStateOf(StudyMode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: StudyMode.REVEAL)
    }
    val store = remember { Store.get(context) }
    val syncer = remember { Syncer.get(context) }

    // Pila de pantallas por glifo: la vacía es la búsqueda
    var stack by rememberSaveable { mutableStateOf(listOf<String>()) }
    val states = rememberSaveableStateHolder()
    fun back() {
        states.removeState(stack.size)
        stack = stack.dropLast(1)
    }
    BackHandler(enabled = stack.isNotEmpty()) { back() }

    val lib = library ?: return
    states.SaveableStateProvider(stack.size) {
        val top = stack.lastOrNull()
        val node = top?.let { lib.graph.byGlyph[it] }
        when {
            top == ABOUT -> AboutScreen(onBack = ::back)
            top == DRAW -> DrawScreen(lib.graph, lang, onBack = ::back, onOpen = { stack = stack + it.glyph })
            top == STUDY -> StudyScreen(
                graph = lib.graph,
                store = store,
                lang = lang,
                mode = mode,
                onMode = {
                    mode = it
                    prefs.edit().putString("mode", it.name).apply()
                },
                onBack = ::back,
                onSpeak = { speaker.speak(it.glyph, it.localeTag(lang)) },
                onFinished = syncer::start,
            )
            top == NOTES -> NotesScreen(lib.graph, store, lang, onBack = ::back, onOpen = { stack = stack + it.glyph })
            top == SYNC -> SyncScreen(syncer, onBack = ::back)
            node != null -> DetailScreen(
                graph = lib.graph,
                store = store,
                node = node,
                lang = lang,
                onBack = ::back,
                onOpen = { stack = stack + it.glyph },
                onSpeak = { speaker.speak(node.glyph, node.localeTag(lang)) },
            )
            else -> SearchScreen(
                library = lib,
                lang = lang,
                onLang = {
                    lang = it
                    prefs.edit().putString("lang", it.name).apply()
                },
                onOpen = { stack = listOf(it.glyph) },
                onDraw = { stack = listOf(DRAW) },
                onAbout = { stack = listOf(ABOUT) },
            ) {
                HomeActions(
                    store,
                    syncer,
                    onStudy = { stack = listOf(STUDY) },
                    onNotes = { stack = listOf(NOTES) },
                    onSync = { stack = listOf(SYNC) },
                )
            }
        }
    }
}
