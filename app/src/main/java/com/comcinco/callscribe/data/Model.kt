// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.data

import org.json.JSONArray
import org.json.JSONObject

/** Lo que se escribe donde se oye hablar y el modelo no saca ninguna palabra. En el idioma de la app: lo pone App. */
@Volatile var UNHEARD = "[No se entiende]"

/** Por debajo de esta seguridad, una palabra se marca como dudosa (medido con llamadas ruidosas: 6 de cada 10 están mal). */
private const val DOUBT = 0.4

data class Word(
    val text: String, val start: Double, val end: Double,
    /** Seguridad del modelo (0..1) en la parte menos clara de la palabra. */
    val conf: Double = 1.0,
    val unheard: Boolean = false,
) {
    val doubtful get() = !unheard && conf < DOUBT
}

/** Un mensaje del chat: lo que dice una de las dos voces (0 o 1) de seguido. */
data class Bubble(val speaker: Int, val words: List<Word>, val edited: Boolean = false) {
    val start get() = words.first().start
    val end get() = words.last().end
    val text get() = words.joinToString(" ") { it.text }
}

enum class Status { PENDING, DONE, FAILED }

data class Call(
    val id: String,
    val title: String,
    val addedAt: Long,
    val audioFile: String,
    val lang: String,
    val status: Status = Status.PENDING,
    val error: String? = null,
    val durationMs: Long = 0,
    /** Voz que se muestra a la derecha. */
    val me: Int = 0,
    val sidesConfirmed: Boolean = false,
    val voices: Int = 2,
    val bubbles: List<Bubble> = emptyList(),
    /** Volumen 0..100 repartido por igual a lo largo de la llamada. */
    val peaks: List<Int> = emptyList(),
    /** De qué va la llamada. null: por hacer; vacío: no hay nada que resumir o no se ha podido. */
    val summary: String? = null,
    /** La descripción la ha escrito el usuario: no se cambia sola. */
    val summaryEdited: Boolean = false,
    /** Intentos empezados y no acabados: si el sistema cierra la app al resumir, no se repite sin fin. */
    val summaryTries: Int = 0,
    /** Cuándo se grabó. null en las llamadas importadas antes de la 1.1.1 o si no se sabe. */
    val recordedAt: Long? = null,
) {
    val needsSummary get() = status == Status.DONE && summary == null && summaryTries < 2 && bubbles.isNotEmpty()

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("addedAt", addedAt).put("audioFile", audioFile)
        .put("lang", lang).put("status", status.name).put("error", error ?: JSONObject.NULL)
        .put("durationMs", durationMs).put("me", me).put("sidesConfirmed", sidesConfirmed)
        .put("voices", voices).put("summary", summary ?: JSONObject.NULL).put("summaryTries", summaryTries)
        .put("summaryEdited", summaryEdited)
        .put("recordedAt", recordedAt ?: JSONObject.NULL)
        .put("peaks", JSONArray(peaks))
        .put("bubbles", JSONArray(bubbles.map { b ->
            JSONObject().put("speaker", b.speaker).put("edited", b.edited).put("words", JSONArray(b.words.map {
                JSONObject().put("text", it.text).put("start", it.start).put("end", it.end)
                    .put("conf", it.conf).put("unheard", it.unheard)
            }))
        }))

    companion object {
        fun fromJson(o: JSONObject) = Call(
            id = o.getString("id"),
            title = o.getString("title"),
            addedAt = o.getLong("addedAt"),
            audioFile = o.getString("audioFile"),
            lang = o.getString("lang"),
            status = Status.valueOf(o.getString("status")),
            error = if (o.isNull("error")) null else o.getString("error"),
            durationMs = o.getLong("durationMs"),
            me = o.getInt("me"),
            sidesConfirmed = o.getBoolean("sidesConfirmed"),
            voices = o.getInt("voices"),
            bubbles = o.getJSONArray("bubbles").objects().map {
                Bubble(it.getInt("speaker"), parseWords(it.getJSONArray("words")), it.optBoolean("edited"))
            },
            peaks = o.getJSONArray("peaks").let { a -> List(a.length()) { a.getInt(it) } },
            summary = if (o.isNull("summary")) null else o.getString("summary"),
            summaryTries = o.optInt("summaryTries"),
            summaryEdited = o.optBoolean("summaryEdited"),
            recordedAt = if (o.isNull("recordedAt")) null else o.getLong("recordedAt"),
        )
    }
}

fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

fun parseWords(a: JSONArray): List<Word> = a.objects()
    .map {
        val unheard = it.optBoolean("unheard")
        val text = it.getString("text").trim()
        // La marca se guardó en el idioma que tenía entonces el móvil; detrás puede llevar un punto escrito a mano.
        Word(if (unheard) UNHEARD + text.substringAfterLast(']', "") else text, it.getDouble("start"), it.getDouble("end"), it.optDouble("conf", 1.0), unheard)
    }
    .filter { it.text.isNotEmpty() }
