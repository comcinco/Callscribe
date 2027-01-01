// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import com.comcinco.callscribe.data.Word
import com.comcinco.callscribe.data.parseWords
import com.comcinco.callscribe.engine.Resampler
import com.comcinco.callscribe.engine.Segmenter
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** Fixtures: salidas reales de TinyASR y Nemotron para conversaciones sintéticas con hablante conocido. */
class SegmenterTest {
    private fun bytes(name: String) = javaClass.getResourceAsStream("/$name")!!.readBytes()
    private fun json(name: String) = JSONArray(String(bytes(name), Charsets.UTF_8))

    private fun errorRate(name: String): Double {
        val r = Segmenter.segment(parseWords(json("$name.words.json")), bytes("$name.act"))
        assertEquals(2, r.voices)
        println("== $name")
        r.bubbles.forEach { println("%6.2f  %s%s".format(it.start, if (it.speaker == 1) "        > " else "", it.text)) }
        val ref = json("$name.json").let { a -> List(a.length()) { a.getJSONObject(it) } }
        var bad = 0
        var total = 0
        for (b in r.bubbles) for (w in b.words) {
            val mid = (w.start + w.end) / 2
            val at = ref.minBy { maxOf(it.getDouble("start") - mid, mid - it.getDouble("end"), 0.0) }
            total++
            if ((at.getString("spk") == "B") != (b.speaker == 1)) bad++
        }
        println("$name: $bad de $total palabras mal atribuidas")
        return bad.toDouble() / total
    }

    @Test fun hombreYMujer() = assertTrue(errorRate("mf") <= 0.03)
    @Test fun dosHombres() = assertTrue(errorRate("mm") <= 0.03)
    @Test fun otraPareja() = assertTrue(errorRate("sh") <= 0.03)

    private fun act(vararg runs: Pair<Int, Int>) = runs.flatMap { (mask, n) -> List(n) { mask.toByte() } }.toByteArray()

    @Test fun vocesDeMasSeReducenADos() {
        // La voz 2 es un desdoble de la 0: se solapa con la 1, no con la 0.
        val a = act(1 to 300, 2 to 300, 6 to 20, 4 to 100)
        val words = listOf(Word("Hola.", 1.0, 1.3), Word("Buenas.", 4.0, 4.4), Word("Adiós.", 6.6, 7.0))
        val r = Segmenter.segment(words, a)
        assertEquals(listOf(0, 1, 0), r.bubbles.map { it.speaker })
    }

    @Test fun sinVoces() {
        val r = Segmenter.segment(listOf(Word("Hola.", 0.1, 0.3)), ByteArray(100))
        assertEquals(0, r.voices)
        assertEquals("Hola.", r.bubbles.single().text)
        assertTrue(Segmenter.segment(emptyList(), ByteArray(0)).bubbles.isEmpty())
    }

    @Test fun remuestreo() {
        for (rate in listOf(8000, 44100, 48000)) {
            val x = FloatArray(rate) { sin(2 * PI * 440 * it / rate).toFloat() }
            val y = mutableListOf<Float>()
            val r = Resampler(rate, 16000)
            x.toList().chunked(1013).forEach { r.push(it.toFloatArray(), it.size, y::add) }
            r.finish(y::add)
            assertTrue("$rate: ${y.size}", abs(y.size - 16000) <= 1)
            for (i in 200 until 15800) assertEquals("$rate@$i", sin(2 * PI * 440 * i / 16000), y[i].toDouble(), 0.01)
        }
    }
}
