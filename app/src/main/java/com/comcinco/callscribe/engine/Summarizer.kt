// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.engine

import com.comcinco.callscribe.data.Bubble

/** Descripción corta de una llamada con el modelo de resúmenes (Gemma 4 E2B). */
object Summarizer {
    /** Con menos palabras no hay nada que resumir y el modelo se lo inventaría. */
    private const val MIN_WORDS = 8

    /** La conversación tal como la lee el modelo, o null si es demasiado corta. */
    fun talk(bubbles: List<Bubble>): String? {
        val lines = bubbles.mapNotNull { b ->
            val text = b.words.filterNot { it.unheard }.joinToString(" ") { it.text }
            if (text.isEmpty()) null else "${"AB"[b.speaker]}: $text"
        }
        // Cada línea lleva «A:» o «B:» delante.
        return lines.joinToString("\n").takeIf { t -> t.split(' ', '\n').size - lines.size >= MIN_WORDS }
    }

    fun run(model: String, libs: String, lang: String, bubbles: List<Bubble>, onProgress: (Float) -> Boolean): String {
        val talk = talk(bubbles) ?: return ""
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)
        return clean(String(Native.summarize(model, libs, before(lang), talk.toByteArray(), AFTER, threads) { onProgress(it) }))
    }

    internal fun clean(s: String): String {
        val t = s.replace("\uFFFD", "").replace("**", "").trim().replace(Regex("^(Asunto|Subject|Assunto|Oggetto):"), "").trim(' ', '"', '«', '»', '.', '-')
        val short = if (t.length <= 140) t else t.take(140).substringBeforeLast(' ') + "…"
        return short.replaceFirstChar { it.uppercase() }
    }

    /** Instrucciones y tres ejemplos, con el formato de conversación de Gemma 4. El resumen sale en [lang], hablen lo que hablen. */
    internal fun before(lang: String): String {
        val p = PROMPTS[lang] ?: PROMPTS.getValue("en")
        val examples = TALKS.zip(p.answers).joinToString("") { (t, a) -> "<|turn>user\n${p.call}:\n$t<turn|>\n<|turn>model\n$a<turn|>\n" }
        return "<|turn>system\n${p.rules}<turn|>\n$examples<|turn>user\n${p.call}:\n"
    }

    private class Prompt(val rules: String, val call: String, val answers: List<String>)

    private val TALKS = listOf(
        """
        |A: Hola, buenas, llamaba para reservar una mesa para esta noche.
        |B: Sí, ¿para cuántas personas?
        |A: Seis, a las nueve y media si puede ser.
        |B: A las nueve y media lo tengo completo, le puedo ofrecer a las diez.
        |A: Vale, a las diez está bien. A nombre de Ruiz.
        """,
        """
        |A: Oye, ¿has podido mirar lo del informe?
        |B: No, qué va, he estado liado toda la mañana con los de contabilidad.
        |A: Es que lo necesito antes del viernes, que viene el jefe.
        |B: Vale, te lo mando mañana sin falta.
        """,
        """
        |A: Good morning, I'm calling about the flat you are renting.
        |B: Sorry, it was rented yesterday.
        |A: Oh, okay. Thank you anyway.
        """,
    ).map { it.trimMargin().trim() }

    private val PROMPTS = mapOf(
        "es" to Prompt(
            "Resumes llamadas de teléfono. Escribe en español el asunto de la llamada en una sola frase de 5 a 12 palabras: el motivo principal y en qué han quedado. Usa solo lo que se dice.",
            "Llamada",
            listOf(
                "Reserva de mesa para seis esta noche a las diez",
                "El informe pendiente estará listo mañana, antes del viernes",
                "Pregunta por un piso en alquiler que ya no está libre",
            ),
        ),
        "en" to Prompt(
            "You summarize phone calls. Write in English the subject of the call in a single sentence of 5 to 12 words: the main reason and what was agreed. Use only what is said.",
            "Call",
            listOf(
                "Table booking for six tonight at ten",
                "The pending report will be ready tomorrow, before Friday",
                "Asks about a flat for rent that is no longer available",
            ),
        ),
        "pt" to Prompt(
            "Resumes chamadas telefónicas. Escreve em português o assunto da chamada numa só frase de 5 a 12 palavras: o motivo principal e o que ficou combinado. Usa só o que se diz.",
            "Chamada",
            listOf(
                "Reserva de mesa para seis esta noite às dez",
                "O relatório pendente estará pronto amanhã, antes de sexta-feira",
                "Pergunta por um apartamento para arrendar que já não está livre",
            ),
        ),
        "it" to Prompt(
            "Riassumi telefonate. Scrivi in italiano l'oggetto della chiamata in una sola frase di 5-12 parole: il motivo principale e cosa si è deciso. Usa solo quello che viene detto.",
            "Chiamata",
            listOf(
                "Prenotazione di un tavolo per sei stasera alle dieci",
                "La relazione in sospeso sarà pronta domani, prima di venerdì",
                "Chiede di un appartamento in affitto che non è più libero",
            ),
        ),
    )
    private val AFTER = "<turn|>\n<|turn>model\n"
}
