// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.comcinco.callscribe.R
import com.comcinco.callscribe.tr

private val MADE_WITH = listOf(
    "TinyASR" to "Apache 2.0", "Nemotron 3 Diarization" to "OpenMDW 1.1", "Gemma 4 E2B" to "Apache 2.0",
    "sherpa-onnx" to "Apache 2.0", "llama.cpp" to "MIT", "ONNX Runtime" to "MIT", "Silero VAD" to "MIT", "AndroidX" to "Apache 2.0",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit, checking: Boolean, snackbar: SnackbarHostState, onCheck: (() -> Unit)?) {
    // Archivo de licencia que se está leyendo.
    var reading by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler { if (reading != null) reading = null else onBack() }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(tr(when (reading) { null -> R.string.about; LICENSE -> R.string.about_free; else -> R.string.about_notices }))
                },
                navigationIcon = {
                    ActionIcon(R.drawable.ic_back, tr(R.string.back)) { if (reading != null) reading = null else onBack() }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        reading?.let { LegalText(it, pad) } ?: Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(pad).padding(16.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            val context = LocalContext.current
            val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                Box(
                    Modifier.padding(bottom = 8.dp).size(88.dp).clip(RoundedCornerShape(24.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF16C7A0), Color(0xFF2F4BC7)))),
                ) { Image(painterResource(R.drawable.ic_fg), null, Modifier.fillMaxSize()) }
                Text(tr(R.string.app_name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text(tr(R.string.version, version), color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Solo en los APK de GitHub: la de F-Droid la actualiza F-Droid.
                onCheck?.let { OutlinedButton(it, enabled = !checking) { Text(tr(if (checking) R.string.searching else R.string.search_updates)) } }
                Text(tr(R.string.about_what), Modifier.padding(top = 8.dp), textAlign = TextAlign.Center)
            }
            Section(R.string.about_private) { Text(tr(R.string.about_private_text)) }
            Section(R.string.about_free) {
                Text(tr(R.string.about_free_text))
                TextButton({ reading = LICENSE }, Modifier.align(Alignment.End)) { Text(tr(R.string.about_license)) }
            }
            Section(R.string.about_by) { Text(tr(R.string.about_by_text)) }
            Section(R.string.about_with) {
                Text(MADE_WITH.joinToString("\n") { (name, license) -> "$name ($license)" })
                TextButton({ reading = NOTICES }, Modifier.align(Alignment.End)) { Text(tr(R.string.about_notices)) }
            }
        }
    }
}

private const val LICENSE = "license.txt"
private const val NOTICES = "notices.txt"

@Composable
private fun Section(title: Int, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) = Surface(
    Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface,
) {
    Column(Modifier.padding(16.dp), Arrangement.spacedBy(6.dp)) {
        Text(tr(title), style = MaterialTheme.typography.titleMedium)
        content()
    }
}

/** Por párrafos, para que un texto tan largo no se componga entero. */
@Composable
private fun LegalText(asset: String, pad: PaddingValues) {
    val context = LocalContext.current
    val parts = remember(asset) { context.assets.open(asset).bufferedReader().use { it.readText() }.trim().split(Regex("\n\\s*\n")) }
    SelectionContainer {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp, pad.calculateTopPadding(), 16.dp, pad.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(parts) { p ->
                // Los cortes de línea del original no caben en un móvil.
                Text(p.lines().joinToString(" ") { it.trim() }, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
