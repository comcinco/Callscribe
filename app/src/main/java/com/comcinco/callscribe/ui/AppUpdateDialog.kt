// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.comcinco.callscribe.BuildConfig
import com.comcinco.callscribe.R
import com.comcinco.callscribe.tr
import com.comcinco.callscribe.update.UpdateState

/** Hay una versión nueva de la app: pregunta, muestra la descarga y lleva al instalador. */
@Composable
fun AppUpdateDialog(s: UpdateState, onDownload: () -> Unit, onInstall: () -> Unit, onClose: () -> Unit) {
    val r = s.release ?: return
    val busy = s.progress != null
    AlertDialog(
        // Un toque fuera no debe cortar la descarga.
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(tr(R.string.app_update_title, r.version)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                when {
                    s.progress != null -> {
                        Text(tr(R.string.s_downloading, (s.progress * 100).toInt(), mb(r.bytes)))
                        LinearProgressIndicator(
                            { s.progress }, Modifier.fillMaxWidth(),
                            trackColor = MaterialTheme.colorScheme.primaryContainer, drawStopIndicator = {},
                        )
                    }
                    s.apk != null -> Text(tr(R.string.app_update_ready))
                    else -> {
                        Text(tr(R.string.app_update_text, BuildConfig.VERSION_NAME, mb(r.bytes)))
                        if (r.notes.isNotEmpty()) Text(r.notes, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                s.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (!busy) TextButton(if (s.apk != null) onInstall else onDownload) {
                Text(tr(if (s.apk != null) R.string.app_update_install else if (s.error != null) R.string.retry else R.string.update))
            }
        },
        dismissButton = { TextButton(onClose) { Text(tr(if (busy) R.string.cancel else R.string.not_now)) } },
    )
}
