// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import com.comcinco.callscribe.data.Bubble

/** Un renglón de una burbuja de la línea de tiempo: palabras de [from] a [to] (sin incluir) a la altura [y]. */
data class TextLine(val from: Int, val to: Int, val y: Float)

/**
 * Cada renglón queda a la altura en la que se dice, y una pausa larga empieza otro. Si no caben, se juntan; y los que aun
 * así no quepan se quitan del final.
 */
fun textLines(b: Bubble, widths: List<Float>, space: Float, width: Float, lineHeight: Float, height: Float, pxPerSecond: Float): List<TextLine> {
    val out = mutableListOf<TextLine>()
    var from = 0
    while (from < b.words.size) {
        var used = widths[from]
        var to = from + 1
        while (to < b.words.size && used + space + widths[to] <= width && b.words[to].start - b.words[to - 1].end < PAUSE) used += space + widths[to++]
        val said = ((b.words[from].start - b.start) * pxPerSecond).toFloat()
        out += TextLine(from, to, maxOf(said, out.lastOrNull()?.let { it.y + lineHeight } ?: 0f))
        from = to
    }
    val fit = out.take(maxOf(1, (height / lineHeight).toInt()))
    return fit.mapIndexed { k, l -> l.copy(y = minOf(l.y, maxOf(0f, height - lineHeight * (fit.size - k)))) }
}

private const val PAUSE = 0.6

/** Cada cuántos segundos se marca la regla para que entre marca y marca haya al menos [min] píxeles. */
fun rulerStep(pxPerSecond: Float, min: Float): Int = listOf(1, 2, 5, 10, 15, 30).firstOrNull { it * pxPerSecond >= min } ?: 60
