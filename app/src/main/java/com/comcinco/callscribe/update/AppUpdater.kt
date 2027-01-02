// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.update

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import com.comcinco.callscribe.BuildConfig
import com.comcinco.callscribe.Problem
import com.comcinco.callscribe.R
import com.comcinco.callscribe.tr
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UpdateState(
    /** Versión más nueva que la instalada. */
    val release: Release? = null,
    /** Se está preguntando, descargando o instalando. */
    val open: Boolean = false,
    val checking: Boolean = false,
    val progress: Float? = null,
    /** Ya descargada y comprobada. */
    val apk: File? = null,
    /** El instalador ya se ha abierto una vez; volver a abrirlo lo decide el usuario. */
    val launched: Boolean = false,
    val error: String? = null,
)

/**
 * Actualiza la app con la última versión publicada en GitHub. Solo en los APK que se reparten allí ([ENABLED]): de la de
 * F-Droid se encarga F-Droid. Nada se descarga ni se instala sin que el usuario lo pida, y Android solo acepta el APK si
 * lleva la misma firma.
 */
class AppUpdater(private val context: Context, private val source: ReleaseSource = ReleaseSource()) {
    private val prefs = context.getSharedPreferences("actualizaciones", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dir = File(context.cacheDir, "update")
    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var checkedAt = -1L

    /**
     * Al entrar en la app: pregunta solo si hay una versión nueva a la que no se ha dicho ya que no. No depende de la
     * pantalla: si se gira mientras busca, el aviso sale igual.
     */
    fun checkOnEntry() {
        val recent = checkedAt >= 0 && SystemClock.elapsedRealtime() - checkedAt < RECENT
        if (!ENABLED || recent || _state.value.open) return
        scope.launch {
            if (check()) _state.update { s -> s.copy(open = s.open || s.release != null && s.release.version != prefs.getString(DECLINED, null)) }
        }
    }

    /** A petición del usuario. Devuelve lo que hay que decirle, o null si se le pregunta si quiere actualizar. */
    suspend fun checkNow(): String? = when {
        !check() -> tr(R.string.check_failed)
        _state.value.release == null -> tr(R.string.check_latest)
        else -> {
            _state.update { it.copy(open = true) }
            null
        }
    }

    private suspend fun check(): Boolean = withContext(Dispatchers.IO) {
        _state.update { it.copy(checking = true) }
        try {
            val r = source.latest()?.takeIf { isNewer(it.version, BuildConfig.VERSION_NAME) }
            checkedAt = SystemClock.elapsedRealtime()
            if (r == null) dir.deleteRecursively() // El APK que se acaba de instalar.
            _state.update { if (it.progress != null || it.release == r) it else UpdateState(r) }
            true
        } catch (e: IOException) {
            Log.w("AppUpdater", "No se pudo comprobar", e)
            false
        } finally {
            _state.update { it.copy(checking = false) }
        }
    }

    /** «Ahora no», o cancelar la descarga. No se vuelve a preguntar por esta versión, pero se puede buscar a mano. */
    fun close() {
        _state.value.release?.let { prefs.edit { putString(DECLINED, it.version) } }
        _state.update { it.copy(open = false, progress = null, error = null, launched = false) }
    }

    fun download() {
        val r = _state.value.release ?: return
        if (_state.value.progress != null) return
        _state.update { it.copy(progress = 0f, error = null, apk = null, launched = false) }
        scope.launch {
            try {
                dir.deleteRecursively()
                dir.mkdirs()
                val apk = File(dir, "Callscribe-${r.version.filter { it.isLetterOrDigit() || it == '.' }}.apk")
                source.download(r, apk) { p ->
                    _state.update { if (it.progress != null) it.copy(progress = p) else it }
                    _state.value.progress != null
                }
                verify(apk)
                _state.update { if (it.progress != null) it.copy(progress = null, apk = apk) else it }
            } catch (e: CancellationException) {
                // La ha parado el usuario.
            } catch (e: Exception) {
                Log.e("AppUpdater", "Falló la descarga", e)
                val text = if (e is Problem) e.text() else tr(R.string.app_update_failed)
                _state.update { it.copy(progress = null, error = text) }
            }
        }
    }

    /** Que sea esta app y más nueva. La firma la comprueba Android al instalar. */
    private fun verify(apk: File) {
        val pm = context.packageManager
        val new = pm.getPackageArchiveInfo(apk.path, 0)
        val now = pm.getPackageInfo(context.packageName, 0)
        if (new?.packageName != context.packageName || PackageInfoCompat.getLongVersionCode(new) <= PackageInfoCompat.getLongVersionCode(now)) {
            apk.delete()
            throw Problem(R.string.app_update_wrong)
        }
    }

    /** El instalador de Android, que pide confirmación y, la primera vez, permiso para instalar desde aquí. */
    fun installer(): Intent? {
        val apk = _state.value.apk?.takeIf { it.isFile } ?: return null
        _state.update { it.copy(launched = true) }
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(FileProvider.getUriForFile(context, "${context.packageName}.update", apk), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    fun failed() = _state.update { it.copy(apk = null, error = tr(R.string.app_update_failed)) }

    companion object {
        val ENABLED = BuildConfig.SELF_UPDATE
        private const val DECLINED = "declined"
        private const val RECENT = 15 * 60 * 1000L
    }
}
