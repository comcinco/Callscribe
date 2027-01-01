// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.io.IOException

/** Texto en el idioma del móvil. Vale también fuera de Compose: al cambiar de idioma Android rehace la pantalla. */
fun tr(@StringRes id: Int, vararg args: Any): String =
    if (args.isEmpty()) App.self.getString(id) else App.self.getString(id, *args)

fun trn(@PluralsRes id: Int, n: Int): String = App.self.resources.getQuantityString(id, n, n)

/** Un fallo que se le puede explicar al usuario. */
class Problem(@param:StringRes private val id: Int, private vararg val args: Any, cause: Throwable? = null) :
    IOException("Problem $id ${args.joinToString()}", cause) {
    fun text() = tr(id, *args)
}
