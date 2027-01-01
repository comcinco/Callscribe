// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import androidx.core.content.edit
import com.comcinco.callscribe.models.ModelId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** Identificador que tuvo la app hasta la 1.0. Android trata la nueva como otra app, con sus datos aparte. */
const val OLD_ID = "com.comcinco.llamadachat"
/** La única app que trae los datos de aquella; la de F-Droid lleva otra firma y usa la copia de seguridad. */
private const val HEIR_ID = "com.comcinco.callscribe"
private val SOURCE: Uri = Uri.parse("content://$OLD_ID.handover")
private const val INVENTORY = "inventory"

private fun callsDir(c: Context) = File(c.filesDir, "calls")
private fun modelsDir(c: Context) = File(c.noBackupFilesDir, "models")

/** En la versión puente: deja que la app nueva, y solo ella, lea las transcripciones, los ajustes y los modelos. */
class HandoverProvider : ContentProvider() {
    private fun guard(): Context {
        val c = requireNotNull(context)
        if (c.packageManager.checkSignatures(Binder.getCallingUid(), Process.myUid()) != PackageManager.SIGNATURE_MATCH)
            throw SecurityException("Firma distinta")
        return c
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val c = guard()
        if (method != INVENTORY) return null
        val files = callsDir(c).listFiles().orEmpty().filter { File(it, "call.json").isFile }
            .flatMap { d -> d.listFiles().orEmpty().filter { it.isFile }.map { "calls/${d.name}/${it.name}" to it.length() } } +
            modelsDir(c).walkTopDown().filter { it.isFile }.map { "models/${it.relativeTo(modelsDir(c)).path}" to it.length() }
        return Bundle().apply {
            putStringArray("paths", files.map { it.first }.toTypedArray())
            putLongArray("sizes", files.map { it.second }.toLongArray())
            for (name in listOf("ajustes", "modelos")) putBundle(name, Bundle().apply {
                c.getSharedPreferences(name, Context.MODE_PRIVATE).all.forEach { (k, v) ->
                    when (v) {
                        is String -> putString(k, v)
                        is Int -> putInt(k, v)
                        is Long -> putLong(k, v)
                        is Boolean -> putBoolean(k, v)
                    }
                }
            })
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val c = guard()
        val parts = uri.pathSegments
        val root = when (parts.firstOrNull()) {
            "calls" -> callsDir(c)
            "models" -> modelsDir(c)
            else -> throw FileNotFoundException()
        }.canonicalFile
        val file = File(root, parts.drop(1).joinToString("/")).canonicalFile
        if (!file.startsWith(root)) throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun onCreate() = true
    override fun getType(uri: Uri): String? = null
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

sealed interface Handover {
    data object None : Handover
    /** Esta es la app anterior. */
    data object Old : Handover
    /** La anterior está instalada pero no responde: no es la versión puente, o el móvil no la deja arrancar. */
    data object Unreachable : Handover
    data class Offer(val calls: Int, val bytes: Long) : Handover
    data class Running(val fraction: Float) : Handover
    data class Failed(val message: String) : Handover
    data class Done(val modelsSkipped: Boolean) : Handover
}

/** En la app nueva: copia lo que guardó la anterior, sin tocarlo allí. */
class HandoverImporter(private val app: App) {
    private val prefs = app.getSharedPreferences("traspaso", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(Dispatchers.IO)
    private val _state = MutableStateFlow<Handover>(Handover.None)
    val state: StateFlow<Handover> = _state.asStateFlow()

    private fun installed() = try {
        app.packageManager.getPackageInfo(OLD_ID, 0); true
    } catch (e: PackageManager.NameNotFoundException) { false }

    private fun inventory(): Bundle? = try {
        app.contentResolver.call(SOURCE, INVENTORY, null, null)
    } catch (e: RuntimeException) {
        Log.w("Handover", "La app anterior no responde", e)
        null
    }

    fun check() {
        if (app.packageName == OLD_ID) { _state.value = Handover.Old; return }
        if (app.packageName != HEIR_ID) return
        if (_state.value is Handover.Running) return
        scope.launch {
            val now = when {
                !installed() -> Handover.None
                prefs.getBoolean("done", false) -> Handover.Done(prefs.getBoolean("skipped", false))
                else -> inventory()?.let { b ->
                    val paths = b.getStringArray("paths").orEmpty()
                    Handover.Offer(paths.count { it.startsWith("calls/") && it.endsWith("/call.json") }, b.getLongArray("sizes")?.sum() ?: 0)
                } ?: Handover.Unreachable
            }
            if (_state.value !is Handover.Running) _state.value = now
        }
    }

    fun start(onDone: () -> Unit) {
        if (_state.value is Handover.Running) return
        _state.value = Handover.Running(0f)
        scope.launch {
            _state.value = try {
                val skipped = copyAll()
                prefs.edit(commit = true) { putBoolean("done", true).putBoolean("skipped", skipped) }
                app.store.reload()
                app.settings.reload()
                app.models.reload()
                launch(Dispatchers.Main) { onDone() }
                Handover.Done(skipped)
            } catch (e: Exception) {
                Log.e("Handover", "Falló el traspaso", e)
                app.store.reload()
                Handover.Failed(tr(R.string.h_failed))
            }
        }
    }

    /** Devuelve true si algún modelo no cabía y habrá que descargarlo. */
    private fun copyAll(): Boolean {
        val b = inventory() ?: throw IOException("La app anterior no responde")
        val sizes = b.getStringArray("paths").orEmpty().zip((b.getLongArray("sizes") ?: LongArray(0)).toList()).toMap()
        val models = b.getBundle("modelos") ?: Bundle()
        val total = sizes.values.sum().coerceAtLeast(1)
        var copied = 0L

        // Cada carpeta se copia aparte y aparece de golpe, ya completa.
        fun copyDir(prefix: String, target: File) {
            val files = sizes.filterKeys { it.startsWith("$prefix/") }
            if (!target.exists()) {
                val tmp = File(app.noBackupFilesDir, "traspaso").apply { deleteRecursively(); mkdirs() }
                for ((path, size) in files) {
                    val out = File(tmp, path.removePrefix("$prefix/"))
                    val input = app.contentResolver.openInputStream(SOURCE.buildUpon().appendEncodedPath(Uri.encode(path, "/")).build())
                        ?: throw IOException("No se puede leer $path")
                    input.use { i -> out.outputStream().use { o ->
                        val buf = ByteArray(1 shl 20)
                        while (true) {
                            val n = i.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            copied += n
                            _state.value = Handover.Running((copied.toFloat() / total).coerceAtMost(1f))
                        }
                    } }
                    if (out.length() != size) throw IOException("$path ha llegado incompleto")
                }
                target.parentFile?.mkdirs()
                if (!tmp.renameTo(target)) throw IOException("No se pudo guardar $prefix")
            }
        }

        sizes.keys.filter { it.startsWith("calls/") }.map { it.split('/')[1] }.distinct()
            .forEach { copyDir("calls/$it", File(callsDir(app), it)) }
        b.getBundle("ajustes")?.let { old ->
            app.getSharedPreferences("ajustes", Context.MODE_PRIVATE).edit(commit = true) {
                old.keySet().forEach { k ->
                    @Suppress("DEPRECATION")
                    when (val v = old.get(k)) {
                        is String -> putString(k, v)
                        is Int -> putInt(k, v)
                        is Boolean -> putBoolean(k, v)
                    }
                }
            }
        }
        var skipped = false
        for (id in ModelId.entries) {
            val dir = models.getString("${id.name}.dir") ?: continue
            if (app.models.state.value.getValue(id).installed != null) continue
            val prefix = "models/${id.name}/$dir"
            val size = sizes.filterKeys { it.startsWith("$prefix/") }.values.sum()
            if (size == 0L) continue
            if (app.noBackupFilesDir.usableSpace < size + 300_000_000) { skipped = true; continue }
            copyDir(prefix, File(modelsDir(app), "${id.name}/$dir"))
            app.getSharedPreferences("modelos", Context.MODE_PRIVATE).edit(commit = true) {
                putString("${id.name}.dir", dir)
                putString("${id.name}.version", models.getString("${id.name}.version"))
            }
        }
        return skipped
    }
}
