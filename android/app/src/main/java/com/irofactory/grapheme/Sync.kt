package com.irofactory.grapheme

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

class Snapshot(val notes: Map<String, Note>, val cards: Map<String, Card>) {
    fun toJson(): String = JSONObject()
        .put(
            "notes",
            JSONArray(notes.values.map { JSONObject().put("glyph", it.glyph).put("text", it.text).put("changed_at", it.changedAt) }),
        )
        .put(
            "srs",
            JSONArray(
                cards.values.map {
                    JSONObject()
                        .put("glyph", it.glyph).put("ease", it.ease).put("interval_days", it.interval)
                        .put("reps", it.reps).put("next_review", it.nextReview)
                        .put("last_reviewed", it.lastReviewed ?: JSONObject.NULL).put("added_at", it.addedAt)
                        .put("deleted", it.deleted).put("changed_at", it.changedAt)
                },
            ),
        )
        .toString()

    companion object {
        fun parse(json: String): Snapshot {
            val root = JSONObject(json)
            fun rows(key: String) = root.getJSONArray(key).let { a -> List(a.length()) { a.getJSONObject(it) } }
            return Snapshot(
                rows("notes").map { Note(it.getString("glyph"), it.getString("text"), it.getLong("changed_at")) }
                    .associateBy { it.glyph },
                rows("srs").map {
                    Card(
                        it.getString("glyph"), it.getDouble("ease"), it.getDouble("interval_days"), it.getInt("reps"),
                        it.getString("next_review"),
                        if (it.isNull("last_reviewed")) null else it.getString("last_reviewed"),
                        it.getString("added_at"), it.getInt("deleted") != 0, it.getLong("changed_at"),
                    )
                }.associateBy { it.glyph },
            )
        }
    }
}

/** De lo que regresó el servidor, lo que hay que guardar: nada que se haya editado mientras viajaba. */
fun <T> toApply(sent: Map<String, T>, current: Map<String, T>, merged: Map<String, T>): List<T> =
    merged.filter { (glyph, row) -> current[glyph] == sent[glyph] && current[glyph] != row }.values.toList()

private class HttpError(val code: Int) : IOException("HTTP $code")

private fun post(url: String, body: String): String {
    val http = URL(url).openConnection() as HttpURLConnection
    try {
        http.connectTimeout = 8_000
        http.readTimeout = 15_000
        http.requestMethod = "POST"
        http.doOutput = true
        http.setRequestProperty("Content-Type", "application/json")
        http.outputStream.use { it.write(body.toByteArray()) }
        if (http.responseCode != 200) throw HttpError(http.responseCode)
        return http.inputStream.bufferedReader().use { it.readText() }
    } finally {
        http.disconnect()
    }
}

/**
 * Sincroniza con un servidor de Grapheme propio (POST /api/sync). Manda todo y recibe todo mezclado;
 * quién gana lo decide el servidor (backend/app/db.py). Sin dirección configurada no se conecta a nada.
 */
class Syncer private constructor(context: Context) {
    enum class State { IDLE, RUNNING, OK, FAILED }

    private val store = Store.get(context)
    private val prefs = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var again = false

    var url by mutableStateOf(prefs.getString("server", null).orEmpty())
        private set
    var state by mutableStateOf(State.IDLE)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var lastOk by mutableLongStateOf(prefs.getLong("lastSync", 0))
        private set

    fun setServer(address: String) {
        val clean = address.trim().trimEnd('/')
        url = if (clean.isEmpty() || "://" in clean) clean else "https://$clean"
        prefs.edit().putString("server", url).apply()
        state = State.IDLE
        problem = null
    }

    fun start() {
        if (url.isEmpty()) return
        if (state == State.RUNNING) {
            again = true // algo cambió a medio viaje
            return
        }
        state = State.RUNNING
        scope.launch {
            do {
                again = false
                problem = exchange()
            } while (again && problem == null)
            state = if (problem == null) State.OK else State.FAILED
        }
    }

    private suspend fun exchange(): String? = try {
        val sent = Snapshot(store.notes.toMap(), store.cards.toMap())
        val merged = withContext(Dispatchers.IO) { Snapshot.parse(post("$url/api/sync", sent.toJson())) }
        store.apply(toApply(sent.notes, store.notes, merged.notes), toApply(sent.cards, store.cards, merged.cards))
        lastOk = System.currentTimeMillis()
        prefs.edit().putLong("lastSync", lastOk).apply()
        null
    } catch (e: HttpError) {
        if (e.code == 404 || e.code == 405) {
            "Ese servidor no sincroniza. ¿Es la dirección de tu versión personal?"
        } else {
            "El servidor respondió con un error (${e.code})."
        }
    } catch (e: IOException) {
        Log.w("Grapheme", "sin conexión con el servidor", e)
        "No se pudo conectar con el servidor. Revisa la dirección y que Tailscale esté activo."
    } catch (e: JSONException) {
        Log.w("Grapheme", "respuesta inesperada", e)
        "Esa dirección no respondió como un servidor de Grapheme."
    }

    companion object {
        private var instance: Syncer? = null

        fun get(context: Context): Syncer =
            instance ?: Syncer(context.applicationContext).also { instance = it }
    }
}
