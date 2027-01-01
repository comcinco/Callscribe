// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.data

/** Trozo de un mensaje que se está dividiendo: empieza en la palabra [from] y lo dice [speaker]. */
data class Piece(val from: Int, val speaker: Int)

/**
 * Toque en la palabra [word]: a partir de ella habla la otra persona. Si ya empezaba un trozo, se une al anterior.
 * Un comentario en mitad de una frase son dos toques: donde empieza y donde sigue el primero.
 */
fun List<Piece>.toggled(word: Int): List<Piece> = when {
    word <= 0 -> this
    any { it.from == word } -> filterNot { it.from == word }
    else -> (this + Piece(word, 1 - last { it.from < word }.speaker)).sortedBy { it.from }
}

/** El mismo texto repartido. Cada palabra conserva su momento en el audio. */
fun Bubble.split(pieces: List<Piece>): List<Bubble> =
    if (pieces == listOf(Piece(0, speaker))) listOf(this)
    else pieces.mapIndexed { k, p -> Bubble(p.speaker, words.subList(p.from, pieces.getOrNull(k + 1)?.from ?: words.size), edited = true) }

fun Call.withSplit(index: Int, pieces: List<Piece>): Call =
    copy(bubbles = bubbles.flatMapIndexed { k, b -> if (k == index) b.split(pieces) else listOf(b) })
