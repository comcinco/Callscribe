// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import com.comcinco.callscribe.R
import com.comcinco.callscribe.tr
import com.comcinco.callscribe.trn
import androidx.annotation.DrawableRes
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.comcinco.callscribe.data.CallStore

fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Con décimas, para ajustar: 1:04,3 */
fun clockTenths(seconds: Double): String {
    val t = Math.round(seconds * 10)
    return clock(t * 100) + java.text.DecimalFormatSymbols.getInstance().decimalSeparator + t % 10
}

@Composable
fun ActionIcon(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) =
    IconButton(onClick, modifier) { Icon(painterResource(icon), label) }

@Composable
fun DeleteDialog(titles: List<String>, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(trn(R.plurals.n_delete, titles.size)) },
    text = { Text(
            if (titles.size == 1) tr(R.string.delete_text_1, titles[0])
            else tr(R.string.delete_text_n)
        ) },
    confirmButton = { TextButton({ onConfirm(); onDismiss() }) { Text(tr(R.string.delete)) } },
    dismissButton = { TextButton(onDismiss) { Text(tr(R.string.cancel)) } },
)

@Composable
fun RenameDialog(title: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    // Todo seleccionado: lo normal es sustituir el nombre del archivo.
    var text by remember { mutableStateOf(TextFieldValue(title, TextRange(0, title.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.name_title)) },
        text = { OutlinedTextField(text, { text = it }, Modifier.focusRequester(focus), singleLine = true) },
        confirmButton = {
            TextButton({ onConfirm(text.text.trim()); onDismiss() }, enabled = text.text.isNotBlank()) { Text(tr(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(tr(R.string.cancel)) } },
    )
}

/** La descripción que sale bajo el nombre. Se puede dejar vacía. */
@Composable
fun DescriptionDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(current, TextRange(current.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.desc_title)) },
        text = {
            OutlinedTextField(
                text, { text = it }, Modifier.focusRequester(focus), placeholder = { Text(tr(R.string.desc_hint)) }, maxLines = 5,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
            )
        },
        confirmButton = {
            TextButton({ onConfirm(text.text.trim().replace(Regex("\\s+"), " ")); onDismiss() }) { Text(tr(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(tr(R.string.cancel)) } },
    )
}

@Composable
fun LanguageDialog(title: String, current: String, onDismiss: () -> Unit, warning: String? = null, onPick: (String) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup()) {
                warning?.let { Text(it, Modifier.padding(bottom = 8.dp)) }
                CallStore.LANGS.forEach { (code, name) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(code == chosen, role = Role.RadioButton) { chosen = code },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(code == chosen, null, Modifier.padding(12.dp))
                        Text(tr(name))
                    }
                }
            }
        },
        confirmButton = { TextButton({ onPick(chosen); onDismiss() }) { Text(tr(R.string.ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(tr(R.string.cancel)) } },
    )
}
