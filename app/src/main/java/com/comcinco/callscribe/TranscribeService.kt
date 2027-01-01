// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.comcinco.callscribe.data.Call
import com.comcinco.callscribe.data.Progress
import com.comcinco.callscribe.data.Status
import com.comcinco.callscribe.engine.Stage
import com.comcinco.callscribe.engine.Summarizer
import com.comcinco.callscribe.engine.Transcriber
import com.comcinco.callscribe.models.ModelId
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.CancellationException
import kotlin.concurrent.thread

/** Descarga los modelos pedidos, transcribe las llamadas pendientes y resume las que no tienen descripción, de uno en uno y también en segundo plano. */
class TranscribeService : Service() {
    private val store get() = (application as App).store
    private val models get() = (application as App).models
    private val scope = MainScope()
    private var worker: Thread? = null
    private var lastStartId = 0
    @Volatile private var stopped = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, tr(R.string.channel), NotificationManager.IMPORTANCE_LOW)
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIFICATION, notification("Callscribe", tr(R.string.preparing), null), type)
        lastStartId = startId
        if (worker == null) next()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        stopped = true
        scope.cancel()
    }

    // Android 15 limita el tiempo de este tipo de servicio; lo pendiente sigue al volver a abrir la app.
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopped = true
        stopSelf()
    }

    /** En el hilo principal. */
    private fun next() {
        val model = if (stopped) null else models.nextWanted
        if (model != null) {
            worker = thread(name = "models") {
                val watch = scope.launch {
                    models.state.map { it.getValue(model).progress?.times(20)?.toInt() }.distinctUntilChanged().collect {
                        notify(notification(tr(R.string.n_model), tr(model.title), it?.times(5)))
                    }
                }
                try {
                    models.install(model) { stopped }
                } finally {
                    watch.cancel()
                    onMain { next() }
                }
            }
            return
        }
        val call = if (stopped || !models.ready) null else store.calls.value.lastOrNull { it.status == Status.PENDING }
        if (call == null) {
            val untold = if (stopped || !models.canSummarize) null else store.calls.value.firstOrNull { it.needsSummary }
            if (untold != null) {
                summarize(untold)
                return
            }
            worker = null
            stopSelf(lastStartId)
            return
        }
        // Un hilo por llamada: el código nativo lo fija a los núcleos rápidos.
        worker = thread(name = "transcribe") {
            var shown = -1
            var painted = -1
            try {
                val r = Transcriber(this, models).run(store.audio(call), call.lang) { stage, f ->
                    // El audio avisa miles de veces por llamada: solo se pinta cuando cambia algo visible.
                    val p = Progress(stage, f)
                    val percent = overall(p).times(100).toInt()
                    if (percent != painted || stage != store.progress.value[call.id]?.stage) {
                        painted = percent
                        store.setProgress(call.id, p)
                    }
                    if (percent / 5 != shown) {
                        shown = percent / 5
                        notify(notification(tr(R.string.n_transcribing), call.title, percent))
                    }
                    !stopped && store.get(call.id) != null
                }
                store.update(call.id) {
                    it.copy(
                        status = Status.DONE, error = null, durationMs = r.durationMs, peaks = r.peaks,
                        bubbles = r.bubbles, voices = r.voices,
                        summary = it.summary.takeIf { _ -> it.summaryEdited }, summaryTries = 0,
                    )
                }
            } catch (e: CancellationException) {
                Log.i(TAG, "Cancelada")
            } catch (e: Throwable) {
                Log.e(TAG, "Falló la transcripción", e)
                store.update(call.id) { it.copy(status = Status.FAILED, error = (e as? Problem)?.text() ?: tr(R.string.e_process)) }
            } finally {
                store.setProgress(call.id, null)
                onMain { next() }
            }
        }
    }

    private fun summarize(call: Call) {
        // En otro hilo que la transcripción: aquel queda fijado a los núcleos rápidos.
        worker = thread(name = "summary") {
            store.update(call.id) { it.copy(summaryTries = it.summaryTries + 1) }
            notify(notification(tr(R.string.n_summarizing), call.title, null))
            store.setProgress(call.id, Progress(Stage.SUMMARY, 0f))
            try {
                val model = models.file(ModelId.SUMMARY, ModelId.SUMMARY.files.single())
                val text = Summarizer.run(model.path, applicationInfo.nativeLibraryDir, tr(R.string.ui_lang), call.bubbles) {
                    !stopped && store.get(call.id)?.status == Status.DONE
                }
                store.update(call.id) { if (it.status == Status.DONE && !it.summaryEdited) it.copy(summary = text, summaryTries = 0) else it }
            } catch (e: CancellationException) {
                store.update(call.id) { it.copy(summaryTries = 0) }
            } catch (e: Throwable) {
                Log.e(TAG, "Falló el resumen", e)
                store.update(call.id) { if (it.summaryEdited) it else it.copy(summary = "", summaryTries = 0) }
            } finally {
                store.setProgress(call.id, null)
                onMain { next() }
            }
        }
    }

    private fun onMain(block: () -> Unit) = ContextCompat.getMainExecutor(this).execute(block)

    private fun notify(n: Notification) = getSystemService(NotificationManager::class.java).notify(NOTIFICATION, n)

    private fun notification(title: String, text: String, percent: Int?) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_transcript)
        .setContentTitle(title)
        .setContentText(text)
        .setProgress(100, percent ?: 0, percent == null)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        )
        .build()

    companion object {
        private const val TAG = "Transcribe"
        private const val CHANNEL = "transcribe"
        private const val NOTIFICATION = 1

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, TranscribeService::class.java))

        /** Avance total aproximado, repartiendo el tiempo entre las fases. */
        fun overall(p: Progress): Float = when (p.stage) {
            Stage.AUDIO -> 0.1f * p.fraction
            Stage.VOICES -> 0.1f + 0.4f * p.fraction
            Stage.TEXT -> 0.5f + 0.5f * p.fraction
            Stage.SUMMARY -> 1f
        }
    }
}
