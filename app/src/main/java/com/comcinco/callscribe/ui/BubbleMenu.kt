// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.comcinco.callscribe.R
import com.comcinco.callscribe.tr

/** Una opción: [label] es lo que se ve y [description] lo que lee el lector de pantalla. */
class BubbleAction(@param:DrawableRes val icon: Int, val label: String, val description: String, val danger: Boolean = false, val run: () -> Unit)

/** El mensaje pulsado, dónde está en la pantalla y qué se puede hacer con él. */
class BubbleMenu(
    val bounds: Rect, val mine: Boolean, /** Con la esquina de arriba en pico. */ val pointed: Boolean,
    val above: List<BubbleAction>, val side: BubbleAction, val below: List<BubbleAction>,
)

/** Oscurece todo menos el mensaje y coloca las opciones a su alrededor: arriba, abajo y en el lado libre. */
@Composable
fun BubbleMenuOverlay(menu: BubbleMenu, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(140)) }
    val scrim = MaterialTheme.colorScheme.scrim
    val close = tr(R.string.menu_close)
    val insets = WindowInsets.safeDrawing
    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } }
                .semantics { contentDescription = close; onClick { onClose(); true } },
        ) {
            val hole = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(0f, 0f, size.width, size.height))
                val big = CornerRadius(18.dp.toPx())
                val tail = if (menu.pointed) CornerRadius(4.dp.toPx()) else big
                addRoundRect(RoundRect(menu.bounds, if (menu.mine) big else tail, if (menu.mine) tail else big, big, big))
            }
            drawPath(hole, scrim, alpha = 0.55f * shown.value)
        }
        Layout(
            {
                Actions(menu.above, onClose)
                Actions(menu.below, onClose)
                Action(menu.side, onClose)
            },
            Modifier.fillMaxSize().graphicsLayer { alpha = shown.value },
        ) { parts, c ->
            val margin = 4.dp.roundToPx()
            val gap = 8.dp.roundToPx()
            val (above, below, side) = parts.map { it.measure(Constraints(maxWidth = c.maxWidth - 2 * margin)) }
            val b = menu.bounds
            val top = insets.getTop(this) + margin
            val bottom = c.maxHeight - insets.getBottom(this) - margin
            fun x(center: Float, width: Int) = (center - width / 2f).toInt().coerceIn(margin, maxOf(margin, c.maxWidth - margin - width))
            fun y(at: Float, height: Int) = at.toInt().coerceIn(top, maxOf(top, bottom - height))
            layout(c.maxWidth, c.maxHeight) {
                // Un mensaje más alto que la pantalla no deja sitio fuera: entonces las opciones van encima de él.
                above.place(x(b.center.x, above.width), y(b.top - gap - above.height, above.height))
                below.place(x(b.center.x, below.width), y(b.bottom + gap, below.height))
                side.place(
                    x(if (menu.mine) b.left - gap - side.width / 2f else b.right + gap + side.width / 2f, side.width),
                    y(b.center.y - side.height / 2f, side.height),
                )
            }
        }
    }
}

@Composable
private fun Actions(actions: List<BubbleAction>, onClose: () -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (a in actions) Action(a, onClose) }

@Composable
private fun Action(a: BubbleAction, onClose: () -> Unit) = Surface(
    { onClose(); a.run() }, Modifier.semantics { contentDescription = a.description },
    shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 4.dp,
    contentColor = if (a.danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
) {
    Column(
        Modifier.widthIn(min = 56.dp, max = 132.dp).padding(horizontal = 8.dp, vertical = 8.dp),
        Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(a.icon), null, Modifier.size(22.dp))
        Text(a.label, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium)
    }
}
