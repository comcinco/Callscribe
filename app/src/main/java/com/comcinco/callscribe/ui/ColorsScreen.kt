// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import com.comcinco.callscribe.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.comcinco.callscribe.R
import com.comcinco.callscribe.data.Mode
import com.comcinco.callscribe.data.Part
import com.comcinco.callscribe.data.Settings

private val PARTS = linkedMapOf(
    Part.MINE to R.string.part_mine, Part.THEIRS to R.string.part_theirs, Part.WALL to R.string.part_wall,
    Part.WORD to R.string.part_word, Part.ACCENT to R.string.part_accent,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ColorsScreen(settings: Settings, onBack: () -> Unit, onChange: ((Settings) -> Settings) -> Unit) {
    var editing by remember { mutableStateOf<Part?>(null) }
    val dark = settings.isDark()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr(R.string.colors)) },
                navigationIcon = { ActionIcon(R.drawable.ic_back, tr(R.string.back), onClick = onBack) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad)) {
            // Fijo arriba, para ver el cambio mientras se elige.
            Sample(Modifier.padding(horizontal = 16.dp))
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(Mode.SYSTEM to tr(R.string.mode_system), Mode.LIGHT to tr(R.string.mode_light), Mode.DARK to tr(R.string.mode_dark)).forEachIndexed { i, (m, name) ->
                        SegmentedButton(
                            settings.mode == m, { onChange { it.copy(mode = m) } }, SegmentedButtonDefaults.itemShape(i, 3), icon = {},
                        ) { Text(name, maxLines = 1) }
                    }
                }
                FlowRow(
                    Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), maxItemsInEachRow = 3,
                ) {
                    PALETTES.forEach { p ->
                        PaletteItem(p, dark, p.id == settings.palette && settings.custom.isEmpty(), Modifier.weight(1f)) {
                            onChange { it.copy(palette = p.id, custom = emptyMap()) }
                        }
                    }
                }
                Column {
                    Text(tr(R.string.change_color), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    PARTS.forEach { (part, name) ->
                        Row(
                            Modifier.fillMaxWidth().clickable(role = Role.Button) { editing = part }.padding(vertical = 12.dp),
                            Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
                        ) {
                            Swatch(settings.colorOf(part, dark), 32)
                            Text(tr(name), Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
    editing?.let { part ->
        ColorDialog(
            tr(PARTS.getValue(part)), settings.colorOf(part, dark), part in settings.custom,
            onReset = { onChange { it.copy(custom = it.custom - part) } },
            onDismiss = { editing = null },
        ) { c -> onChange { it.copy(custom = it.custom + (part to c.toArgb())) } }
    }
}

@Composable
private fun Swatch(color: Color, size: Int) = Box(
    Modifier.size(size.dp).clip(CircleShape).background(color).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
)

@Composable
private fun PaletteItem(p: Palette, dark: Boolean, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = p.colors(dark)
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.clip(shape).selectable(selected, role = Role.RadioButton, onClick = onClick)
            .background(MaterialTheme.colorScheme.surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(8.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(c.getValue(Part.WALL)).padding(6.dp),
            Arrangement.spacedBy(4.dp),
        ) {
            val bar = Modifier.fillMaxWidth(0.65f).height(12.dp).clip(RoundedCornerShape(6.dp))
            Box(bar.background(c.getValue(Part.THEIRS)))
            Box(bar.background(c.getValue(Part.MINE)).align(Alignment.End))
        }
        Text(tr(p.title), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Sample(modifier: Modifier) {
    val c = LocalChatColors.current
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.wall).padding(12.dp)
            .semantics(mergeDescendants = true) { contentDescription = tr(R.string.sample) },
        Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.clip(RoundedCornerShape(4.dp, 18.dp, 18.dp, 18.dp)).background(c.theirs).padding(12.dp, 8.dp)) {
            Text(tr(R.string.sample_1), color = c.onTheirs)
        }
        Text(
            buildAnnotatedString {
                append(tr(R.string.sample_2a))
                withStyle(SpanStyle(background = c.word, color = c.onWord)) { append(tr(R.string.sample_2b)) }
                append(tr(R.string.sample_2c))
            },
            Modifier.align(Alignment.End).clip(RoundedCornerShape(18.dp, 4.dp, 18.dp, 18.dp)).background(c.mine).padding(12.dp, 8.dp),
            color = c.onMine,
        )
    }
}

private val SWATCHES = listOf(
    0xFFFFFFFF, 0xFFE3E8F2, 0xFFD6F5C9, 0xFFD3ECFF, 0xFFFFE3B8, 0xFFFFD6DE,
    0xFFE53950, 0xFFF47B20, 0xFFF2B705, 0xFF2EA65A, 0xFF1B93C9, 0xFF7A4FD0,
    0xFF8E2437, 0xFF7A4A12, 0xFF125744, 0xFF1F4E79, 0xFF2F4BC7, 0xFF171C25,
).map { Color(it) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorDialog(
    title: String, initial: Color, customized: Boolean, onReset: () -> Unit, onDismiss: () -> Unit, onPick: (Color) -> Unit,
) {
    var hsv by remember { mutableStateOf(FloatArray(3).also { android.graphics.Color.colorToHSV(initial.toArgb(), it) }) }
    val color = Color(android.graphics.Color.HSVToColor(hsv))
    fun with(i: Int, v: Float) { hsv = hsv.copyOf().also { it[i] = v } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(color)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)).padding(16.dp),
                ) { Text(tr(R.string.color_text), color = textOn(color)) }
                FlowRow(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, maxItemsInEachRow = 6) {
                    SWATCHES.forEach { c ->
                        val hex = "#%06X".format(c.toArgb() and 0xFFFFFF)
                        Box(
                            Modifier.size(42.dp).clip(CircleShape).clickable(role = Role.Button) {
                                hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }
                            }.semantics { contentDescription = "Color $hex" },
                            Alignment.Center,
                        ) { Swatch(c, 32) }
                    }
                }
                Column {
                    Channel(tr(R.string.hue), hsv[0], 360f) { with(0, it) }
                    Channel(tr(R.string.saturation), hsv[1], 1f) { with(1, it) }
                    Channel(tr(R.string.brightness), hsv[2], 1f) { with(2, it) }
                }
            }
        },
        confirmButton = { TextButton({ onPick(color); onDismiss() }) { Text(tr(R.string.use_color)) } },
        dismissButton = {
            if (customized) TextButton({ onReset(); onDismiss() }) { Text(tr(R.string.restore)) }
            else TextButton(onDismiss) { Text(tr(R.string.cancel)) }
        },
    )
}

@Composable
private fun Channel(name: String, value: Float, max: Float, onChange: (Float) -> Unit) = Column {
    Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Slider(value, onChange, Modifier.fillMaxWidth().height(36.dp).semantics { contentDescription = name }, valueRange = 0f..max)
}
