// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.engine

import android.content.Context
import com.comcinco.callscribe.data.Bubble
import com.comcinco.callscribe.data.parseWords
import com.comcinco.callscribe.models.ModelId
import com.comcinco.callscribe.models.ModelStore
import org.json.JSONArray
import java.io.File
import java.util.concurrent.CancellationException

enum class Stage { AUDIO, VOICES, TEXT, SUMMARY }

/** Todo el proceso de una llamada, en el móvil. Bloquea: usar en un hilo propio. */
class Transcriber(private val context: Context, private val models: ModelStore) {
    class Result(val durationMs: Long, val peaks: List<Int>, val bubbles: List<Bubble>, val voices: Int)

    fun run(audio: File, lang: String, onProgress: (Stage, Float) -> Boolean): Result {
        val (asr, vad) = ModelId.TEXT.files.map { models.file(ModelId.TEXT, it) }
        val voices = models.file(ModelId.VOICES, ModelId.VOICES.files.single())
        val pcm = File.createTempFile("llamada", ".pcm", context.cacheDir)
        try {
            val decoded = AudioDecoder.decode(audio, pcm) { onProgress(Stage.AUDIO, it) }
            val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
            // Ventana de 27,2 s: la más precisa del modelo y la más rápida para audio ya grabado.
            if (!onProgress(Stage.VOICES, 0f)) throw CancellationException()
            val activity = Native.diarize(voices.path, pcm.path, threads, 27200) { onProgress(Stage.VOICES, it) }
            if (!onProgress(Stage.TEXT, 0f)) throw CancellationException()
            val json = Native.transcribe(asr.path, vad.path, pcm.path, lang) { onProgress(Stage.TEXT, it) }
            val r = Segmenter.segment(parseWords(JSONArray(String(json, Charsets.UTF_8))), activity)
            return Result(decoded.durationMs, summarize(decoded.peaks), r.bubbles, r.voices)
        } finally {
            pcm.delete()
        }
    }

    companion object {
        private const val BARS = 400

        /** Reduce los picos a unas pocas barras de 0 a 100. */
        fun summarize(peaks: List<Int>): List<Int> {
            if (peaks.isEmpty()) return emptyList()
            val n = minOf(BARS, peaks.size)
            val bars = List(n) { i ->
                peaks.subList(i * peaks.size / n, maxOf(i * peaks.size / n + 1, (i + 1) * peaks.size / n)).max()
            }
            val top = bars.max().coerceAtLeast(1)
            return bars.map { it * 100 / top }
        }
    }
}
