// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.data

private fun tokens() = Regex(Regex.escape(UNHEARD) + """[.,;:?!…]*|\S+""")

/** La llamada con un mensaje escrito a mano que empieza en [at] segundos, detrás de los que ya habían empezado. */
fun Call.withMessage(at: Double, speaker: Int, text: String): Call {
    val i = bubbles.indexOfLast { it.start <= at } + 1
    val limit = bubbles.getOrNull(i)?.start ?: maxOf(at, durationMs / 1000.0)
    val from = maxOf(at, bubbles.getOrNull(i - 1)?.end ?: 0.0).coerceAtMost(limit)
    val count = text.split(' ').size
    val blank = Bubble(speaker, listOf(Word("", from, (from + count * 0.35).coerceAtMost(limit))))
    val new = blank.corrected(text)
    if (new === blank) return this
    return copy(bubbles = bubbles.take(i) + new + bubbles.drop(i))
}

/**
 * El mensaje con el texto corregido a mano. Las palabras que siguen igual conservan su momento en el audio y las
 * nuevas se reparten el hueco de las que sustituyen, para que el resaltado siga sincronizado.
 */
fun Bubble.corrected(text: String): Bubble {
    val new = tokens().findAll(text).map { it.value }.toList()
    if (new.isEmpty() || new == words.map { it.text }) return this
    fun key(s: String) = s.lowercase().filter(Char::isLetterOrDigit).ifEmpty { s }
    val a = words.map { key(it.text) }
    val b = new.map(::key)
    val lcs = Array(a.size + 1) { IntArray(b.size + 1) }
    for (i in a.indices.reversed()) for (j in b.indices.reversed())
        lcs[i][j] = if (a[i] == b[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])

    val out = mutableListOf<Word>()
    var i = 0
    var j = 0
    while (j < b.size) {
        if (i < a.size && a[i] == b[j]) {
            out += Word(new[j], words[i].start, words[i].end, unheard = words[i].unheard)
            i++
            j++
            continue
        }
        // Tramo cambiado: hasta la siguiente palabra común.
        val i0 = i
        val j0 = j
        while (i < a.size && j < b.size && a[i] != b[j]) if (lcs[i + 1][j] >= lcs[i][j + 1]) i++ else j++
        if (i == a.size) j = b.size
        if (j == b.size) i = a.size
        if (j == j0) continue // solo se han quitado palabras
        val from = if (i > i0) words[i0].start else if (i0 > 0) words[i0 - 1].end else start
        val to = (if (i > i0) words[i - 1].end else if (i < a.size) words[i].start else end).coerceAtLeast(from)
        val total = (j0 until j).sumOf { new[it].length }.toDouble()
        var at = from
        for (k in j0 until j) {
            val next = at + (to - from) * new[k].length / total
            out += Word(new[k], at, next, unheard = new[k].startsWith(UNHEARD))
            at = next
        }
    }
    return copy(words = out, edited = true)
}
