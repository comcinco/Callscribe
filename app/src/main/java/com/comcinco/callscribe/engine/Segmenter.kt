// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.engine

import com.comcinco.callscribe.data.Bubble
import com.comcinco.callscribe.data.UNHEARD
import com.comcinco.callscribe.data.Word
import kotlin.math.max
import kotlin.math.min

/**
 * Cruza las palabras de TinyASR (con su momento) con la actividad de voces de Nemotron y forma las burbujas.
 * Una llamada tiene dos personas, así que todo se reduce a dos voces aunque el modelo crea oír más.
 */
object Segmenter {
    private const val FPS = 100
    private const val SLOTS = 8

    /** Una voz con menos de esto se trata como ruido. */
    private const val MIN_VOICE_FRAMES = 30

    /** Voz sin ninguna palabra durante al menos esto se marca como que no se entiende. */
    private const val MIN_UNHEARD_FRAMES = 80
    private const val MIN_TURN_FRAMES = 50

    data class Result(val bubbles: List<Bubble>, val voices: Int)

    fun segment(words: List<Word>, activity: ByteArray): Result {
        val (tracks, voices) = twoVoices(activity)
        val who = assign(words, tracks)
        snapToSentences(words, who)
        val all = (words.zip(who.toList()) + unheard(words, tracks)).sortedBy { it.first.start }
        if (all.isEmpty()) return Result(emptyList(), 0)
        return Result(group(all.map { it.first }, all.map { it.second }.toIntArray()), voices)
    }

    /** Tramos en los que alguien habla y TinyASR no ha escrito nada, con su voz. */
    private fun unheard(words: List<Word>, tracks: Array<BooleanArray>): List<Pair<Word, Int>> {
        val n = tracks[0].size
        val busy = BooleanArray(n)
        for (w in words) {
            // Los momentos de las palabras son aproximados.
            val from = ((w.start - 0.2) * FPS).toInt().coerceIn(0, n)
            busy.fill(true, from, ((w.end + 0.2) * FPS).toInt().coerceIn(from, n))
        }
        val out = mutableListOf<Pair<Word, Int>>()
        var i = 0
        while (i < n) {
            if (busy[i]) { i++; continue }
            var end = i
            while (end < n && !busy[end]) end++
            // Dentro del hueco: trozos de voz, unidos si la pausa entre ellos es corta.
            var from = -1
            var last = -1
            var voiced = 0
            for (k in i..end) {
                val on = k < end && (tracks[0][k] || tracks[1][k])
                if (from >= 0 && (k == end || on && k - last > MIN_TURN_FRAMES)) {
                    if (voiced >= MIN_UNHEARD_FRAMES) out += byTurns(from, last + 1, tracks)
                    from = -1
                    voiced = 0
                }
                if (on) {
                    if (from < 0) from = k
                    last = k
                    voiced++
                }
            }
            i = end
        }
        return out
    }

    /** Parte un tramo sin palabras donde cambia la voz, sin contar interrupciones breves. */
    private fun byTurns(from: Int, to: Int, tracks: Array<BooleanArray>): List<Pair<Word, Int>> {
        val turns = mutableListOf<IntArray>() // voz, inicio, fin
        for (k in from until to) {
            if (tracks[0][k] == tracks[1][k]) continue
            val s = if (tracks[0][k]) 0 else 1
            if (turns.isEmpty() || turns.last()[0] != s) turns += intArrayOf(s, k, k)
            turns.last()[2] = k + 1
        }
        val long = turns.filter { it[2] - it[1] >= MIN_TURN_FRAMES }
            .ifEmpty { listOf(turns.maxByOrNull { it[2] - it[1] } ?: intArrayOf(0, from, to)) }
        val merged = mutableListOf<IntArray>()
        for (t in long) if (merged.isNotEmpty() && merged.last()[0] == t[0]) merged.last()[2] = t[2] else merged += t
        merged.first()[1] = from
        merged.last()[2] = to
        return merged.map { (s, a, b) -> Word(UNHEARD, a / FPS.toDouble(), b / FPS.toDouble(), unheard = true) to s }
    }

