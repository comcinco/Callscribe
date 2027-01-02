// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.comcinco.callscribe.R
import com.comcinco.callscribe.data.Bubble
import com.comcinco.callscribe.data.Call
import com.comcinco.callscribe.data.Edited
import com.comcinco.callscribe.data.Span
import com.comcinco.callscribe.data.blank
import com.comcinco.callscribe.data.blankBubble
import com.comcinco.callscribe.data.retimed
import com.comcinco.callscribe.data.span
import com.comcinco.callscribe.data.timed
import com.comcinco.callscribe.data.withCut
import com.comcinco.callscribe.data.withNew
import com.comcinco.callscribe.data.withText
import com.comcinco.callscribe.engine.AudioDecoder
import com.comcinco.callscribe.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.CancellationException

/** Qué parte de la burbuja se arrastra. NEW: una recién creada, que se alarga sin soltar el dedo. */
enum class Grip { BODY, START, END, NEW }

/** Un arrastre en marcha. Nada se guarda hasta que se suelta el dedo. */
private class Drag(val index: Int, val base: Bubble, val grip: Grip, val top0: Double, val y0: Float) {
    var moved by mutableFloatStateOf(0f)
}

/** Qué trozo de la llamada se ve y qué burbuja está elegida. Los tiempos, en segundos. */
class TimelineState {
    var opened = false
    var top by mutableDoubleStateOf(0.0)
    var pxPerSecond by mutableFloatStateOf(0f)
    var height by mutableIntStateOf(0)
    var selected by mutableIntStateOf(-1)
    /** La pantalla sigue al audio hasta que se mueve con el dedo. */
    var follow by mutableStateOf(false)
    /** Cómo quedaron los mensajes tras el último cambio hecho aquí. */
    var own: List<Bubble>? = null
    /** Dónde hay que ir en cuanto se sepa el tamaño de la pantalla. */
    var goTo: Double? = null

    fun open(at: Double) {
        opened = true
        selected = -1
        follow = false
        goTo = at
        place()
    }

    fun place() {
        if (height == 0 || pxPerSecond == 0f) return
        goTo?.let { top = it - height * 0.15 / pxPerSecond }
        goTo = null
    }

    fun clamp(duration: Double) {
        if (pxPerSecond == 0f) return
        // Algo de aire, para poder agarrar lo que está al principio y al final.
        val air = height * 0.3 / pxPerSecond
        top = top.coerceIn(-air, maxOf(-air, duration - height / pxPerSecond + air))
    }

    /** Un mensaje en blanco de un segundo donde está el reproductor. */
    fun create(call: Call, speaker: Int, at: Double, onChange: ((Call) -> Call) -> Unit) {
        val duration = call.durationMs / 1000.0
        val start = at.coerceIn(0.0, maxOf(0.0, duration - 1))
        apply(onChange) { it.withNew(blankBubble(speaker, Span(start, minOf(start + 1, duration)))) }
    }

    fun apply(onChange: ((Call) -> Call) -> Unit, change: (Call) -> Edited) = onChange { c ->
        val r = change(c)
        selected = r.index
        own = r.call.bubbles
        r.call
    }
}

/** El volumen de la llamada, 0..1, con [PER_SECOND] valores por segundo. Mientras se lee el audio, el aproximado. */
class Sound(val peaks: FloatArray, val perSecond: Float)

private const val PER_SECOND = 50

@Composable
fun rememberSound(call: Call, audio: File, wanted: Boolean): Sound? {
    val needed = remember(call.id) { mutableStateOf(false) }
    if (wanted) needed.value = true
    return produceState<Sound?>(null, call.id, needed.value) {
        if (!needed.value || value != null) return@produceState
        value = Sound(FloatArray(call.peaks.size) { call.peaks[it] / 100f }, call.peaks.size * 1000f / call.durationMs.coerceAtLeast(1))
        value = withContext(Dispatchers.IO) {
            try {
                val p = AudioDecoder.decode(audio, null, PER_SECOND) { isActive }.peaks
                // Un golpe suelto no debe aplastar todo lo demás.
                val high = p.sorted().getOrElse(p.size * 99 / 100) { 1 }.coerceAtLeast(1)
                Sound(FloatArray(p.size) { (p[it].toFloat() / high).coerceAtMost(1f) }, PER_SECOND.toFloat())
            } catch (e: CancellationException) {
                null
            } catch (e: Exception) {
                Log.w("Timeline", "Sin onda fina", e)
                null
            }
        } ?: value
    }.value
}

