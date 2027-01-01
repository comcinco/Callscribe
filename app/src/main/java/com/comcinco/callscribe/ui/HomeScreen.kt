// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import com.comcinco.callscribe.tr
import com.comcinco.callscribe.trn
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.comcinco.callscribe.BackupState
import com.comcinco.callscribe.Handover
import com.comcinco.callscribe.R
import com.comcinco.callscribe.TranscribeService
import com.comcinco.callscribe.data.Call
import com.comcinco.callscribe.data.CallStore
import com.comcinco.callscribe.data.Progress
import com.comcinco.callscribe.data.Status
import com.comcinco.callscribe.engine.Stage
import com.comcinco.callscribe.models.ModelId
import com.comcinco.callscribe.models.ModelState
import com.comcinco.callscribe.models.ready

fun stageLabel(p: Progress?) = when (p?.stage) {
    null -> tr(R.string.queued)
    Stage.AUDIO -> tr(R.string.st_audio)
    Stage.VOICES -> tr(R.string.st_voices)
    Stage.TEXT -> tr(R.string.st_text)
    Stage.SUMMARY -> tr(R.string.st_summary)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    calls: List<Call>, progress: Map<String, Progress>, lang: String, snackbar: SnackbarHostState,
    models: Map<ModelId, ModelState>, onModels: () -> Unit, onColors: () -> Unit, onAbout: () -> Unit,
    offerSummaries: Boolean, onSummaries: (Boolean) -> Unit,
    onPick: () -> Unit, onOpen: (Call) -> Unit, onDelete: (Collection<String>) -> Unit, onRename: (Call, String) -> Unit,
    onDescribe: (Call, String) -> Unit, onPdf: (Call) -> Unit,
    onLang: (String) -> Unit,
    backup: BackupState, onBackupSeen: () -> Unit, onSaveBackup: () -> Unit, onRestoreBackup: () -> Unit,
    handover: Handover, onHandover: () -> Unit, onOldApp: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var choosingLang by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<List<Call>>(emptyList()) }
    var renaming by remember { mutableStateOf<Call?>(null) }
    var describing by remember { mutableStateOf<Call?>(null) }
    var marked by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val selected = calls.filter { it.id in marked }
    fun toggle(c: Call) { marked = if (c.id in marked) marked - c.id else marked + c.id }
    BackHandler(selected.isNotEmpty()) { marked = emptyList() }
    Scaffold(
        topBar = {
            if (selected.isNotEmpty()) TopAppBar(
                title = { Text(trn(R.plurals.n_selected, selected.size)) },
                navigationIcon = { ActionIcon(R.drawable.ic_close, tr(R.string.unselect)) { marked = emptyList() } },
                actions = {
                    if (selected.size < calls.size) TextButton({ marked = calls.map { it.id } }) { Text(tr(R.string.all)) }
                    ActionIcon(R.drawable.ic_delete, tr(R.string.delete_selected)) { deleting = selected }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) else TopAppBar(
                title = { Text(tr(R.string.transcriptions), fontWeight = FontWeight.SemiBold) },
                actions = {
                    Box {
                        ActionIcon(R.drawable.ic_more, tr(R.string.more)) { menu = true }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(
                                { Text(tr(R.string.lang_calls_now, tr(CallStore.LANGS.getValue(lang)))) },
                                { menu = false; choosingLang = true },
                            )
                            DropdownMenuItem({ Text(tr(R.string.colors)) }, { menu = false; onColors() })
                            DropdownMenuItem({ Text(tr(R.string.models)) }, { menu = false; onModels() })
                            if (backup !is BackupState.Running) {
                                if (calls.isNotEmpty()) DropdownMenuItem({ Text(tr(R.string.backup)) }, { menu = false; onSaveBackup() })
                                DropdownMenuItem({ Text(tr(R.string.backup_restore)) }, { menu = false; onRestoreBackup() })
                            }
                            DropdownMenuItem({ Text(tr(R.string.about)) }, { menu = false; onAbout() })
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            if (calls.isNotEmpty() && selected.isEmpty()) ExtendedFloatingActionButton(
                onPick, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(painterResource(R.drawable.ic_add), null)
                Text(tr(R.string.pick), Modifier.padding(start = 8.dp))
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        if (calls.isEmpty()) Column(Modifier.padding(pad)) {
            BackupNotice(backup, onBackupSeen)
            Notices(handover, onHandover, onOldApp, models, onModels)
            Empty(Modifier, onPick)
        } else LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 88.dp),
        ) {
            item { BackupNotice(backup, onBackupSeen) }
            item { Notices(handover, onHandover, onOldApp, models, onModels) }
            if (offerSummaries) item { SummariesOffer(onSummaries) }
            items(calls, key = { it.id }) { call ->
                CallRow(
                    call, progress[call.id], models.ready, call.id in marked,
                    onClick = { if (selected.isEmpty()) onOpen(call) else toggle(call) }, onMark = { toggle(call) },
                    onRename = { renaming = call }, onDescribe = { describing = call }, onPdf = { onPdf(call) }, onDelete = { deleting = listOf(call) },
                )
            }
        }
    }
    if (choosingLang) LanguageDialog(tr(R.string.lang_calls), lang, { choosingLang = false }, onPick = onLang)
    if (deleting.isNotEmpty()) DeleteDialog(deleting.map { it.title }, { deleting = emptyList() }) {
        onDelete(deleting.map { it.id })
        marked = emptyList()
    }
    describing?.let { c -> DescriptionDialog(c.summary.orEmpty(), { describing = null }) { onDescribe(c, it) } }
    renaming?.let { c -> RenameDialog(c.title, { renaming = null }) { onRename(c, it) } }
}

@Composable
private fun BackupNotice(state: BackupState, onSeen: () -> Unit) = when (state) {
    BackupState.Idle -> Unit
    is BackupState.Running -> NoticeBar(state.text, null, {})
    is BackupState.Finished -> NoticeBar(state.text, tr(R.string.got_it), onSeen)
}

/** Mientras se pueda traer lo de la app anterior no se pide descargar los modelos: también vienen de allí. */
@Composable
private fun Notices(
    handover: Handover, onHandover: () -> Unit, onOldApp: () -> Unit, models: Map<ModelId, ModelState>, onModels: () -> Unit,
) {
    val retry = tr(R.string.retry) to onHandover
    val (text, action) = when (handover) {
        Handover.None -> null to null
        Handover.Old -> tr(R.string.h_old) to null
        Handover.Unreachable ->
            tr(R.string.h_unreachable) to null
        is Handover.Offer -> (if (handover.calls == 0) tr(R.string.h_offer_0) else trn(R.plurals.n_offer, handover.calls)) to (tr(R.string.h_bring) to onHandover)
        is Handover.Running -> tr(R.string.h_running, (handover.fraction * 100).toInt()) to null
        is Handover.Failed -> handover.message to retry
        is Handover.Done -> tr(if (handover.modelsSkipped) R.string.h_done_skipped else R.string.h_done) to (tr(R.string.h_uninstall) to onOldApp)
    }
    text?.let { NoticeBar(it, action?.first, action?.second ?: {}) }
    if (handover !is Handover.Offer && handover !is Handover.Running) ModelsBanner(models, onModels)
}

@Composable
private fun Empty(modifier: Modifier, onPick: () -> Unit) = Column(
    modifier.fillMaxSize().padding(32.dp),
    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
) {
    Text(tr(R.string.empty_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Spacer(Modifier.height(12.dp))
    Text(
        tr(R.string.empty_text),
        style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(24.dp))
    Button(onPick) { Text(tr(R.string.pick)) }
}

@Composable
private fun CallRow(
    call: Call, progress: Progress?, ready: Boolean, marked: Boolean,
    onClick: () -> Unit, onMark: () -> Unit, onRename: () -> Unit, onDescribe: () -> Unit,
    onPdf: () -> Unit, onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.fillMaxWidth()
            .background(if (marked) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .combinedClickable(onLongClickLabel = tr(R.string.row_actions), onLongClick = { menu = true }, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .background(if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer)
                .toggleable(marked, role = Role.Checkbox) { onMark() }
                .semantics { contentDescription = tr(R.string.select_x, call.title) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(if (marked) R.drawable.ic_check else R.drawable.ic_transcript), null, Modifier.size(26.dp),
                tint = if (marked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
            )
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(tr(R.string.rename)) }, { menu = false; onRename() })
                DropdownMenuItem({ Text(tr(R.string.desc_edit)) }, { menu = false; onDescribe() })
                if (call.status == Status.DONE && call.bubbles.isNotEmpty())
                    DropdownMenuItem({ Text(tr(R.string.export_pdf)) }, { menu = false; onPdf() })
                DropdownMenuItem({ Text(tr(R.string.delete)) }, { menu = false; onDelete() })
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    call.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    DateUtils.getRelativeTimeSpanString(LocalContext.current, call.addedAt).toString(),
                    style = MaterialTheme.typography.labelMedium, color = muted,
                )
            }
            when (call.status) {
                Status.DONE -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        when {
                            progress?.stage == Stage.SUMMARY -> tr(R.string.summarizing)
                            !call.summary.isNullOrEmpty() -> call.summary
                            else -> call.bubbles.firstOrNull()?.text ?: tr(R.string.nobody)
                        },
                        Modifier.weight(1f), color = muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(clock(call.durationMs), style = MaterialTheme.typography.labelMedium, color = muted)
                }
                Status.FAILED -> Text(
                    tr(R.string.failed), color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Status.PENDING -> {
                    Text(if (ready) stageLabel(progress) else tr(R.string.waiting_models), color = muted, style = MaterialTheme.typography.bodyMedium)
                    if (progress != null) LinearProgressIndicator(
                        { TranscribeService.overall(progress) }, Modifier.fillMaxWidth(),
                        trackColor = MaterialTheme.colorScheme.primaryContainer, drawStopIndicator = {},
                    )
                }
            }
        }
    }
}
