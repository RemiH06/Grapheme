package com.irofactory.grapheme

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Normalizer
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.round

// Puerto de schedule() en backend/app/db.py y de frontend/src/utils/quiz.js. StudyTest exige los
// mismos resultados con casos generados del código original: un cambio aquí va también allá.

const val MIN_EASE = 1.3
const val DEFAULT_EASE = 2.5

enum class Grade(val label: String) { AGAIN("Otra vez"), HARD("Difícil"), GOOD("Bien"), EASY("Fácil") }

/** Momento de un cambio, en ms UTC. Nunca queda antes que el que reemplaza, aunque el reloj esté atrasado. */
fun stamp(previous: Long = 0) = max(System.currentTimeMillis(), previous + 1)

/** Nota de un glifo. Borrada = texto vacío, para que la sincronización sepa que se borró. */
data class Note(val glyph: String, val text: String, val changedAt: Long)

/** Tarjeta de repaso. Las fechas van como texto AAAA-MM-DD, igual que en el servidor, y así se comparan. */
data class Card(
    val glyph: String,
    val ease: Double,
    val interval: Double,
    val reps: Int,
    val nextReview: String,
    val lastReviewed: String?,
    val addedAt: String,
    val deleted: Boolean,
    val changedAt: Long,
) {
    fun isDue(today: LocalDate) = !deleted && nextReview <= today.toString()

    fun reviewed(grade: Grade, today: LocalDate): Card {
        val next = schedule(ease, interval, reps, grade)
        return copy(
            ease = next.ease,
            interval = next.interval,
            reps = next.reps,
            nextReview = today.plusDays(next.days).toString(),
            lastReviewed = today.toString(),
            deleted = false,
            changedAt = stamp(changedAt),
        )
    }

    companion object {
        fun new(glyph: String, today: LocalDate) =
            Card(glyph, DEFAULT_EASE, 0.0, 0, today.toString(), null, today.toString(), false, stamp())
    }
}

class Schedule(val ease: Double, val interval: Double, val reps: Int) {
    val days get() = round(interval).toLong() // los empates van al par, como en Python
}

fun schedule(ease: Double, interval: Double, reps: Int, grade: Grade): Schedule {
    if (grade == Grade.AGAIN) return Schedule(max(MIN_EASE, ease - 0.2), 1.0, 0)
    val next = when (reps) {
        0 -> 1.0
        1 -> 6.0
        // Redondea como Python: sobre el valor binario exacto, y los empates al par
        else -> BigDecimal(interval * ease).setScale(1, RoundingMode.HALF_EVEN).toDouble()
    }
    val nextEase = when (grade) {
        Grade.HARD -> max(MIN_EASE, ease - 0.15)
        Grade.EASY -> ease + 0.15
        else -> ease
    }
    return Schedule(nextEase, next, reps + 1)
}

private val ACCENTS = Regex("[\\u0300-\\u036f]")
private val SEPARATORS = Regex("[;,/]")

private fun plain(s: String) = Normalizer.normalize(s.lowercase().trim(), Normalizer.Form.NFD).replace(ACCENTS, "")

/** Acepta respuestas parciales: "tired" vale para "to become tired, weary". */
fun checkMeaning(answer: String, meaning: String?): Boolean {
    val guess = plain(answer)
    if (guess.length < 2 || meaning.isNullOrEmpty()) return false
    return meaning.split(SEPARATORS).map(::plain).any { it.isNotEmpty() && (guess in it || it in guess) }
}
