// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import com.comcinco.callscribe.data.Bubble
import com.comcinco.callscribe.data.Call
import com.comcinco.callscribe.data.Piece
import com.comcinco.callscribe.data.RecordedAt
import com.comcinco.callscribe.data.UNHEARD
import com.comcinco.callscribe.data.Word
import com.comcinco.callscribe.data.Span
import com.comcinco.callscribe.data.corrected
import com.comcinco.callscribe.data.parseWords
import com.comcinco.callscribe.data.span
import com.comcinco.callscribe.data.timed
import com.comcinco.callscribe.data.toggled
import com.comcinco.callscribe.data.withEdit
import com.comcinco.callscribe.data.withMessage
import com.comcinco.callscribe.data.withSplit
import com.comcinco.callscribe.engine.Segmenter
import com.comcinco.callscribe.engine.Summarizer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTest {
    private val b = Bubble(
        0, listOf(
            Word("Hola,", 1.0, 1.4), Word("buenas", 1.4, 1.8, 0.2), Word("tardes.", 1.8, 2.2),
            Word(UNHEARD, 2.5, 4.5, unheard = true), Word("Adiós.", 5.0, 5.5),
        )
    )

    @Test fun corregirConservaLosTiempos() {
        val c = b.corrected("Hola, muy buenas tardes. $UNHEARD Adiós")
        assertEquals("Hola, muy buenas tardes. $UNHEARD Adiós", c.text)
        assertTrue(c.edited)
        assertEquals(listOf(1.0, 1.4, 1.4, 1.8, 2.5, 5.0), c.words.map { it.start })
        assertTrue(c.words[4].unheard)
        assertTrue(c.words.none { it.doubtful })
    }

    @Test fun corregirLoQueNoSeEntendio() {
        val c = b.corrected("Hola, buenas tardes. Quería una cita. Adiós.")
        assertEquals(listOf("Quería", "una", "cita."), c.words.subList(3, 6).map { it.text })
        assertEquals(2.5, c.words[3].start, 1e-9)
        assertEquals(4.5, c.words[5].end, 1e-9)
        assertTrue(c.words.none { it.unheard })
        assertTrue(c.words.zipWithNext().all { (x, y) -> x.start <= y.start })
    }

    @Test fun corregirTodoONada() {
        assertSame(b, b.corrected("   "))
        assertSame(b, b.corrected(b.text))
        val c = b.corrected("Otra cosa")
        assertEquals(1.0, c.start, 1e-9)
        assertEquals(5.5, c.end, 1e-9)
        assertEquals(listOf("Hola,", "tardes."), b.corrected("Hola, tardes.").words.map { it.text })
    }

    @Test fun marcaLoQueNoSeEntiende() {
        fun res(n: String) = javaClass.getResourceAsStream("/$n")!!.readBytes()
        val noisy = Segmenter.segment(parseWords(JSONArray(String(res("ruido.words.json")))), res("ruido.act")).bubbles
        noisy.forEach { println("${it.speaker} %.1f ${it.text}".format(it.start)) }
        assertTrue(noisy.flatMap { it.words }.count { it.unheard } >= 3)
        assertTrue(noisy.flatMap { it.words }.any { it.doubtful })
        val clean = Segmenter.segment(parseWords(JSONArray(String(res("mm.words.json")))), res("mm.act")).bubbles
        assertFalse(clean.any { x -> x.words.any { it.unheard } })
        // Nadie dice una palabra reconocible: dos turnos, dos marcas.
        val act = ByteArray(500) { if (it < 200) 1 else if (it < 230) 0 else 2 }
        val r = Segmenter.segment(emptyList(), act).bubbles
        assertEquals(listOf(0, 1), r.map { it.speaker })
        assertEquals(2.3, r[1].start, 0.01)
    }

    @Test fun anadirMensajes() {
        val c = Call("x", "T", 1, "a", "es", durationMs = 10_000, bubbles = listOf(b, Bubble(1, listOf(Word("Chao.", 8.0, 8.5)))))
        val m = c.withMessage(6.0, 1, "Hasta luego, guapo")
        assertEquals(listOf(b.text, "Hasta luego, guapo", "Chao."), m.bubbles.map { it.text })
        assertEquals(1, m.bubbles[1].speaker)
        assertEquals(6.0, m.bubbles[1].start, 1e-9)
        assertTrue(m.bubbles[1].end <= 8.0)
        // En mitad de otro mensaje: empieza cuando acaba ese.
        assertEquals(b.end, c.withMessage(3.0, 1, "Ya").bubbles[1].start, 1e-9)
        assertEquals("Ya", c.withMessage(9.5, 0, "Ya").bubbles.last().text)
        assertEquals("Primero", c.withMessage(0.0, 0, "Primero").bubbles.first().text)
        assertEquals("Solo", c.copy(bubbles = emptyList()).withMessage(2.0, 0, "Solo").bubbles.single().text)
        assertSame(c, c.withMessage(2.0, 0, "  "))
    }

    @Test fun dividirMensajes() {
        // "buenas" la dice el otro en mitad de la frase: dos toques.
        val p = listOf(Piece(0, 0)).toggled(1).toggled(2)
        assertEquals(listOf(Piece(0, 0), Piece(1, 1), Piece(2, 0)), p)
        val c = Call("x", "T", 1, "a", "es", bubbles = listOf(Bubble(1, listOf(Word("¿Sí?", 0.0, 0.5))), b))
        val s = c.withSplit(1, p).bubbles
        assertEquals(listOf("¿Sí?", "Hola,", "buenas", "tardes. $UNHEARD Adiós."), s.map { it.text })
        assertEquals(listOf(1, 0, 1, 0), s.map { it.speaker })
        assertEquals(b.words, s.drop(1).flatMap { it.words })
        assertEquals(listOf(false, true, true, true), s.map { it.edited })
        // El orden de los toques no importa; el mismo toque deshace.
        assertEquals(p.map { it.from }, listOf(Piece(0, 0)).toggled(2).toggled(1).map { it.from })
        assertEquals(listOf(Piece(0, 0), Piece(1, 1)), p.toggled(2))
        assertEquals(p, p.toggled(0))
        assertEquals(c, c.withSplit(1, listOf(Piece(0, 0))))
    }

    @Test fun ajustarTiempos() {
        assertSame(b, b.timed(b.span))
        // Solo los bordes: las palabras de en medio no se mueven.
        val e = b.timed(Span(0.5, 6.0))
        assertEquals(listOf(0.5, 1.4, 1.8, 2.5, 5.0), e.words.map { it.start })
        assertEquals(6.0, e.end, 1e-9)
        assertTrue(e.edited && e.words[1].doubtful)
        // Entero: todas lo mismo. Más corto: en proporción y en orden.
        assertEquals(listOf(3.0, 3.4, 3.8, 4.5, 7.0), b.timed(Span(3.0, 7.5)).words.map { Math.round(it.start * 1e6) / 1e6 })
        val c = b.timed(Span(2.0, 4.25))
        assertEquals(2.0, c.start, 1e-9)
        assertEquals(4.25, c.end, 1e-9)
        assertEquals(2.2, c.words[1].start, 1e-9)
        assertTrue(c.words.all { it.start <= it.end } && c.words.zipWithNext().all { (x, y) -> x.start <= y.start })
    }

    @Test fun limitesDelTiempo() {
        val s = Span(1.0, 3.0)
        assertEquals(Span(0.0, 3.0), s.startingAt(-1.0, 10.0))
        assertEquals(Span(5.0, 7.0), s.startingAt(5.0, 10.0)) // pasado el final, se mueve entero
        assertEquals(Span(9.0, 10.0), s.startingAt(9.0, 10.0))
        assertEquals(Span(1.0, 10.0), s.endingAt(12.0, 10.0))
        assertEquals(Span(0.0, 0.5), s.endingAt(0.5, 10.0))
        for (t in listOf(-1.0, 0.0, 2.95, 3.0, 9.99, 20.0)) for (x in listOf(s.startingAt(t, 10.0), s.endingAt(t, 10.0)))
            assertTrue("$t $x", x.start >= 0 && x.end <= 10 && x.end - x.start >= Span.MIN - 1e-6)
    }

    @Test fun editarTextoYTiempo() {
        val c = Call("x", "T", 1, "a", "es", durationMs = 10_000, bubbles = listOf(b, Bubble(1, listOf(Word("Chao.", 8.0, 8.5)))))
        assertEquals(c, c.withEdit(0, b.text, b.span))
        val m = c.withEdit(1, "Hola", Span(0.2, 0.7)).bubbles // ahora empieza antes: pasa delante
        assertEquals(listOf("Hola", b.text), m.map { it.text })
        assertEquals(0.2, m[0].start, 1e-9)
        assertEquals(b, m[1])
        // Al quitar la primera palabra sin tocar los tiempos, el mensaje empieza en la segunda.
        assertEquals(1.4, c.withEdit(0, "buenas tardes.", b.span).bubbles[0].start, 1e-9)
        assertEquals(6.0, c.withEdit(0, "buenas tardes.", b.span.copy(end = 6.0)).bubbles[0].end, 1e-9)
    }

    @Test fun resumen() {
        assertEquals("A: Hola, buenas tardes. Adiós.", Summarizer.talk(listOf(b, b))!!.lines()[0])
        assertNull(Summarizer.talk(listOf(b)))
        assertEquals("Cambio de cita", Summarizer.clean(" **cambio de cita.**"))
        assertTrue(Summarizer.clean("palabra ".repeat(40)).length <= 141)
    }

    @Test fun instruccionesPorIdioma() {
        for (l in listOf("es", "en", "pt", "it")) {
            val p = Summarizer.before(l)
            assertEquals(4, p.split("<|turn>user\n").size - 1)
            System.getenv("PROMPTS")?.let { java.io.File(it, "$l.b").writeText(p) }
        }
        assertEquals(Summarizer.before("en"), Summarizer.before("fr"))
    }

    @Test fun laMarcaSigueElIdioma() {
        val saved = Call("x", "T", 1, "a", "es", summary = "Mía", summaryEdited = true, bubbles = listOf(b)).toJson().toString()
        val mark = UNHEARD
        try {
            UNHEARD = "[Unintelligible]"
            val c = Call.fromJson(JSONObject(saved))
            assertTrue(c.summaryEdited)
            assertTrue(c.bubbles[0].text.contains("[Unintelligible]"))
            assertFalse(c.bubbles[0].text.contains(mark))
            assertTrue(c.bubbles[0].corrected("Hola. [Unintelligible]").words.last().unheard)
        } finally {
            UNHEARD = mark
        }
    }

    @Test fun fechaDeLaGrabacion() {
        fun at(s: String) = RecordedAt.fromName(s, java.time.ZoneId.of("Europe/Madrid"))?.let { java.time.Instant.ofEpochMilli(it).toString() }
        assertEquals("2026-12-31T17:17:20Z", at("20261231_181720.123+0100_in_+34600123456.ogg"))
        assertEquals("2026-12-31T17:17:20Z", at("20261231 181720.123+0100 in +34600123456")) // el título que pone la app
        assertEquals("2026-07-01T16:17:20Z", at("Llamada 2026-07-01 18-17-20.m4a"))
        assertEquals("2026-12-31T17:17:20Z", at("20261231_181720_+34600123456"))
        assertEquals("2026-12-31T17:17:20Z", at("20261231181720+34600123456"))
        for (s in listOf("Clínica dental", "+34600123456", "20261341_181720", "1202612311817201")) assertNull(at(s))
        assertNull(RecordedAt.parseMetadata("19040101T000000.000Z"))
        assertEquals(1798737440000, RecordedAt.parseMetadata("20261231T171720.000Z"))
    }

    @Test fun guardarYLeer() {
        val c = Call("x", "T", 1, "a", "es", summary = "Cita", recordedAt = 5, bubbles = listOf(b.copy(edited = true)))
        val back = Call.fromJson(JSONObject(c.toJson().toString()))
        assertEquals(c, back)
        // Las palabras guardadas por la 0.2 no traen seguridad: no se marcan.
        assertFalse(parseWords(JSONArray("""[{"text":"Hola","start":0,"end":1}]""")).single().doubtful)
    }
}
