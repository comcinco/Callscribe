// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Cuándo se grabó una llamada. */
object RecordedAt {
    // Fecha y hora seguidas o separadas. El desfase horario (+0100) no se confunde con un teléfono (+34600…).
    private val NAME = Regex(
        """(?<!\d)(20\d\d)[-_. ]?(\d\d)[-_. ]?(\d\d)[-_. T]{0,3}(\d\d)[-_.:h ]?(\d\d)[-_.:m ]?(\d\d)(?:\.\d{1,3})?(?:([+-]\d{4})(?!\d)|(?!\d))"""
    )

    /** La que escribe la grabadora en el nombre del archivo, p. ej. 20261231_181720.123+0100_in_+34600123456. */
    fun fromName(name: String, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val m = NAME.find(name) ?: return null
        return try {
            val n = (1..6).map { m.groupValues[it].toInt() }
            val at = LocalDateTime.of(n[0], n[1], n[2], n[3], n[4], n[5])
            val offset = m.groupValues[7].takeIf { it.isNotEmpty() }?.let(ZoneOffset::of)
            (if (offset != null) at.toInstant(offset) else at.atZone(zone).toInstant()).toEpochMilli()
        } catch (e: DateTimeException) { // números que no son una fecha
            null
        }
    }

    /** La que lleva dentro el archivo de audio, si la lleva. */
    fun fromAudio(file: File): Long? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.path)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.let(::parseMetadata)
        } catch (e: RuntimeException) {
            null
        } finally {
            r.release()
        }
    }

    internal fun parseMetadata(s: String): Long? = try {
        // Sin fecha, los MP4 dicen 1904 o 1970.
        OffsetDateTime.parse(s, DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss[.SSS]X")).takeIf { it.year >= 2000 }?.toInstant()?.toEpochMilli()
    } catch (e: DateTimeException) {
        null
    }

    /** La última modificación del archivo original, según la app que lo comparte. */
    fun fromSource(context: Context, uri: Uri): Long? = try {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            fun long(name: String) = c.getColumnIndex(name).takeIf { it >= 0 && !c.isNull(it) }?.let(c::getLong)?.takeIf { it > 0 }
            if (c.moveToFirst()) long("last_modified") ?: long("date_modified")?.times(1000) else null
        }
    } catch (e: RuntimeException) {
        null
    }
}
