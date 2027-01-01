// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Mode { SYSTEM, LIGHT, DARK }

/** Partes de la app cuyo color se puede elegir. */
enum class Part { ACCENT, MINE, THEIRS, WALL, WORD }

data class Settings(
    val mode: Mode = Mode.SYSTEM,
    val palette: String = "azul",
    /** Colores elegidos a mano (ARGB), por encima de los de la paleta. */
    val custom: Map<Part, Int> = emptyMap(),
    val marksExplained: Boolean = false,
    /** No quiere que se le ofrezca el modelo de resúmenes en la pantalla principal. */
    val summaryDeclined: Boolean = false,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Settings> = _state.asStateFlow()

    private fun read() =
    Settings(
        mode = Mode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: Mode.SYSTEM,
        palette = prefs.getString("palette", null) ?: "azul",
        custom = Part.entries.filter { prefs.contains("color.$it") }.associateWith { prefs.getInt("color.$it", 0) },
        marksExplained = prefs.getBoolean("marksExplained", false),
        summaryDeclined = prefs.getBoolean("summaryDeclined", false),
    )

    fun reload() { _state.value = read() }

    fun update(change: (Settings) -> Settings) {
        val s = change(_state.value)
        _state.value = s
        prefs.edit {
            putString("mode", s.mode.name)
            putString("palette", s.palette)
            Part.entries.forEach { p -> s.custom[p]?.let { putInt("color.$p", it) } ?: remove("color.$p") }
            putBoolean("marksExplained", s.marksExplained)
            putBoolean("summaryDeclined", s.summaryDeclined)
        }
    }
}
