// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.data

import com.comcinco.callscribe.R
import com.comcinco.callscribe.tr
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import android.util.Log
import androidx.core.content.edit
import com.comcinco.callscribe.engine.Stage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID

data class Progress(val stage: Stage, val fraction: Float)

/** Cada llamada es una carpeta privada con su audio y un call.json. */
class CallStore(private val context: Context) {
    private val root = File(context.filesDir, "calls").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

    private val _calls = MutableStateFlow(load())
    val calls: StateFlow<List<Call>> = _calls.asStateFlow()

    private val _progress = MutableStateFlow<Map<String, Progress>>(emptyMap())
    val progress: StateFlow<Map<String, Progress>> = _progress.asStateFlow()

    private val _lang = MutableStateFlow(readLang())
    val lang: StateFlow<String> = _lang.asStateFlow()

    private fun readLang() =
        prefs.getString("lang", null) ?: Locale.getDefault().language.takeIf { it in LANGS } ?: "es"

    /** Después de traer transcripciones de otra app o cambiar los ajustes. */
    @Synchronized
    fun reload() {
        _calls.value = load()
        _lang.value = readLang()
    }

    fun setLang(code: String) {
        prefs.edit { putString("lang", code) }
        _lang.value = code
    }

    fun get(id: String) = _calls.value.firstOrNull { it.id == id }
    fun audio(call: Call) = File(File(root, call.id), call.audioFile)

    fun setProgress(id: String, p: Progress?) = _progress.update { if (p == null) it - id else it + (id to p) }

    @Synchronized
    fun update(id: String, change: (Call) -> Call) {
        val old = get(id) ?: return
        val new = change(old)
        save(new)
        _calls.update { list -> list.map { if (it.id == id) new else it } }
    }

    @Synchronized
    fun delete(ids: Collection<String>) {
        ids.forEach { File(root, it).deleteRecursively() }
        _calls.update { list -> list.filterNot { it.id in ids } }
    }

    /** Copia la grabación a la app, para que la conversación siga funcionando aunque se borre el original. */
    suspend fun import(uri: Uri): Call = withContext(Dispatchers.IO) {
        val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment ?: tr(R.string.call)
        val id = UUID.randomUUID().toString()
        val dir = File(root, id).apply { mkdirs() }
        try {
            val ext = name.substringAfterLast('.', "").filter { it.isLetterOrDigit() }.take(5)
            val file = File(dir, if (ext.isEmpty()) "audio" else "audio.$ext")
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException(name)
            input.use { i -> file.outputStream().use { i.copyTo(it) } }
            val call = Call(
                id = id,
                title = name.substringBeforeLast('.').replace('_', ' ').trim().ifEmpty { tr(R.string.call) },
                addedAt = System.currentTimeMillis(),
                audioFile = file.name,
                lang = _lang.value,
                recordedAt = RecordedAt.fromName(name) ?: RecordedAt.fromAudio(file) ?: RecordedAt.fromSource(context, uri),
            )
            synchronized(this@CallStore) {
                save(call)
                _calls.update { listOf(call) + it }
            }
            call
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** Añade una llamada de una copia de seguridad, ya comprobada en [from]. Falso si ya estaba. */
    @Synchronized
    fun adopt(call: Call, from: File): Boolean {
        val target = File(root, call.id)
        if (target.exists()) return false
        if (!from.renameTo(target)) throw IOException("No se pudo guardar ${call.id}")
        _calls.update { list -> (list + call).sortedByDescending { it.addedAt } }
        return true
    }

    private fun save(call: Call) {
        val f = AtomicFile(File(File(root, call.id), "call.json"))
        val out = f.startWrite()
        try {
            out.write(call.toJson().toString().toByteArray())
            f.finishWrite(out)
        } catch (e: IOException) {
            f.failWrite(out)
            throw e
        }
    }

    private fun load(): List<Call> = root.listFiles().orEmpty().mapNotNull { dir ->
        try {
            Call.fromJson(JSONObject(String(AtomicFile(File(dir, "call.json")).readFully())))
        } catch (e: Exception) {
            Log.w("CallStore", "Se ignora ${dir.name}", e)
            null
        }
    }.sortedByDescending { it.addedAt }

    companion object {
        /** Idiomas del paquete en-es-it-pt de TinyASR. */
        val LANGS = linkedMapOf("es" to R.string.l_es, "en" to R.string.l_en, "it" to R.string.l_it, "pt" to R.string.l_pt)
    }
}
