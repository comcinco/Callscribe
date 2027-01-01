// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import com.comcinco.callscribe.data.Bubble
import com.comcinco.callscribe.data.Call
import com.comcinco.callscribe.data.Status
import com.comcinco.callscribe.data.Word
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun call(id: String) = Call(
        id = id, title = "Clínica", addedAt = 5, audioFile = "audio.ogg", lang = "es", status = Status.DONE, recordedAt = 7,
        bubbles = listOf(Bubble(1, listOf(Word("Hola", 0.0, 0.5, 0.3)))), peaks = listOf(1, 2), summary = "Cita", summaryEdited = true,
    )

    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { b ->
        ZipOutputStream(b).use { z -> entries.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray().inputStream()

    private val info = "callscribe.json" to """{"format":1,"settings":{}}"""

    @Test fun idaYVuelta() {
        val audio = tmp.newFile("audio.ogg").apply { writeBytes(ByteArray(300_000) { (it * 31).toByte() }) }
        val out = ByteArrayOutputStream()
        BackupZip.write(out, JSONObject().put("lang", "it").put("color.MINE", -5), listOf(call("a-1") to audio, call("borrada") to File("/no/existe")))
        val (settings, calls) = BackupZip.read(out.toByteArray().inputStream(), tmp.newFolder())
        assertEquals("it", settings.getString("lang"))
        assertEquals(-5, settings.getInt("color.MINE"))
        assertEquals(listOf(call("a-1")), calls.map { it.first })
        assertArrayEquals(audio.readBytes(), File(calls[0].second, "audio.ogg").readBytes())
    }

    @Test fun rutasPeligrosas() {
        val dir = tmp.newFolder("raiz", "dentro")
        val evil = call("x").copy(audioFile = "../../fuera").toJson().toString()
        val (_, calls) = BackupZip.read(
            zip(info, "../fuera" to "x", "calls/../fuera" to "x", "calls/../../fuera" to "x", "calls/x/../../fuera" to "x", "/calls/x/fuera" to "x", "calls/x/call.json" to evil), dir)
        assertEquals(0, calls.size)
        assertFalse(dir.parentFile!!.walk().any { it.name == "fuera" })
    }

    @Test fun incompletasYAjenas() {
        val ok = call("y").toJson().toString()
        assertEquals(0, BackupZip.read(zip(info, "calls/y/call.json" to ok), tmp.newFolder()).second.size)
        assertEquals(0, BackupZip.read(zip(info, "calls/z/call.json" to ok, "calls/z/audio.ogg" to "a"), tmp.newFolder()).second.size)
        assertThrows(IOException::class.java) { BackupZip.read(zip("foto.jpg" to "x"), tmp.newFolder()) }
        assertThrows(IOException::class.java) { BackupZip.read("no es un zip".byteInputStream(), tmp.newFolder()) }
        assertThrows(IOException::class.java) { BackupZip.read(zip("callscribe.json" to """{"format":2,"settings":{}}"""), tmp.newFolder()) }
    }
}
