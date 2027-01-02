// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.comcinco.callscribe.data.Call
import com.comcinco.callscribe.data.Status
import com.comcinco.callscribe.models.ModelId
import com.comcinco.callscribe.models.ready
import com.comcinco.callscribe.ui.AppTheme
import com.comcinco.callscribe.ui.ChatScreen
import com.comcinco.callscribe.ui.ColorsScreen
import com.comcinco.callscribe.ui.HomeScreen
import com.comcinco.callscribe.ui.ModelsScreen
import com.comcinco.callscribe.ui.clock
import com.comcinco.callscribe.data.Mode
import com.comcinco.callscribe.ui.AboutScreen
import com.comcinco.callscribe.ui.AppUpdateDialog
import com.comcinco.callscribe.ui.UpdateDialog
import com.comcinco.callscribe.update.AppUpdater
import com.comcinco.callscribe.ui.chatColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

class MainActivity : ComponentActivity() {
    private val store get() = (application as App).store
    private val snackbar = SnackbarHostState()
    private val updater get() = (application as App).updater
    private val models get() = (application as App).models
    private var openId by mutableStateOf<String?>(null)
    private var showModels by mutableStateOf(false)
    private var showColors by mutableStateOf(false)
    private var showAbout by mutableStateOf(false)
    /** Llamada que se exporta mientras se elige dónde guardar el PDF. */
    private var exporting: String? = null
    private val settings get() = (application as App).settings

