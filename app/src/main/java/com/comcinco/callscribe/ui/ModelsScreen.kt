// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import com.comcinco.callscribe.tr
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.comcinco.callscribe.R
import com.comcinco.callscribe.models.ModelId
import com.comcinco.callscribe.models.ModelState

private fun mb(bytes: Long) =
    if (bytes >= 1_000_000_000) "%.1f GB".format(bytes / 1e9) else "${(bytes + 500_000) / 1_000_000} MB"
private fun size(id: ModelId, s: ModelState?) = s?.remote?.bytes?.takeIf { it > 0 } ?: id.approxBytes

/** Aviso en la lista de llamadas cuando faltan modelos o hay una versión nueva. */
@Composable
fun ModelsBanner(models: Map<ModelId, ModelState>, onModels: () -> Unit) {
    val missing = models.filter { (id, s) -> id.required && s.installed == null }
    val busy = models.values.any { it.wanted }
    val (text, action) = when {
        missing.isNotEmpty() && busy -> tr(R.string.models_downloading) to tr(R.string.view)
        missing.isNotEmpty() ->
            tr(R.string.models_needed, mb(missing.entries.sumOf { size(it.key, it.value) })) to tr(R.string.download)
        else -> return
    }
    NoticeBar(text, action, onModels)
}

/** Al entrar en la app, si se ha publicado algún modelo más nuevo que los instalados. */
@Composable
fun UpdateDialog(models: Map<ModelId, ModelState>, onUpdate: () -> Unit, onLater: () -> Unit) = AlertDialog(
    onDismissRequest = onLater,
    title = { Text(tr(R.string.update_ask)) },
    text = {
        Text(
            tr(R.string.update_text) + models.entries.joinToString("\n", "\n", "\n\n") { (id, s) -> "• ${tr(id.title)} (${mb(size(id, s))})" } +
                tr(R.string.update_later)
        )
    },
    confirmButton = { TextButton(onUpdate) { Text(tr(R.string.update)) } },
    dismissButton = { TextButton(onLater) { Text(tr(R.string.not_now)) } },
)

@Composable
fun NoticeBar(text: String, action: String?, onAction: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp).heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            action?.let { TextButton(onAction) { Text(it) } }
        }
    }
}

/** Propone una vez el modelo que escribe las descripciones. */
@Composable
fun SummariesOffer(onAnswer: (Boolean) -> Unit) = Surface(
    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer,
) {
    Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
        Text(
            tr(R.string.offer_text, mb(ModelId.SUMMARY.approxBytes)),
            style = MaterialTheme.typography.bodyMedium,
        )
        Row(Modifier.align(Alignment.End)) {
            TextButton({ onAnswer(false) }) { Text(tr(R.string.no)) }
            TextButton({ onAnswer(true) }) { Text(tr(R.string.see_model)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(
    models: Map<ModelId, ModelState>, checking: Boolean, snackbar: SnackbarHostState,
    onBack: () -> Unit, onDownload: (Collection<ModelId>) -> Unit, onCancel: (ModelId) -> Unit,
    onDelete: (ModelId) -> Unit, onCheck: () -> Unit,
) {
    var deleting by remember { mutableStateOf<ModelId?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr(R.string.models)) },
                navigationIcon = { ActionIcon(R.drawable.ic_back, tr(R.string.back), onClick = onBack) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(pad).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                tr(R.string.models_intro),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val missing = models.filter { (id, s) -> id.required && s.installed == null && !s.wanted }
            if (missing.size > 1) Button({ onDownload(missing.keys) }, Modifier.fillMaxWidth()) {
                Text(tr(R.string.download_both, mb(missing.entries.sumOf { size(it.key, it.value) })))
            }
            models.forEach { (id, s) ->
                ModelCard(id, s, { onDownload(listOf(id)) }, { onCancel(id) }, { deleting = id })
            }
            if (models.values.any { it.installed != null }) OutlinedButton(onCheck, Modifier.fillMaxWidth(), enabled = !checking) {
                Text(if (checking) tr(R.string.searching) else tr(R.string.search_updates))
            }
        }
    }
    deleting?.let { id ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(tr(R.string.model_delete_ask)) },
            text = { Text(tr(R.string.model_delete_text)) },
            confirmButton = { TextButton({ onDelete(id); deleting = null }) { Text(tr(R.string.erase)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(tr(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ModelCard(id: ModelId, s: ModelState, onDownload: () -> Unit, onCancel: () -> Unit, onDelete: () -> Unit) = Surface(
    Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface,
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr(id.title), style = MaterialTheme.typography.titleMedium)
        Text(tr(id.about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            when {
                s.progress != null && s.progress >= 0.9f -> tr(R.string.s_unpacking)
                s.progress != null -> tr(R.string.s_downloading, (s.progress / 0.9f * 100).toInt(), mb(size(id, s)))
                s.wanted -> tr(R.string.queued)
                s.updateAvailable -> tr(R.string.s_new, mb(size(id, s)))
                s.installed != null -> tr(R.string.s_installed, mb(s.bytesOnDisk))
                else -> tr(R.string.s_missing, mb(size(id, s)))
            },
            style = MaterialTheme.typography.bodyMedium,
        )
        if (s.progress != null) LinearProgressIndicator(
            { s.progress }, Modifier.fillMaxWidth(),
            trackColor = MaterialTheme.colorScheme.primaryContainer, drawStopIndicator = {},
        )
        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        Row(Modifier.fillMaxWidth(), Arrangement.End) {
            if (s.wanted) TextButton(onCancel) { Text(tr(R.string.cancel)) }
            else {
                if (s.installed != null) TextButton(onDelete) { Text(tr(R.string.erase)) }
                TextButton(onDownload) {
                    Text(
                        when {
                            s.updateAvailable -> tr(R.string.update)
                            s.installed != null -> tr(R.string.download_again)
                            s.error != null -> tr(R.string.retry)
                            else -> tr(R.string.download)
                        }
                    )
                }
            }
        }
    }
}
