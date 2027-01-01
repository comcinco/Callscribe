// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.models

import com.comcinco.callscribe.R
import com.comcinco.callscribe.tr
import com.comcinco.callscribe.Problem
import android.os.SystemClock
import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.comcinco.callscribe.engine.Native
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

data class ModelState(
    val installed: String? = null,
    val bytesOnDisk: Long = 0,
    val remote: Remote? = null,
    /** Pedido por el usuario; lo descarga el servicio. */
    val wanted: Boolean = false,
    val progress: Float? = null,
    val error: String? = null,
    /** Versión nueva que el usuario no ha querido al preguntarle. */
    val declined: String? = null,
) {
    val updateAvailable get() = installed != null && remote != null && remote.version != installed
    val askUpdate get() = updateAvailable && !wanted && error == null && remote?.version != declined
}

val Map<ModelId, ModelState>.ready get() = all { (id, s) -> !id.required || s.installed != null }

/** Modelos instalados. Cada versión va en su carpeta y solo sustituye a la anterior cuando ya se ha podido cargar. */
class ModelStore(private val context: Context, private val source: ModelSource = ModelSource()) {
    private val root = File(context.noBackupFilesDir, "models").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("modelos", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(ModelId.entries.associateWith { read(it) })
    val state: StateFlow<Map<ModelId, ModelState>> = _state.asStateFlow()

    private val _checking = MutableStateFlow(false)
    val checking: StateFlow<Boolean> = _checking.asStateFlow()

    /** Están los que hacen falta para transcribir. */
    val ready get() = _state.value.ready
    val canSummarize get() = _state.value.getValue(ModelId.SUMMARY).installed != null
    val nextWanted get() = _state.value.entries.firstOrNull { it.value.wanted }?.key

    fun file(id: ModelId, name: String): File =
        File(folder(id) ?: throw Problem(R.string.e_no_model), name)

    fun want(ids: Collection<ModelId>) = ids.forEach { set(it) { s -> s.copy(wanted = true, error = null) } }
    fun cancel(id: ModelId) = set(id) { it.copy(wanted = false, progress = null) }

    fun reload() = ModelId.entries.forEach { id -> set(id) { read(id).copy(remote = it.remote, wanted = it.wanted && read(id).installed == null) } }

    fun delete(id: ModelId) {
        prefs.edit(commit = true) { remove("${id.name}.dir").remove("${id.name}.version") }
        File(root, id.name).deleteRecursively()
        _state.update { it + (id to read(id).copy(remote = it[id]?.remote)) }
    }

    /** Mira si hay versiones nuevas. Devuelve false si no hay conexión. */
    suspend fun check(): Boolean = withContext(Dispatchers.IO) {
        if (!_checking.compareAndSet(false, true)) return@withContext true
        try {
            var ok = true
            for (id in ModelId.entries) {
                // El opcional no se consulta si no se usa.
                if (!id.required && _state.value.getValue(id).installed == null) continue
                try {
                    val r = source.latest(id, sure = true)
                    set(id) { it.copy(remote = r) }
                } catch (e: IOException) {
                    Log.w("ModelStore", "No se pudo comprobar $id", e)
                    ok = false
                }
            }
            checkedAt = SystemClock.elapsedRealtime()
            ok
        } finally {
            _checking.value = false
        }
    }

    private var checkedAt = -1L

    /** Al entrar en la app. Si se sale y se vuelve enseguida no se repite. */
    suspend fun checkOnEntry() {
        val recent = checkedAt >= 0 && SystemClock.elapsedRealtime() - checkedAt < RECENT
        if (_state.value.values.any { it.installed != null } && !recent) check()
    }

    /** Ya se ha dicho que no a estas versiones: no se vuelve a preguntar por ellas. */
    fun decline(ids: Collection<ModelId>) {
        prefs.edit { ids.forEach { id -> putString("${id.name}.declined", _state.value.getValue(id).remote?.version) } }
        ids.forEach { id -> set(id) { it.copy(declined = it.remote?.version) } }
    }

    /** Bloquea: lo llama el servicio desde su hilo, así nunca coincide con una transcripción. */
    fun install(id: ModelId, stopped: () -> Boolean) {
        val dir = File(File(root, id.name), UUID.randomUUID().toString())
        val go = { !stopped() && _state.value.getValue(id).wanted }
        try {
            set(id) { it.copy(progress = 0f) }
            val remote = source.latest(id)
            set(id) { it.copy(remote = remote) }
            var shown = 0
            source.download(id, remote, dir, File(root, "${id.name}.partial")) { p ->
                val percent = (p * 100).toInt()
                if (percent != shown) {
                    shown = percent
                    set(id) { if (it.wanted) it.copy(progress = p) else it }
                }
                go()
            }
            // Un modelo nuevo podría no servir para esta versión de la app: si no carga, sigue el anterior.
            try {
                when (id) {
                    ModelId.TEXT -> Native.checkText(File(dir, id.files[0]).path, File(dir, id.files[1]).path)
                    ModelId.VOICES -> Native.checkVoices(File(dir, id.files[0]).path)
                    ModelId.SUMMARY -> Native.checkSummary(File(dir, id.files[0]).path, context.applicationInfo.nativeLibraryDir)
                }
            } catch (e: RuntimeException) {
                throw Problem(R.string.e_model_incompatible, cause = e)
            }
            prefs.edit(commit = true) { putString("${id.name}.dir", dir.name).putString("${id.name}.version", remote.version) }
            dir.parentFile?.listFiles()?.filter { it != dir }?.forEach { it.deleteRecursively() }
            set(id) { read(id).copy(remote = remote) }
        } catch (e: java.util.concurrent.CancellationException) {
            dir.deleteRecursively()
            set(id) { it.copy(progress = null) }
        } catch (e: Exception) {
            Log.e("ModelStore", "Falló la descarga de $id", e)
            dir.deleteRecursively()
            val text = when (e) {
                is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketException,
                is java.net.SocketTimeoutException -> tr(R.string.e_offline)
                is Problem -> e.text()
                else -> tr(R.string.e_download)
            }
            set(id) { it.copy(wanted = false, progress = null, error = text) }
        }
    }

    private fun folder(id: ModelId): File? = prefs.getString("${id.name}.dir", null)
        ?.let { File(File(root, id.name), it) }?.takeIf { d -> id.files.all { File(d, it).isFile } }

    private fun read(id: ModelId): ModelState {
        val dir = folder(id) ?: return ModelState()
        return ModelState(prefs.getString("${id.name}.version", null), id.files.sumOf { File(dir, it).length() }, declined = prefs.getString("${id.name}.declined", null))
    }

    private fun set(id: ModelId, f: (ModelState) -> ModelState) = _state.update { it + (id to f(it.getValue(id))) }

    private companion object {
        const val RECENT = 15 * 60 * 1000L
    }
}