    private val pick = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { import(it) }
    private val savePdf = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { it?.let(::writePdf) }
    private val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let { (application as App).backup.save(it) }
    }
    private val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { (application as App).backup.restore(it, ::resumePending) }
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openId = savedInstanceState?.getString("open")
        showModels = savedInstanceState?.getBoolean("models") == true
        showColors = savedInstanceState?.getBoolean("colors") == true
        showAbout = savedInstanceState?.getBoolean("about") == true
        exporting = savedInstanceState?.getString("exporting")
        if (savedInstanceState == null) receive(intent)
        setContent {
            val look by settings.state.collectAsStateWithLifecycle()
            AppTheme(look) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    val calls by store.calls.collectAsStateWithLifecycle()
                    val progress by store.progress.collectAsStateWithLifecycle()
                    val lang by store.lang.collectAsStateWithLifecycle()
                    val modelState by models.state.collectAsStateWithLifecycle()
                    val handover by (application as App).handover.state.collectAsStateWithLifecycle()
                    val backup by (application as App).backup.state.collectAsStateWithLifecycle()
                    val checking by models.checking.collectAsStateWithLifecycle()
                    val appUpdate by updater.state.collectAsStateWithLifecycle()
                    val call = calls.firstOrNull { it.id == openId }
                    if (showModels) {
                        BackHandler { showModels = false }
                        ModelsScreen(
                            modelState, checking, snackbar,
                            onBack = { showModels = false },
                            onDownload = { models.want(it); askNotifications(); TranscribeService.start(this) },
                            onCancel = models::cancel, onDelete = models::delete,
                            onCheck = {
                                lifecycleScope.launch {
                                    val text = when {
                                        !models.check() -> tr(R.string.check_failed)
                                        models.state.value.values.any { it.updateAvailable } -> tr(R.string.check_new)
                                        else -> tr(R.string.check_latest)
                                    }
                                    snackbar.showSnackbar(text)
                                }
                            },
                        )
                    } else if (showColors) {
                        BackHandler { showColors = false }
                        ColorsScreen(look, { showColors = false }, settings::update)
                    } else if (showAbout) AboutScreen(
                        { showAbout = false }, appUpdate.checking, snackbar,
                        onCheck = { lifecycleScope.launch { updater.checkNow()?.let { snackbar.showSnackbar(it) } }; Unit }.takeIf { AppUpdater.ENABLED },
                    )
                    else if (call == null) HomeScreen(
                        calls, progress, lang, snackbar, modelState, { showModels = true }, { showColors = true }, { showAbout = true },
                        offerSummaries = !look.summaryDeclined && modelState.ready &&
                            modelState.getValue(ModelId.SUMMARY).let { it.installed == null && !it.wanted },
                        onSummaries = { yes -> if (yes) showModels = true else settings.update { it.copy(summaryDeclined = true) } },
                        onPick = { pick.launch(arrayOf("audio/*", "application/ogg")) },
                        onOpen = { openId = it.id }, onDelete = store::delete,
                        onRename = { c, t -> store.update(c.id) { it.copy(title = t) } },
                        onDescribe = { c, t -> store.update(c.id) { it.copy(summary = t, summaryEdited = true, summaryTries = 0) } }, onPdf = ::exportPdf, onLang = store::setLang,
                        backup = backup, onBackupSeen = (application as App).backup::seen,
                        onSaveBackup = { launchOrTell(R.string.backup_failed) { saveBackup.launch(Backup.fileName()) } },
                        onRestoreBackup = { launchOrTell(R.string.restore_failed) { openBackup.launch(arrayOf("application/zip", "application/octet-stream")) } },
                        handover = handover, onHandover = { (application as App).handover.start(::resumePending) },
                        onOldApp = {
                            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$OLD_ID")))
                        },
                    ) else {
                        BackHandler { openId = null }
                        ChatScreen(
                            call, store.audio(call), progress[call.id], look,
                            modelsReady = modelState.ready, onModels = { showModels = true },
                            onBack = { openId = null },
                            onUpdate = { store.update(call.id, it) },
                            onSettings = settings::update,
                            onDelete = { openId = null; store.delete(listOf(call.id)) },
                            onRetry = { code ->
                                store.update(call.id) { it.copy(status = Status.PENDING, lang = code, error = null, summary = it.summary.takeIf { _ -> it.summaryEdited }, summaryTries = 0) }
                                TranscribeService.start(this)
                            },
                            onSummarize = if (!modelState.getValue(ModelId.SUMMARY).let { it.installed != null }) null else ({
                                store.update(call.id) { it.copy(summary = null, summaryEdited = false, summaryTries = 0) }
                                TranscribeService.start(this)
                            }),
                            onShare = { share(call) }, onPdf = { exportPdf(call) },
                            onCopy = {
                                getSystemService(ClipboardManager::class.java)
                                    .setPrimaryClip(ClipData.newPlainText(tr(R.string.message), it))
                            },
                        )
                    }
                    // Nunca encima de una conversación. Si hay app nueva, los modelos esperan a la siguiente pregunta.
                    val askApp = appUpdate.open && call == null && !showModels && !showColors
                    if (askApp) AppUpdateDialog(appUpdate, updater::download, ::installUpdate, updater::close)
                    LaunchedEffect(appUpdate.apk) {
                        if (appUpdate.apk != null && !appUpdate.launched) lifecycle.withResumed { installUpdate() }
                    }
                    val newer = modelState.filterValues { it.askUpdate }
                    if (newer.isNotEmpty() && !askApp && call == null && !showModels && !showColors && !showAbout) UpdateDialog(
                        newer,
                        onUpdate = { models.want(newer.keys); askNotifications(); TranscribeService.start(this) },
                        onLater = { models.decline(newer.keys) },
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as App).handover.check()
        resumePending()
        lifecycleScope.launch { models.checkOnEntry() }
        updater.checkOnEntry()
    }

    private fun resumePending() {
        // Lo que quedó a medias si el sistema cerró la app.
        val pending = models.ready && store.calls.value.any { it.status == Status.PENDING } ||
            models.canSummarize && store.calls.value.any { it.needsSummary }
        if (pending || models.nextWanted != null) TranscribeService.start(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("open", openId)
        outState.putBoolean("models", showModels)
        outState.putBoolean("colors", showColors)
        outState.putBoolean("about", showAbout)
        outState.putString("exporting", exporting)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent) {
        val uris = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND ->
                listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        // Solo contenidos que otra app nos comparte, nunca rutas de archivo.
        import(uris.filter { it.scheme == "content" })
    }

    private fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        askNotifications()
        lifecycleScope.launch {
            var last: Call? = null
            for (uri in uris) try {
                last = store.import(uri)
            } catch (e: Exception) {
                launch { snackbar.showSnackbar(tr(R.string.open_failed)) }
            }
            if (last != null && models.ready) TranscribeService.start(this@MainActivity)
            showModels = false
            showColors = false
            showAbout = false
            openId = if (uris.size == 1) last?.id else null
        }
    }

    private fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun installUpdate() {
        try {
            updater.installer()?.let(::startActivity) ?: updater.failed()
        } catch (e: ActivityNotFoundException) {
            updater.failed()
        }
    }

    private fun exportPdf(call: Call) {
        exporting = call.id
        launchOrTell(R.string.pdf_failed) { savePdf.launch(PdfExport.fileName(call)) }
    }

    /** Hay móviles sin selector de archivos. */
    private fun launchOrTell(message: Int, launch: () -> Unit) = try {
        launch()
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, tr(message), Toast.LENGTH_LONG).show()
    }

    private fun writePdf(to: Uri) {
        val call = exporting?.let(store::get) ?: return
        val look = settings.state.value
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val dark = when (look.mode) { Mode.SYSTEM -> night; Mode.LIGHT -> false; Mode.DARK -> true }
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    (contentResolver.openOutputStream(to, "wt") ?: throw IOException("$to")).use { PdfExport(call, store.audio(call), chatColors(look, dark)).write(it) }
                    true
                } catch (e: Exception) {
                    Log.e("Pdf", "No se pudo exportar", e)
                    false
                }
            }
            Toast.makeText(this@MainActivity, tr(if (ok) R.string.pdf_saved else R.string.pdf_failed), Toast.LENGTH_LONG).show()
        }
    }

    private fun share(call: Call) {
        val text = call.bubbles.joinToString("\n") {
            "[${clock((it.start * 1000).toLong())}] ${tr(if (it.speaker == call.me) R.string.me else R.string.other)}: ${it.text}"
        }
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null
            )
        )
    }
}