private val GUTTER = 88.dp
private val PAD = 7.dp

/** La llamada en vertical a escala: cada burbuja empieza y acaba donde se oye, y se arrastra para corregirlo. */
@Composable
fun Timeline(call: Call, state: TimelineState, player: CallPlayer, sound: Sound?, onChange: ((Call) -> Call) -> Unit) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val current by rememberUpdatedState(call)
    val change by rememberUpdatedState(onChange)
    val duration = call.durationMs / 1000.0
    var drag by remember { mutableStateOf<Drag?>(null) }
    var writing by remember { mutableStateOf(false) }
    // Se está eligiendo por qué palabra partir la burbuja elegida.
    var cutting by remember(state.selected) { mutableStateOf(false) }
    BackHandler(cutting) { cutting = false }
    if (state.pxPerSecond == 0f) state.pxPerSecond = with(density) { 56.dp.toPx() }

    /** Cómo va quedando lo que se arrastra. */
    fun Drag.span(): Span {
        val by = moved / state.pxPerSecond + (state.top - top0)
        return when (grip) {
            Grip.BODY -> base.span.movedBy(by, duration)
            Grip.START -> base.span.startMovedBy(by, duration)
            Grip.END -> base.span.endMovedBy(by, duration)
            // Sin mover el dedo se queda en un segundo; moviéndolo, acaba donde está el dedo.
            Grip.NEW -> if (Math.abs(moved) < 12 * density.density) base.span else Span(base.start, base.start + Span.MIN).endMovedBy(by - Span.MIN, duration)
        }
    }

    fun start(index: Int, base: Bubble, grip: Grip, y: Float) {
        player.pause()
        state.follow = false
        drag = Drag(index, base, grip, state.top, y)
    }

    fun drop() {
        val d = drag ?: return
        drag = null
        val to = d.span()
        if (d.grip == Grip.NEW) state.apply(change) { it.withNew(d.base.timed(to)) }
        else if (to != d.base.span) state.apply(change) { it.retimed(d.index, to) }
        else return
        // Lo que se acaba de tocar: el borde movido, o el mensaje entero.
        val from = if (d.grip == Grip.END) maxOf(to.start, to.end - 2) else to.start
        val until = if (d.grip == Grip.START) minOf(to.end, to.start + 2) else to.end
        player.playSpan((from * 1000).toLong(), (until * 1000).toLong())
    }

    // Con el dedo cerca del borde, la pantalla avanza sola para poder llegar más lejos.
    LaunchedEffect(drag) {
        val d = drag ?: return@LaunchedEffect
        val edge = 56 * density.density
        var last = withFrameNanos { it }
        while (true) {
            val t = withFrameNanos { it }
            if (drag !== d) break
            val y = d.y0 + d.moved
            val push = if (y < edge) y - edge else if (y > state.height - edge) y - state.height + edge else 0f
            if (push != 0f && d.moved != 0f) {
                state.top += (push / edge).coerceIn(-1f, 1f) * 320 * density.density / state.pxPerSecond * minOf(t - last, 50_000_000L) / 1e9
                state.clamp(duration)
            }
            last = t
        }
    }
    LaunchedEffect(player, state) {
        snapshotFlow { if (state.follow) player.positionMs else -1 }.collect {
            if (it >= 0 && state.height > 0) {
                state.top = it / 1000.0 - state.height * 0.4 / state.pxPerSecond
                state.clamp(duration)
            }
        }
    }

    val bubbles by rememberUpdatedState(call.bubbles)
    val visible by remember {
        derivedStateOf {
            val bottom = state.top + state.height / state.pxPerSecond
            val margin = 48 * density.density / state.pxPerSecond // las burbujas muy cortas se dibujan algo más altas
            bubbles.indices.filter { bubbles[it].end + margin >= state.top && bubbles[it].start <= bottom }
        }
    }
    val scroll = rememberScrollableState { dy ->
        state.follow = false
        val before = state.top
        state.top -= dy / state.pxPerSecond
        state.clamp(duration)
        ((before - state.top) * state.pxPerSecond).toFloat()
    }

    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().clipToBounds()
                .onSizeChanged { state.height = it.height; state.place(); state.clamp(duration) }
                // Pellizcar: antes que nadie, para que el segundo dedo no arrastre ni desplace.
                .pointerInput(duration) {
                    awaitEachGesture {
                        awaitFirstDown(false, PointerEventPass.Initial)
                        do {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            if (e.changes.count { it.pressed } > 1 && drag == null) {
                                val y = e.calculateCentroid(useCurrent = false).y
                                val zoom = e.calculateZoom()
                                if (y.isFinite() && zoom > 0) {
                                    state.follow = false
                                    val at = state.top + y / state.pxPerSecond
                                    state.pxPerSecond = (state.pxPerSecond * zoom).coerceIn(14.dp.toPx(), 320.dp.toPx())
                                    state.top = at - e.calculateCentroid(useCurrent = true).y / state.pxPerSecond
                                    state.clamp(duration)
                                }
                                e.changes.forEach { it.consume() }
                            }
                        } while (e.changes.any { it.pressed })
                    }
                }
                .scrollable(scroll, Orientation.Vertical, enabled = drag == null)
                .pointerInput(duration) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var up: PointerInputChange? = null
                        val held = try {
                            withTimeout(viewConfiguration.longPressTimeoutMillis) { up = waitForUpOrCancellation() }
                            false
                        } catch (e: PointerEventTimeoutCancellationException) {
                            true
                        }
                        val at = (state.top + down.position.y / state.pxPerSecond).coerceIn(0.0, duration)
                        val gutter = GUTTER.toPx()
                        if (!held) {
                            up?.let {
                                it.consume()
                                state.selected = -1
                                player.seek((at * 1000).toLong())
                            }
                        } else if (down.position.x > gutter && duration > Span.MIN) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            state.selected = -1
                            val right = down.position.x > gutter + (size.width - gutter) / 2
                            val from = at.coerceAtMost(maxOf(0.0, duration - 1))
                            start(
                                -1, blankBubble(if (right) current.me else 1 - current.me, Span(from, minOf(from + 1, duration))),
                                Grip.NEW, down.position.y,
                            )
                            try {
                                drag(down.id) { drag?.let { d -> d.moved += it.positionChange().y }; it.consume() }
                                drop()
                            } finally {
                                drag = null
                            }
                        }
                    }
                },
        ) {
            val lane = (maxWidth - GUTTER - 8.dp) / 2
            Ruler(call, state, sound, { player.positionMs / 1000.0 })
            fun left(speaker: Int) = if (speaker == call.me) GUTTER + lane + 4.dp else GUTTER
            val d = drag
            for (i in visible) if (i < call.bubbles.size && i != d?.index) key(i) {
                val original = call.bubbles[i]
                Block(
                    original, original.speaker == call.me, i == state.selected, state,
                    Modifier.zIndex(if (i == state.selected) 1f else 0f).offset(x = left(original.speaker)).width(lane),
                    onCut = { word: Int ->
                        cutting = false
                        state.apply(change) { it.withCut(i, word) }
                    }.takeIf { cutting && i == state.selected }, lane = lane,
                ) {
                    state.selected = i
                    state.follow = false
                    player.pause()
                    player.seek((original.start * 1000).toLong())
                }
            }
            val held = d?.let { it.base.timed(it.span()) }
            val chosen = held ?: call.bubbles.getOrNull(state.selected)
            if (held != null) Block(held, held.speaker == call.me, true, state, Modifier.zIndex(1f).offset(x = left(held.speaker)).width(lane)) {}
            Overlay(chosen?.span, state) { player.positionMs / 1000.0 }
            // Lo que se agarra va aparte de lo que se ve, y no cambia mientras dura el arrastre.
            if (chosen != null && !cutting && d?.grip != Grip.NEW) for (grip in listOf(Grip.BODY, Grip.START, Grip.END)) key(grip) {
                val shown by rememberUpdatedState(chosen)
                val begin by rememberUpdatedState { y: Float -> start(state.selected, call.bubbles[state.selected], grip, y) }
                val end by rememberUpdatedState(::drop)
                fun edge(t: Double) = ((t - state.top) * state.pxPerSecond).toFloat()
                val reach = with(density) { 40.dp.toPx() }
                fun y(): Float = when (grip) {
                    Grip.START -> edge(shown.start) - reach
                    Grip.END -> maxOf(edge(shown.end), edge(shown.start) + with(density) { MIN_HEIGHT.toPx() })
                    else -> edge(shown.start)
                }
                val tall = with(density) { ((shown.end - shown.start) * state.pxPerSecond).toFloat().toDp() }.coerceIn(MIN_HEIGHT, maxHeight * 3)
                Box(
                    Modifier.zIndex(2f).offset(x = left(chosen.speaker)).offset { IntOffset(0, y().coerceIn(-1e6f, 1e6f).toInt()) }
                        .width(lane).height(if (grip == Grip.BODY) tall else 40.dp)
                        .pointerInput(grip) {
                            detectVerticalDragGestures(
                                onDragStart = { begin(y() + it.y) }, onDragEnd = { end() }, onDragCancel = { drag = null },
                            ) { c, dy -> c.consume(); drag?.let { it.moved += dy } }
                        }
                        // Un toque aquí no debe deseleccionar.
                        .pointerInput(grip) { detectTapGestures {} },
                ) {
                    if (grip != Grip.BODY) Box(
                        Modifier.align(if (grip == Grip.START) Alignment.BottomCenter else Alignment.TopCenter)
                            .padding(vertical = 3.dp).size(44.dp, 16.dp)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)),
                        Alignment.Center,
                    ) { Box(Modifier.size(20.dp, 3.dp).background(MaterialTheme.colorScheme.onPrimary, RoundedCornerShape(50))) }
                }
            }
        }
        val selected = drag?.let { it.base.timed(it.span()) } ?: call.bubbles.getOrNull(state.selected)
        Panel(
            selected, cutting, onCutting = { player.pause(); cutting = it },
            onListen = { selected?.let { state.follow = false; player.playSpan((it.start * 1000).toLong(), (it.end * 1000).toLong()) } },
            onWrite = { player.pause(); writing = true },
            onSwap = {
                state.apply(onChange) { c ->
                    val i = state.selected
                    Edited(c.copy(bubbles = c.bubbles.mapIndexed { k, b -> if (k == i) b.copy(speaker = 1 - b.speaker) else b }), i)
                }
            },
            onRemove = { state.apply(onChange) { c -> Edited(c.copy(bubbles = c.bubbles.filterIndexed { k, _ -> k != state.selected }), -1) } },
        )
    }
    // Al deshacer, la burbuja elegida puede no estar o ser otra.
    LaunchedEffect(call.bubbles) { if (state.own != null && call.bubbles !== state.own) { state.selected = -1; state.own = null } }
    val b = call.bubbles.getOrNull(state.selected)
    if (writing && b != null) WriteDialog(if (b.blank) "" else b.text, { writing = false }) { t ->
        state.apply(onChange) { it.withText(state.selected, t) }
    }
}

