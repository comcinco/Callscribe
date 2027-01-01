// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.data

/** Cuándo empieza y acaba un mensaje, en segundos, mientras se ajusta a mano. Siempre dentro del audio y nunca vacío. */
data class Span(val start: Double, val end: Double) {
    private val length get() = end - start

    /** El principio en [t]. Si ya no cabe antes del final, el mensaje se mueve entero. */
    fun startingAt(t: Double, duration: Double): Span {
        val s = t.coerceIn(0.0, maxOf(0.0, duration - MIN))
        return Span(s, if (s <= end - MIN + EPS) end else minOf(s + maxOf(length, MIN), duration))
    }

    /** El final en [t]. Si ya no cabe después del principio, el mensaje se mueve entero. */
    fun endingAt(t: Double, duration: Double): Span {
        val e = t.coerceIn(minOf(MIN, duration), duration)
        return Span(if (e >= start + MIN - EPS) start else maxOf(e - maxOf(length, MIN), 0.0), e)
    }

    companion object {
        const val MIN = 0.1
        private const val EPS = 1e-6
    }
}

val Bubble.span get() = Span(start, end)

/**
 * El mensaje colocado en [to]. Si solo cambia el borde de la primera o de la última palabra, las demás se quedan donde
 * estaban; si no, todas se mueven o se estiran en proporción.
 */
fun Bubble.timed(to: Span): Bubble {
    val old = span
    if (to == old) return this
    val moved = Math.abs((to.end - old.end) - (to.start - old.start)) < 1e-6
    val first = words.first()
    val last = words.last()
    val new = if (!moved && to.start < first.end && to.end > last.start) words.mapIndexed { k, w ->
        w.copy(start = if (k == 0) to.start else w.start, end = if (k == words.size - 1) to.end else w.end)
    } else {
        val length = old.end - old.start
        val scale = if (moved) 1.0 else if (length > 0) (to.end - to.start) / length else 0.0
        words.map { w -> w.copy(start = to.start + (w.start - old.start) * scale, end = to.start + (w.end - old.start) * scale) }
            .let { it.dropLast(1) + it.last().copy(end = to.end) }
    }
    return copy(words = new, edited = true)
}

/** Guarda el texto y los tiempos corregidos. El mensaje cambia de sitio si ahora empieza antes o después que otros. */
fun Call.withEdit(index: Int, text: String, span: Span): Call {
    val old = bubbles[index]
    val fixed = old.corrected(text)
    // Un borde que no se ha tocado sigue a las palabras que queden.
    val new = fixed.timed(Span(if (span.start == old.start) fixed.start else span.start, if (span.end == old.end) fixed.end else span.end))
    val all = bubbles.mapIndexed { k, b -> if (k == index) new else b }
    return copy(bubbles = if (new.start == old.start) all else all.sortedBy { it.start })
}
