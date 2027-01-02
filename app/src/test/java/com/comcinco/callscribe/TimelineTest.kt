// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import com.comcinco.callscribe.data.*
import com.comcinco.callscribe.ui.TextLine
import com.comcinco.callscribe.ui.rulerStep
import com.comcinco.callscribe.ui.textLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {
    private fun b(who: Int, vararg w: Triple<String, Double, Double>) = Bubble(who, w.map { Word(it.first, it.second, it.third) })
    private val hola = b(0, Triple("hola", 1.0, 1.4), Triple("Ana", 1.5, 2.0))
    private val dime = b(1, Triple("dime", 3.0, 3.5))
    private val call = Call("x", "x", 0, "a", "es", Status.DONE, durationMs = 10_000, bubbles = listOf(hola, dime))

    @Test fun moverNoSaleDelAudioNiCambiaLaDuracion() {
        assertEquals(Span(2.0, 3.0), Span(1.0, 2.0).movedBy(1.0, 10.0))
        assertEquals(Span(0.0, 1.0), Span(1.0, 2.0).movedBy(-5.0, 10.0))
        assertEquals(Span(9.0, 10.0), Span(1.0, 2.0).movedBy(50.0, 10.0))
    }

    @Test fun losBordesSeParanAlEncontrarse() {
        val s = Span(1.0, 2.0)
        assertEquals(Span(0.0, 2.0), s.startMovedBy(-5.0, 10.0))
        assertEquals(Span(1.9, 2.0), s.startMovedBy(5.0, 10.0))
        assertEquals(1.1, s.endMovedBy(-5.0, 10.0).end, 1e-9)
        assertEquals(1.0, s.endMovedBy(-5.0, 10.0).start, 1e-9)
        assertEquals(Span(1.0, 10.0), s.endMovedBy(50.0, 10.0))
    }

    @Test fun moverCambiaElOrdenYSeSabeDondeQueda() {
        val r = call.retimed(0, Span(5.0, 6.0))
        assertEquals(1, r.index)
        assertEquals(listOf("dime", "hola Ana"), r.call.bubbles.map { it.text })
        assertEquals(Span(5.0, 6.0), r.call.bubbles[1].span)
        assertEquals(5.5, r.call.bubbles[1].words[1].start, 1e-9)
    }

    @Test fun partirConservaLosTiempos() {
        val r = call.withCut(0, 1)
        assertEquals(1, r.index)
        assertEquals(listOf("hola", "Ana", "dime"), r.call.bubbles.map { it.text })
        assertEquals(listOf(Span(1.0, 1.4), Span(1.5, 2.0), Span(3.0, 3.5)), r.call.bubbles.map { it.span })
        assertEquals(listOf(0, 0, 1), r.call.bubbles.map { it.speaker })
        // Antes de la primera palabra o después de la última no hay nada que partir.
        assertEquals(Edited(call, 0), call.withCut(0, 0))
        assertEquals(Edited(call, 1), call.withCut(1, 1))
    }

    @Test fun crearYEscribir() {
        val r = call.withNew(blankBubble(1, Span(2.2, 2.9)))
        assertEquals(1, r.index)
        assertTrue(r.call.bubbles[1].blank)
        // Lo que aún no tiene texto sobrevive a guardarse y abrirse.
        assertEquals(r.call.bubbles, Call.fromJson(r.call.toJson()).bubbles)
        val w = r.call.withText(1, "sí, claro")
        assertEquals(1, w.index)
        assertEquals("sí, claro", w.call.bubbles[1].text)
        assertEquals(2.2, w.call.bubbles[1].start, 1e-9)
        assertEquals(2.9, w.call.bubbles[1].end, 1e-9)
        assertTrue(!w.call.bubbles[1].blank)
    }

    @Test fun renglonesASuHora() {
        val long = b(0, Triple("uno", 0.0, 0.3), Triple("dos", 0.3, 0.6), Triple("tres", 3.0, 3.3), Triple("cuatro", 3.3, 3.6))
        val w = listOf(30f, 30f, 30f, 30f)
        assertEquals(listOf(TextLine(0, 2, 0f), TextLine(2, 4, 150f)), textLines(long, w, 5f, 100f, 20f, 180f, 50f))
        // Sin ancho para dos, uno debajo de otro; sin alto, se quitan los últimos.
        assertEquals(listOf(0f, 20f, 150f, 170f), textLines(long, w, 5f, 40f, 20f, 200f, 50f).map { it.y })
        assertEquals(listOf(TextLine(0, 1, 0f), TextLine(1, 2, 20f)), textLines(long, w, 5f, 40f, 20f, 40f, 10f))
    }

    @Test fun marcas() {
        assertEquals(1, rulerStep(56f, 44f))
        assertEquals(5, rulerStep(14f, 44f))
        assertEquals(60, rulerStep(0.1f, 44f))
    }
}