private val MIN_HEIGHT = 20.dp

/** Las marcas de tiempo y el dibujo del sonido, con el color de quien habla. */
@Composable
private fun Ruler(call: Call, state: TimelineState, sound: Sound?, now: () -> Double) {
    val colors = LocalChatColors.current
    val faint = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer(64)
    val style = TextStyle(color = faint, fontSize = 11.sp, fontFeatureSettings = "tnum")
    Canvas(Modifier.fillMaxSize()) {
        val scale = state.pxPerSecond
        val from = state.top
        val to = from + size.height / scale
        val duration = call.durationMs / 1000.0
        val step = rulerStep(scale, 44.dp.toPx())
        var t = (Math.floor(maxOf(from, 0.0) / step) * step).toInt()
        while (t <= minOf(to, duration)) {
            val y = ((t - from) * scale).toFloat()
            drawLine(faint.copy(alpha = 0.22f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            // Medido aparte: drawText con el texto sin medir falla si la marca cae justo en el borde de abajo.
            drawText(measurer.measure(clock(t * 1000L), style), topLeft = Offset(6.dp.toPx(), y + 2.dp.toPx()))
            t += step
        }
        if (sound == null || sound.peaks.isEmpty()) return@Canvas
        val center = 62.dp.toPx()
        val half = 19.dp.toPx()
        // Las barras van ancladas al audio, no a la pantalla, para que no bailen al desplazarse.
        val bar = 3.dp.toPx() / scale
        var k = Math.floor(maxOf(from, 0.0) / bar).toLong()
        val seen = call.bubbles.filter { it.end >= from && it.start <= to }
        while (k * bar < minOf(to, duration)) {
            val a = k * bar
            val i = (a * sound.perSecond).toInt().coerceIn(0, sound.peaks.size - 1)
            val j = ((a + bar) * sound.perSecond).toInt().coerceIn(i, sound.peaks.size - 1)
            var peak = 0f
            for (n in i..j) peak = maxOf(peak, sound.peaks[n])
            val who = seen.firstOrNull { it.start <= a + bar / 2 && it.end >= a + bar / 2 }?.speaker
            val w = maxOf(half * peak, 1.dp.toPx())
            val color = when (who) { null -> faint; call.me -> colors.myWave; else -> colors.theirWave }
            val y = ((a - from) * scale).toFloat()
            drawRoundRect(
                color.copy(alpha = if (a <= now()) 1f else 0.6f), Offset(center - w, y), Size(w * 2, 2.dp.toPx()), CornerRadius(1.dp.toPx()),
            )
            k++
        }
    }
}

/** Hasta dónde llega lo elegido, también sobre el sonido, y por dónde va el audio. */
@Composable
private fun Overlay(chosen: Span?, state: TimelineState, now: () -> Double) {
    val primary = MaterialTheme.colorScheme.primary
    val head = MaterialTheme.colorScheme.error
    Canvas(Modifier.fillMaxSize().zIndex(1.5f)) {
        fun y(t: Double) = ((t - state.top) * state.pxPerSecond).toFloat()
        if (chosen != null) {
            drawRect(primary.copy(alpha = 0.12f), Offset(36.dp.toPx(), y(chosen.start)), Size((GUTTER - 36.dp).toPx(), y(chosen.end) - y(chosen.start)))
            for (t in listOf(chosen.start, chosen.end)) drawLine(primary, Offset(36.dp.toPx(), y(t)), Offset(size.width, y(t)), 1.5.dp.toPx())
        }
        drawLine(head, Offset(36.dp.toPx(), y(now())), Offset(size.width, y(now())), 1.5.dp.toPx())
        drawCircle(head, 4.dp.toPx(), Offset(36.dp.toPx(), y(now())))
    }
}

/** Una burbuja tan alta como dura. */
@Composable
private fun Block(
    b: Bubble, mine: Boolean, chosen: Boolean, state: TimelineState, modifier: Modifier,
    onCut: ((Int) -> Unit)? = null, lane: Dp = 0.dp, onTap: () -> Unit,
) {
    val colors = LocalChatColors.current
    val fg = if (mine) colors.onMine else colors.onTheirs
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(0)
    val style = TextStyle(color = fg, fontSize = 13.sp, lineHeight = 17.sp)
    val words = remember(b.words.map { it.text }, fg, density) {
        b.words.map { measurer.measure(it.text, if (it.unheard) style.copy(fontStyle = FontStyle.Italic) else style, softWrap = false, maxLines = 1) }
    }
    val tap by rememberUpdatedState(onTap)
    val tall = with(density) { ((b.end - b.start) * state.pxPerSecond).toFloat().toDp() }
    val widths = remember(words) { words.map { it.size.width.toFloat() } }
    // Para partirla hay que ver todas las palabras, aunque dure menos de lo que ocupan.
    val needed = if (onCut == null) MIN_HEIGHT else with(density) {
        val n = textLines(b, widths, 4.dp.toPx(), (lane - PAD * 2).toPx(), 17.sp.toPx(), Float.MAX_VALUE, state.pxPerSecond).size
        (17.sp.toPx() * n).toDp() + PAD * 2
    }
    val height = maxOf(tall, MIN_HEIGHT, needed).coerceAtMost(20_000.dp)
    val shape = RoundedCornerShape(minOf(12.dp, height / 2))
    val cut by rememberUpdatedState(onCut)
    // Dónde se dibujó cada palabra, para saber cuál se toca.
    val places = remember { mutableListOf<Rect>() }
    Canvas(
        modifier.offset { IntOffset(0, ((b.start - state.top) * state.pxPerSecond).coerceIn(-1e6, 1e6).toInt()) }
            .height(height)
            .background(if (mine) colors.mine else colors.theirs, shape)
            .border(if (chosen) 2.dp else 1.dp, if (chosen) MaterialTheme.colorScheme.primary else colors.wall, shape)
            .semantics {
                contentDescription = "${clock((b.start * 1000).toLong())} ${tr(if (mine) R.string.you else R.string.other)}: ${b.text}"
                selected = chosen
                onClick { tap(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures { at ->
                    val c = cut
                    if (c == null) tap()
                    else places.indices.minByOrNull { k ->
                        // El renglón manda; dentro de él, la palabra más cercana.
                        val r = places[k]
                        maxOf(r.top - at.y, at.y - r.bottom, 0f) * 100 + maxOf(r.left - at.x, at.x - r.right, 0f)
                    }?.takeIf { it > 0 }?.let(c)
                }
            },
    ) {
        val line = 17.sp.toPx()
        val pad = PAD.toPx()
        val top = if (size.height < line + pad * 2) (size.height - line) / 2 else pad
        val lines = textLines(b, widths, 4.dp.toPx(), size.width - pad * 2, line, size.height - top * 2, state.pxPerSecond)
        places.clear()
        for (l in lines) {
            var x = pad
            for (k in l.from until l.to) {
                val place = Rect(Offset(x, top + l.y), Size(words[k].size.width.toFloat(), line))
                places += place
                if (onCut != null && k > 0) drawRoundRect(
                    fg.copy(alpha = 0.2f), Offset(place.left - 1.5.dp.toPx(), place.top + 1.dp.toPx()),
                    Size(place.width + 3.dp.toPx(), line - 2.dp.toPx()), CornerRadius(4.dp.toPx()),
                )
                drawText(words[k], topLeft = Offset(x, top + l.y))
                x += words[k].size.width + 4.dp.toPx()
            }
        }
    }
}

/** Lo que se puede hacer con la burbuja elegida, o cómo se usa esto si no hay ninguna. */
@Composable
private fun Panel(b: Bubble?, cutting: Boolean, onCutting: (Boolean) -> Unit, onListen: () -> Unit, onWrite: () -> Unit, onSwap: () -> Unit, onRemove: () -> Unit) =
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (b == null) {
                Text(tr(R.string.timeline_help), Modifier.padding(end = 12.dp, top = 8.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyMedium)
                return@Row
            }
            if (cutting) {
                Text(tr(R.string.timeline_cut), Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                TextButton({ onCutting(false) }) { Text(tr(R.string.cancel)) }
                return@Row
            }
            Text(
                "${clockTenths(b.start)} – ${clockTenths(b.end)}", Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"), maxLines = 2,
            )
            if (b.blank) TextButton(onWrite) { Text(tr(R.string.timeline_write)) }
            ActionIcon(R.drawable.ic_play, tr(R.string.time_listen), onClick = onListen)
            if (!b.blank) ActionIcon(R.drawable.ic_edit, tr(R.string.msg_edit), onClick = onWrite)
            if (b.words.size > 1) ActionIcon(R.drawable.ic_split, tr(R.string.msg_split)) { onCutting(true) }
            ActionIcon(R.drawable.ic_swap, tr(R.string.msg_move), onClick = onSwap)
            ActionIcon(R.drawable.ic_delete, tr(R.string.msg_delete), onClick = onRemove)
        }
    }

@Composable
private fun WriteDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(TextFieldValue(current, TextRange(current.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.msg_text)) },
        text = {
            OutlinedTextField(
                text, { text = it }, Modifier.focusRequester(focus), placeholder = { Text(tr(R.string.msg_write)) }, maxLines = 8,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
            )
        },
        confirmButton = { TextButton({ onConfirm(text.text); onDismiss() }, enabled = text.text.isNotBlank()) { Text(tr(R.string.save)) } },
        dismissButton = { TextButton(onDismiss) { Text(tr(R.string.cancel)) } },
    )
}
