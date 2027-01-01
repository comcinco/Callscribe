// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.engine

/** Devuelve false para cancelar. */
fun interface ProgressListener {
    fun onProgress(fraction: Float): Boolean
}

object Native {
    init {
        System.loadLibrary("callscribe")
    }

    /** Un byte por tramo de 10 ms; el bit i indica que habla la voz i. */
    external fun diarize(model: String, pcm: String, threads: Int, chunkMs: Int, progress: ProgressListener): ByteArray

    /** JSON en UTF-8: [{"text","start","end"}]. Llamar desde un hilo propio, que queda fijado a los núcleos rápidos. */
    external fun transcribe(asr: String, vad: String, pcm: String, lang: String, progress: ProgressListener): ByteArray

    /** Cargan el modelo y lo sueltan; lanzan RuntimeException si no sirve. */
    external fun checkText(asr: String, vad: String)
    external fun checkVoices(model: String)
    external fun checkSummary(model: String, libs: String)

    /** Primera línea que responde el modelo, en UTF-8. [libs]: carpeta de las bibliotecas nativas instaladas. */
    external fun summarize(
        model: String, libs: String, before: String, talk: ByteArray, after: String, threads: Int, progress: ProgressListener,
    ): ByteArray
}
