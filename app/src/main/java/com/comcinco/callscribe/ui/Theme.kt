// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import com.comcinco.callscribe.R
import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.comcinco.callscribe.data.Mode
import com.comcinco.callscribe.data.Part
import com.comcinco.callscribe.data.Settings

@Immutable
data class ChatColors(
    val wall: Color,
    val mine: Color, val onMine: Color,
    val theirs: Color, val onTheirs: Color,
    val word: Color, val onWord: Color,
    /** Las dos voces en la onda. */
    val myWave: Color, val theirWave: Color,
)

val LocalChatColors = staticCompositionLocalOf<ChatColors> { error("sin tema") }

/** Una paleta es un color por cada parte, en claro y en oscuro. */
class Palette(val id: String, @param:androidx.annotation.StringRes val title: Int, private val light: Map<Part, Color>, private val dark: Map<Part, Color>) {
    fun colors(isDark: Boolean) = if (isDark) dark else light
}

private fun parts(accent: Long, mine: Long, theirs: Long, wall: Long, word: Long) = mapOf(
    Part.ACCENT to Color(accent), Part.MINE to Color(mine), Part.THEIRS to Color(theirs),
    Part.WALL to Color(wall), Part.WORD to Color(word),
)

val PALETTES = listOf(
    Palette("azul", R.string.p_blue, parts(0xFF2F4BC7, 0xFF2F4BC7, 0xFFFFFFFF, 0xFFE3E8F2, 0xFFFFC46B), parts(0xFFAEBBFF, 0xFF33489F, 0xFF252C39, 0xFF10141B, 0xFFFFC46B)),
    Palette("verde", R.string.p_green, parts(0xFF0B7A5B, 0xFFD6F5C9, 0xFFFFFFFF, 0xFFEAE4DA, 0xFFFFD25E), parts(0xFF6FD9B1, 0xFF125744, 0xFF222E33, 0xFF0D1519, 0xFFFFD25E)),
    Palette("celeste", R.string.p_sky, parts(0xFF1B7FC4, 0xFFD3ECFF, 0xFFFFFFFF, 0xFFCBDDE9, 0xFFFFCF70), parts(0xFF7FC4F5, 0xFF2A5F8A, 0xFF1F2C38, 0xFF0F1820, 0xFFFFCF70)),
    Palette("violeta", R.string.p_violet, parts(0xFF7440BF, 0xFF7440BF, 0xFFFFFFFF, 0xFFEBE5F4, 0xFF9BE8C8), parts(0xFFCDB0FF, 0xFF563288, 0xFF2C2638, 0xFF15111C, 0xFF9BE8C8)),
    Palette("coral", R.string.p_coral, parts(0xFFB93A4B, 0xFFB93A4B, 0xFFFFFFFF, 0xFFF5E6E4, 0xFFFFD98A), parts(0xFFFFB1B5, 0xFF85303C, 0xFF35272A, 0xFF1A1213, 0xFFFFD98A)),
    Palette("gris", R.string.p_gray, parts(0xFF3C424D, 0xFF3C424D, 0xFFFFFFFF, 0xFFE6E7EA, 0xFFFFE07A), parts(0xFFD3D7DF, 0xFF474D59, 0xFF26292F, 0xFF101114, 0xFFFFE07A)),
)

fun Settings.colorOf(part: Part, isDark: Boolean): Color = custom[part]?.let { Color(it) }
    ?: (PALETTES.firstOrNull { it.id == palette } ?: PALETTES[0]).colors(isDark).getValue(part)

fun contrast(a: Color, b: Color): Float {
    val x = a.luminance() + 0.05f
    val y = b.luminance() + 0.05f
    return if (x > y) x / y else y / x
}

private val ink = Color(0xFF1A1E27)
private val paper = Color(0xFFF3F5FF)

/** Blanco o negro, lo que se lea mejor encima. */
fun textOn(bg: Color) = if (contrast(ink, bg) >= contrast(paper, bg)) ink else paper

/** El mismo color, aclarado u oscurecido lo justo para distinguirse de [bg]. */
fun legible(color: Color, bg: Color, ratio: Float): Color {
    if (contrast(color, bg) >= ratio) return color
    val to = if (contrast(Color.Black, bg) > contrast(Color.White, bg)) Color.Black else Color.White
    return (1..20).map { lerp(color, to, it / 20f) }.first { contrast(it, bg) >= ratio || it == to }
}

private fun scheme(s: Settings, isDark: Boolean): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    val surface = if (isDark) Color(0xFF171C25) else Color(0xFFFAFBFD)
    val text = if (isDark) Color(0xFFE4E7EF) else ink
    val accent = legible(s.colorOf(Part.ACCENT, isDark), surface, 4.5f)
    // Los fondos de la app llevan un punto del color principal.
    fun tint(c: Color, amount: Float) = lerp(c, accent, amount)
    val soft = tint(surface, if (isDark) 0.28f else 0.15f)
    val note = lerp(surface, s.colorOf(Part.WORD, isDark), if (isDark) 0.25f else 0.4f)
    return base.copy(
        primary = accent, onPrimary = textOn(accent),
        primaryContainer = soft, onPrimaryContainer = legible(accent, soft, 4.5f),
        secondaryContainer = note, onSecondaryContainer = textOn(note),
        background = tint(if (isDark) Color(0xFF10141B) else Color(0xFFF1F3F7), 0.03f), onBackground = text,
        surface = surface, onSurface = text,
        onSurfaceVariant = if (isDark) Color(0xFFA5ADC0) else Color(0xFF596175),
        surfaceVariant = tint(surface, 0.1f),
        surfaceContainerLow = tint(surface, 0.02f), surfaceContainer = tint(surface, 0.04f),
        surfaceContainerHigh = if (isDark) tint(Color(0xFF252C39), 0.03f) else Color.White,
        surfaceContainerHighest = tint(surface, 0.12f),
    )
}

fun chatColors(s: Settings, isDark: Boolean, surface: Color = s.colorOf(Part.WALL, isDark)): ChatColors {
    val mine = s.colorOf(Part.MINE, isDark)
    val theirs = s.colorOf(Part.THEIRS, isDark)
    val word = s.colorOf(Part.WORD, isDark)
    val accent = s.colorOf(Part.ACCENT, isDark)
    return ChatColors(
        wall = s.colorOf(Part.WALL, isDark), mine = mine, onMine = textOn(mine), theirs = theirs, onTheirs = textOn(theirs),
        word = word, onWord = textOn(word),
        myWave = legible(accent, surface, 3f), theirWave = legible(word, surface, 3f),
    )
}

@Composable
fun Settings.isDark() = when (mode) { Mode.SYSTEM -> isSystemInDarkTheme(); Mode.LIGHT -> false; Mode.DARK -> true }

@Composable
fun AppTheme(settings: Settings, content: @Composable () -> Unit) {
    val isDark = settings.isDark()
    val colors = remember(settings, isDark) { scheme(settings, isDark) }
    val chat = remember(settings, isDark) { chatColors(settings, isDark, colors.surface) }
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let {
            val bars = WindowCompat.getInsetsController(it, view)
            bars.isAppearanceLightStatusBars = !isDark
            bars.isAppearanceLightNavigationBars = !isDark
        }
    }
    CompositionLocalProvider(LocalChatColors provides chat) { MaterialTheme(colorScheme = colors, content = content) }
}
