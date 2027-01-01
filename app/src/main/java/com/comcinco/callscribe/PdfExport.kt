// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.withTranslation
import com.comcinco.callscribe.data.Bubble
import com.comcinco.callscribe.data.Call
import com.comcinco.callscribe.ui.ChatColors
import com.comcinco.callscribe.ui.clock
import com.comcinco.callscribe.ui.textOn
import com.comcinco.callscribe.data.RecordedAt
import java.io.File
import java.io.OutputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

/** La conversación en A4, con las mismas burbujas y colores que en la pantalla. El texto se puede buscar y copiar. */
class PdfExport(private val call: Call, private val audio: File, private val colors: ChatColors) {
    private val pages = mutableListOf(mutableListOf<(Canvas) -> Unit>())
    private var y = MARGIN

    private val ink = textOn(colors.wall).toArgb()
    private val title = paint(18f, ink, Typeface.BOLD)
    private val meta = paint(9.5f, faded(ink))
    private val summary = paint(11.5f, ink)

    fun write(out: OutputStream) {
        header()
        call.bubbles.forEachIndexed { i, b -> bubble(b, i == 0 || call.bubbles[i - 1].speaker != b.speaker) }
        val doc = PdfDocument()
        try {
            pages.forEachIndexed { i, ops ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(WIDTH.toInt(), HEIGHT.toInt(), i + 1).create())
                page.canvas.drawColor(colors.wall.toArgb())
                ops.forEach { it(page.canvas) }
                val n = "${i + 1} / ${pages.size}"
                page.canvas.drawText(n, WIDTH - MARGIN - meta.measureText(n), HEIGHT - 22f, meta)
                page.canvas.drawText("Callscribe", MARGIN, HEIGHT - 22f, meta)
                doc.finishPage(page)
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    private fun header() {
        block(call.title, title, 4f)
        block(date(), meta, 2f)
        block("${clock(call.durationMs)} · ${trn(R.plurals.n_messages, call.bubbles.size)}", meta, 6f)
        call.summary?.takeIf { it.isNotBlank() }?.let { block(it, summary, 6f) }
        y += 8f
    }

    private fun date(): String {
        val at = call.recordedAt ?: RecordedAt.fromName(call.title) ?: RecordedAt.fromAudio(audio)
        val phone = App.self.resources.configuration.locales[0]
        val locale = if (phone.language == tr(R.string.ui_lang)) phone else Locale.forLanguageTag(tr(R.string.ui_lang))
        val text = DateFormat.getDateTimeInstance(DateFormat.FULL, DateFormat.SHORT, locale).format(Date(at ?: call.addedAt))
        // Si no se sabe cuándo se grabó, se dice que es otra fecha.
        return tr(if (at != null) R.string.pdf_recorded else R.string.pdf_added, text)
    }

    private fun block(text: String, p: TextPaint, after: Float) {
        val l = layout(text, p, WIDTH - 2 * MARGIN)
        val at = y
        pages.last() += { c -> c.withTranslation(MARGIN, at) { l.draw(c) } }
        y += l.height + after
    }

    private fun bubble(b: Bubble, firstOfTurn: Boolean) {
        val mine = b.speaker == call.me
        val fg = (if (mine) colors.onMine else colors.onTheirs).toArgb()
        val body = paint(11f, fg)
        val small = paint(8f, faded(fg))
        val name = paint(8.5f, fg, Typeface.BOLD)
        val who = if (firstOfTurn) tr(if (mine) R.string.me else R.string.other) else null
        val time = clock((b.start * 1000).toLong())
        val whole = layout(styled(b, fg), body, INNER)
        val n = whole.lineCount
        val inner = ceil(maxOf((0 until n).maxOf { whole.getLineWidth(it) }, who?.let(name::measureText) ?: 0f, small.measureText(time)))
        val x = if (mine) WIDTH - MARGIN - inner - 2 * PAD_X else MARGIN

        y += if (firstOfTurn) 9f else 3f
        var from = 0
        while (from < n) {
            val label = if (from == 0 && who != null) NAME_H else 0f
            fun height(to: Int) = 2 * PAD_Y + label + whole.getLineBottom(to - 1) - whole.getLineTop(from) + if (to == n) TIME_H else 0f
            var to = from
            while (to < n && y + height(to + 1) <= HEIGHT - BOTTOM) to++
            // No deja una línea suelta al final de la página si el mensaje cabe mejor en la siguiente.
            if (y > MARGIN && (to == from || to < n && to - from < 2)) {
                pages += mutableListOf<(Canvas) -> Unit>()
                y = MARGIN
                continue
            }
            if (to == from) to++ // una línea más alta que la página: imposible, pero no se queda en bucle
            val text = styled(b, fg).subSequence(whole.getLineStart(from), whole.getLineEnd(to - 1))
            val part = layout(text, body, INNER)
            val top = y
            val h = height(to)
            val first = from == 0
            val last = to == n
            pages.last() += { c ->
                c.drawPath(shape(RectF(x, top, x + inner + 2 * PAD_X, top + h), mine, first && firstOfTurn),
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (if (mine) colors.mine else colors.theirs).toArgb() })
                if (first && who != null) c.drawText(who, x + PAD_X, top + PAD_Y + 8f, name)
                c.withTranslation(x + PAD_X, top + PAD_Y + label) { part.draw(c) }
                if (last) c.drawText(time, x + PAD_X + inner - small.measureText(time), top + h - PAD_Y - 0.5f, small)
            }
            y += h
            from = to
        }
    }

    private fun styled(b: Bubble, fg: Int) = SpannableString(b.text).apply {
        var at = 0
        for (w in b.words) {
            if (w.unheard) {
                setSpan(StyleSpan(Typeface.ITALIC), at, at + w.text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(faded(fg)), at, at + w.text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            at += w.text.length + 1
        }
    }

    /** El pico de arriba marca quién empieza a hablar, igual que en la pantalla. */
    private fun shape(r: RectF, mine: Boolean, tail: Boolean) = Path().apply {
        val t = if (tail) 3f else RADIUS
        val left = if (mine) RADIUS else t
        val right = if (mine) t else RADIUS
        addRoundRect(r, floatArrayOf(left, left, right, right, RADIUS, RADIUS, RADIUS, RADIUS), Path.Direction.CW)
    }

    private fun layout(text: CharSequence, p: TextPaint, width: Float) =
        StaticLayout.Builder.obtain(text, 0, text.length, p, width.toInt()).setLineSpacing(0f, 1.12f).setIncludePad(false).build()

    private fun paint(size: Float, color: Int, style: Int = Typeface.NORMAL) =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(Typeface.SANS_SERIF, style)
        }

    private fun faded(c: Int) = (c and 0xFFFFFF) or (0xB8 shl 24)

    companion object {
        private const val WIDTH = 595f
        private const val HEIGHT = 842f
        private const val MARGIN = 36f
        private const val BOTTOM = 44f
        private const val INNER = 350f
        private const val PAD_X = 10f
        private const val PAD_Y = 7f
        private const val NAME_H = 13f
        private const val TIME_H = 11f
        private const val RADIUS = 12f

        fun fileName(call: Call) = call.title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").trim().take(80).ifEmpty { "Callscribe" } + ".pdf"
    }
}