    /** Dos pistas de actividad. Las voces de más se suman a la pista con la que menos se solapan. */
    internal fun twoVoices(activity: ByteArray): Pair<Array<BooleanArray>, Int> {
        val n = activity.size
        fun on(slot: Int, i: Int) = (activity[i].toInt() shr slot) and 1 == 1
        val time = IntArray(SLOTS) { s -> (0 until n).count { on(s, it) } }
        val order = (0 until SLOTS).filter { time[it] >= MIN_VOICE_FRAMES }.sortedByDescending { time[it] }
        val tracks = Array(2) { t -> BooleanArray(n) { i -> order.size > t && on(order[t], i) } }
        for (s in order.drop(2)) {
            val overlap = IntArray(2) { t -> (0 until n).count { on(s, it) && tracks[t][it] } }
            val t = when {
                overlap[0] != overlap[1] -> if (overlap[0] < overlap[1]) 0 else 1
                else -> 1
            }
            for (i in 0 until n) if (on(s, i)) tracks[t][i] = true
        }
        // La voz 0 es la que habla primero.
        val first = tracks.map { t -> t.indexOf(true).let { if (it < 0) Int.MAX_VALUE else it } }
        if (first[1] < first[0]) tracks.reverse()
        return tracks to min(2, order.size)
    }

    private fun assign(words: List<Word>, tracks: Array<BooleanArray>): IntArray {
        val n = tracks[0].size
        val who = IntArray(words.size)
        for ((k, w) in words.withIndex()) {
            val prev = if (k > 0) who[k - 1] else 0
            val a = (w.start * FPS).toInt().coerceIn(0, n)
            // TinyASR suele cerrar la palabra un poco pronto.
            val b = max(a + 1, ((w.end + 0.08) * FPS).toInt()).coerceIn(0, n)
            val score = IntArray(2) { t -> (a until b).count { tracks[t][it] } }
            who[k] = when {
                score[0] > score[1] -> 0
                score[1] > score[0] -> 1
                score[0] > 0 -> prev
                else -> nearest(tracks, (a + b) / 2) ?: prev
            }
        }
        return who
    }

    private fun nearest(tracks: Array<BooleanArray>, at: Int): Int? {
        val n = tracks[0].size
        for (d in 0..FPS) {
            for (i in intArrayOf(at - d, at + d)) {
                if (i !in 0 until n) continue
                if (tracks[0][i] != tracks[1][i]) return if (tracks[0][i]) 0 else 1
            }
        }
        return null
    }

    private fun endsSentence(w: Word) = w.text.last().let { it in ".?!…" }

    /**
     * El cambio de turno suele caer una palabra antes o después de su sitio. Si a una palabra del cambio
     * hay un final de frase pegado (sin pausa entre medias), el cambio se lleva ahí.
     */
    private fun snapToSentences(words: List<Word>, who: IntArray) {
        for (k in 1 until words.size) {
            if (who[k] == who[k - 1] || endsSentence(words[k - 1])) continue
            fun gap(i: Int) = words[i].start - words[i - 1].end
            val here = gap(k)
            // «…diez de la | mañana. Eso es»: la última palabra se fue con el otro.
            if (k + 1 < words.size && who[k + 1] == who[k] && endsSentence(words[k]) && gap(k + 1) >= here) {
                who[k] = who[k - 1]
            // «Perfecto. Tengo | que llevar»: la primera palabra se quedó con el anterior.
            } else if (k >= 2 && who[k - 2] == who[k - 1] && endsSentence(words[k - 2]) && gap(k - 1) >= here) {
                who[k - 1] = who[k]
            }
        }
    }

    private fun group(words: List<Word>, who: IntArray): List<Bubble> {
        val out = mutableListOf<Bubble>()
        var from = 0
        for (k in 1..words.size) {
            val cut = k == words.size || who[k] != who[k - 1] || run {
                val pause = words[k].start - words[k - 1].end
                val length = (from until k).sumOf { words[it].text.length + 1 }
                pause > 2.5 || (endsSentence(words[k - 1]) && (pause > 1.2 || length > 220))
            }
            if (cut) {
                out += Bubble(who[from], words.subList(from, k).toList())
                from = k
            }
        }
        return out
    }
}
