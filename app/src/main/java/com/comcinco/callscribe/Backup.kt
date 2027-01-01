// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.core.content.edit
import com.comcinco.callscribe.data.Call
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Formato de la copia: un ZIP con callscribe.json (ajustes) y una carpeta calls/ID por llamada, con su audio y su
 * call.json. Los modelos no van: se vuelven a descargar.
 */
object BackupZip {
    private const val INFO = "callscribe.json"
    private const val CALL = "call.json"
    private const val FORMAT = 1
    private val ENTRY = Regex("calls/([A-Za-z0-9-]{1,64})/([A-Za-z0-9][A-Za-z0-9._-]{0,63})")

    fun write(out: OutputStream, settings: JSONObject, calls: List<Pair<Call, File>>) = ZipOutputStream(out.buffered()).use { zip ->
        fun entry(name: String, body: (OutputStream) -> Unit) {
            zip.putNextEntry(ZipEntry(name))
            body(zip)
            zip.closeEntry()
        }
        entry(INFO) { it.write(JSONObject().put("format", FORMAT).put("settings", settings).toString().toByteArray()) }
        for ((call, audio) in calls) {
            if (!audio.isFile) continue // borrada mientras se hacía la copia
            entry("calls/${call.id}/$CALL") { it.write(call.toJson().toString().toByteArray()) }
            entry("calls/${call.id}/${audio.name}") { o -> audio.inputStream().use { it.copyTo(o) } }
        }
    }

    /**
     * Lo extrae todo en [tmp], que debe estar vacía, y da los ajustes y las llamadas completas.
     * El archivo puede venir de cualquier sitio: se ignora toda ruta que no tenga la forma esperada.
     */
    fun read(input: InputStream, tmp: File): Pair<JSONObject, List<Pair<Call, File>>> {
        var settings: JSONObject? = null
        val dirs = linkedSetOf<File>()
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == INFO) {
                    val info = JSONObject(String(zip.readBytes()))
                    if (info.getInt("format") > FORMAT) throw IOException("Copia de una versión posterior")
                    settings = info.getJSONObject("settings")
                } else ENTRY.matchEntire(e.name)?.destructured?.let { (id, file) ->
                    val dir = File(tmp, id).apply { mkdirs() }
                    File(dir, file).outputStream().use { zip.copyTo(it) }
                    dirs += dir
                }
            }
        }
        val calls = dirs.mapNotNull { dir ->
            try {
                val call = Call.fromJson(JSONObject(File(dir, CALL).readText()))
                (call to dir).takeIf { call.id == dir.name && call.audioFile != CALL && call.audioFile in dir.list().orEmpty() }
            } catch (e: Exception) { null }
        }
        return (settings ?: throw IOException("No es una copia de Callscribe")) to calls
    }
}

sealed interface BackupState {
    data object Idle : BackupState
    data class Running(val text: String) : BackupState
    data class Finished(val text: String) : BackupState
}

/** Guarda todas las llamadas en un archivo y las recupera en otra instalación, aunque lleve otra firma. */
class Backup(private val app: App) {
    private val prefs = app.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(Dispatchers.IO)
    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state.asStateFlow()

    fun seen() { if (_state.value is BackupState.Finished) _state.value = BackupState.Idle }

    private fun run(running: Int, failed: Int, work: () -> String) {
        if (_state.value is BackupState.Running) return
        _state.value = BackupState.Running(tr(running))
        scope.launch {
            _state.value = BackupState.Finished(
                try { work() } catch (e: Exception) {
                    Log.e("Backup", "Falló la copia", e)
                    tr(failed)
                }
            )
        }
    }

    fun save(to: Uri) = run(R.string.backup_running, R.string.backup_failed) {
        val settings = JSONObject()
        prefs.all.filterKeys(::known).forEach { (k, v) -> settings.put(k, v) }
        val out = app.contentResolver.openOutputStream(to, "wt") ?: throw IOException("$to")
        BackupZip.write(out, settings, app.store.calls.value.map { it to app.store.audio(it) })
        tr(R.string.backup_done)
    }

    fun restore(from: Uri, onDone: () -> Unit) = run(R.string.restore_running, R.string.restore_failed) {
        val tmp = File(app.noBackupFilesDir, "restaurar").apply { deleteRecursively(); mkdirs() }
        try {
            val input = app.contentResolver.openInputStream(from) ?: throw IOException("$from")
            val (settings, calls) = BackupZip.read(input, tmp)
            val added = calls.count { (call, dir) -> app.store.adopt(call, dir) }
            prefs.edit(commit = true) {
                settings.keys().asSequence().filter(::known).forEach { k ->
                    when (val v = settings.get(k)) {
                        is String -> putString(k, v)
                        is Int -> putInt(k, v)
                        is Boolean -> putBoolean(k, v)
                    }
                }
            }
            app.settings.reload()
            app.store.reload()
            scope.launch(Dispatchers.Main) { onDone() }
            if (added == 0) tr(R.string.restore_nothing) else trn(R.plurals.n_restored, added)
        } finally {
            tmp.deleteRecursively()
        }
    }

    companion object {
        private val TEXTS = setOf("mode", "palette", "lang", "marksExplained", "summaryDeclined")
        private fun known(key: String) = key in TEXTS || key.startsWith("color.")
        fun fileName() = "Callscribe ${LocalDate.now()}.zip"
    }
}
