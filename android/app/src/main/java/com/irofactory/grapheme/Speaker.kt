package com.irofactory.grapheme

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Voz del propio teléfono. Si no puede sonar, [onProblem] dice por qué. */
class Speaker(context: Context, private val onProblem: (String) -> Unit) {
    private var ready: Boolean? = null
    private val main = Handler(Looper.getMainLooper())
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) = Unit

            @Deprecated("Lo exige la clase base")
            override fun onError(utteranceId: String?) = fail()
            override fun onError(utteranceId: String?, errorCode: Int) = fail()
        })
    }

    private fun fail() {
        main.post { onProblem("Falta la voz sin conexión. Descárgala en los ajustes de texto a voz.") }
    }

    fun speak(text: String, localeTag: String) {
        when (ready) {
            null -> return onProblem("La voz se está preparando, intenta de nuevo.")
            false -> return onProblem("Este teléfono no tiene un motor de texto a voz activo.")
            true -> Unit
        }
        val locale = Locale.forLanguageTag(localeTag)
        if (tts.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) {
            val name = if (locale.language == "ja") "japonés" else "chino"
            return onProblem("Falta la voz en $name. Descárgala en los ajustes de texto a voz.")
        }
        // La voz genérica de Google ("ja-JP-language") dice no necesitar internet, pero puede usar
        // el servidor: se elige una instalada por su nombre y la genérica queda de último recurso
        tts.voices.orEmpty().filter {
            it.locale.language == locale.language && it.locale.country == locale.country &&
                !it.isNetworkConnectionRequired && !it.name.endsWith("-language") &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
        }.minByOrNull { it.name }?.let { tts.voice = it }
        tts.setSpeechRate(0.85f)
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, text) != TextToSpeech.SUCCESS) fail()
    }

    fun close() = tts.shutdown()
}
