// SPDX-FileCopyrightText: 2026-2027 Juan Jiménez Martínez
// SPDX-License-Identifier: GPL-3.0-only

package com.comcinco.callscribe.ui

import com.comcinco.callscribe.tr
import com.comcinco.callscribe.trn
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.comcinco.callscribe.R
import com.comcinco.callscribe.TranscribeService
import com.comcinco.callscribe.data.Bubble
import com.comcinco.callscribe.data.Call
import com.comcinco.callscribe.data.Piece
import com.comcinco.callscribe.data.Progress
import com.comcinco.callscribe.data.Settings
import com.comcinco.callscribe.data.Status
import com.comcinco.callscribe.data.toggled
import com.comcinco.callscribe.data.withMessage
import com.comcinco.callscribe.data.withSplit
import java.io.File
import kotlin.math.abs
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalHapticFeedback
import com.comcinco.callscribe.data.Span
import com.comcinco.callscribe.data.span
import com.comcinco.callscribe.data.withEdit
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/** Última burbuja que ha empezado en [t] segundos, o -1. */
fun activeBubble(bubbles: List<Bubble>, t: Double): Int = bubbles.indexOfLast { it.start <= t }

/** Última palabra que ha empezado, o -1. */
fun activeWord(b: Bubble, t: Double): Int = b.words.indexOfLast { it.start <= t }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    call: Call, audio: File, progress: Progress?, settings: Settings, modelsReady: Boolean, onModels: () -> Unit,
    onBack: () -> Unit, onUpdate: ((Call) -> Call) -> Unit, onDelete: () -> Unit,
    onSettings: ((Settings) -> Settings) -> Unit,
    onRetry: (String) -> Unit, onSummarize: (() -> Unit)?, onShare: () -> Unit, onPdf: () -> Unit, onCopy: (String) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    var nameMenu by remember { mutableStateOf(false) }
    var describing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var retrying by remember { mutableStateOf(false) }
    var bubbleMenu by remember { mutableStateOf<BubbleMenu?>(null) }
    val done = call.status == Status.DONE
    var timeline by rememberSaveable { mutableStateOf(false) }
    // Cómo estaban los mensajes antes de cada cambio hecho en la línea de tiempo.
    var undo by remember(timeline) { mutableStateOf(emptyList<List<Bubble>>()) }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(LocalChatColors.current.wall).imePadding()) {
        if (done && timeline) TopAppBar(
            title = { Text(tr(R.string.timeline), maxLines = 1, style = MaterialTheme.typography.titleMedium) },
            navigationIcon = { ActionIcon(R.drawable.ic_back, tr(R.string.back)) { timeline = false } },
            actions = {
                IconButton({
                    val before = undo.last()
                    undo = undo.dropLast(1)
                    onUpdate { it.copy(bubbles = before) }
                }, enabled = undo.isNotEmpty()) { Icon(painterResource(R.drawable.ic_undo), tr(R.string.undo)) }
                TextButton({ timeline = false }) { Text(tr(R.string.done)) }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
        ) else TopAppBar(
            title = {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .combinedClickable(onLongClickLabel = tr(R.string.more), onLongClick = { nameMenu = true }) { nameMenu = true },
                ) {
                    DropdownMenu(nameMenu, { nameMenu = false }) {
                        DropdownMenuItem({ Text(tr(R.string.change_name)) }, { nameMenu = false; renaming = true })
                        DropdownMenuItem({ Text(tr(R.string.desc_edit)) }, { nameMenu = false; describing = true })
                    }
                    Text(call.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    if (done) Text(
                        "${clock(call.durationMs)} · ${trn(R.plurals.n_messages, call.bubbles.size)}",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            navigationIcon = { ActionIcon(R.drawable.ic_back, tr(R.string.back), onClick = onBack) },
            actions = {
                if (done) ActionIcon(R.drawable.ic_time, tr(R.string.timeline)) { timeline = true }
                if (done) ActionIcon(R.drawable.ic_swap, tr(R.string.swap)) {
                    onUpdate { it.copy(me = 1 - it.me, sidesConfirmed = true) }
                }
                Box {
                    ActionIcon(R.drawable.ic_more, tr(R.string.more)) { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(tr(R.string.change_name)) }, { menu = false; renaming = true })
                        DropdownMenuItem({ Text(tr(R.string.desc_edit)) }, { menu = false; describing = true })
                        if (done) DropdownMenuItem({ Text(tr(R.string.share_text)) }, { menu = false; onShare() })
                        if (done && call.bubbles.isNotEmpty()) DropdownMenuItem({ Text(tr(R.string.export_pdf)) }, { menu = false; onPdf() })
                        if (done && onSummarize != null && call.bubbles.isNotEmpty())
                            DropdownMenuItem({ Text(tr(R.string.summarize_again)) }, { menu = false; onSummarize() })
                        if (call.status != Status.PENDING)
                            DropdownMenuItem({ Text(tr(R.string.transcribe_again)) }, { menu = false; retrying = true })
                        DropdownMenuItem({ Text(tr(R.string.delete)) }, { menu = false; deleting = true })
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
        )
        when (call.status) {
            Status.DONE -> Conversation(call, audio, settings, onUpdate, onSettings, onCopy, bubbleMenu != null, { bubbleMenu = it }, timeline, { timeline = false }) { change ->
                undo = undo + listOf(call.bubbles)
                onUpdate(change)
            }
            Status.PENDING -> if (!modelsReady) Notice(
                tr(R.string.no_models), tr(R.string.no_models_text),
            ) { Button(onModels) { Text(tr(R.string.see_models)) } } else Notice(stageLabel(progress), tr(R.string.background)) {
                if (progress != null) LinearProgressIndicator(
                    { TranscribeService.overall(progress) }, Modifier.widthIn(max = 240.dp),
                    trackColor = MaterialTheme.colorScheme.primaryContainer, drawStopIndicator = {},
                )
            }
            Status.FAILED -> Notice(tr(R.string.failed), call.error.orEmpty()) {
                Button({ retrying = true }) { Text(tr(R.string.retry)) }
            }
        }
    }
    bubbleMenu?.let { BubbleMenuOverlay(it) { bubbleMenu = null } }
    }
    if (describing) DescriptionDialog(call.summary.orEmpty(), { describing = false }) { t ->
        onUpdate { it.copy(summary = t, summaryEdited = true, summaryTries = 0) }
    }
    if (renaming) RenameDialog(call.title, { renaming = false }) { t -> onUpdate { it.copy(title = t) } }
    if (deleting) DeleteDialog(listOf(call.title), { deleting = false }, onDelete)
    if (retrying) LanguageDialog(
        tr(R.string.lang_which), call.lang, { retrying = false },
        tr(R.string.lang_warning).takeIf { call.bubbles.any { it.edited } }, onRetry,
    )
}

@Composable
private fun Notice(title: String, text: String, extra: @Composable () -> Unit) = Column(
    Modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
    Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    extra()
}

@Composable
private fun Conversation(
    call: Call, audio: File, settings: Settings, onUpdate: ((Call) -> Call) -> Unit,
    onSettings: ((Settings) -> Settings) -> Unit, onCopy: (String) -> Unit,
    menuOpen: Boolean, onMenu: (BubbleMenu) -> Unit,
    timeline: Boolean, onTimelineClose: () -> Unit, onTimelineChange: ((Call) -> Call) -> Unit,
) {
    val context = LocalContext.current
    val player = remember(call.id) { CallPlayer(context.applicationContext, audio, call.durationMs) }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player.playing) { while (player.playing) withFrameNanos { player.tick() } }
    val view = LocalView.current
    DisposableEffect(player.playing) {
        view.keepScreenOn = player.playing
        onDispose { view.keepScreenOn = false }
    }

    val list = rememberLazyListState()
    // El chat sigue al audio hasta que el usuario lo mueve con el dedo.
    var follow by remember { mutableStateOf(true) }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    if (dragged) follow = false
    val bubbles by rememberUpdatedState(call.bubbles)
    val now by remember { derivedStateOf { player.positionMs / 1000.0 } }
    val active by remember { derivedStateOf { activeBubble(bubbles, now) } }
    val word by remember { derivedStateOf { bubbles.getOrNull(active)?.let { activeWord(it, now) } ?: -1 } }

    // Mensaje que se está corrigiendo. Mientras tanto el chat no se mueve, aunque suene el audio.
    var editing by remember { mutableIntStateOf(-1) }
    var draft by remember { mutableStateOf(TextFieldValue()) }
    // Cuándo empieza y acaba, si se está ajustando, y si se ven los mandos para hacerlo.
    var span by remember { mutableStateOf(Span(0.0, 0.0)) }
    var timing by remember { mutableStateOf(false) }
    // Mensaje nuevo que se está escribiendo: va delante de la burbuja [index] y empieza en [at] segundos.
    var adding by remember { mutableStateOf<NewMessage?>(null) }
    var removing by remember { mutableIntStateOf(-1) }
    // Mensaje que se está dividiendo, y cómo queda.
    var splitting by remember { mutableIntStateOf(-1) }
    var pieces by remember { mutableStateOf(emptyList<Piece>()) }
    fun split(i: Int) {
        adding = null
        editing = -1
        splitting = i
        pieces = listOf(Piece(0, bubbles[i].speaker))
    }
    val focus = LocalFocusManager.current
    fun adjustTime() {
        timing = true
        focus.clearFocus() // sin teclado caben los mandos
        // Que «aquí» no quede en la otra punta de la llamada.
        if (now < span.start - 5 || now > span.end + 5) player.seek((span.start * 1000).toLong())
    }
    fun edit(i: Int, time: Boolean = false) {
        player.pause()
        span = bubbles[i].span
        timing = false
        if (time) adjustTime()
        adding = null
        splitting = -1
        editing = i
        draft = bubbles[i].text.let { TextFieldValue(it, TextRange(it.length)) }
    }
    fun add(at: Double, speaker: Int) {
        editing = -1
        splitting = -1
        adding = NewMessage(bubbles.indexOfLast { it.start <= at } + 1, at, speaker)
        draft = TextFieldValue()
    }
    val writing = editing >= 0 || adding != null || splitting >= 0
    BackHandler(writing) { editing = -1; adding = null; splitting = -1 }
    // Se coloca arriba lo que se escribe, y otra vez cuando el teclado acaba de abrirse y deja menos sitio.
    val target = adding?.index ?: maxOf(editing, splitting)
    val height by remember { derivedStateOf { list.layoutInfo.viewportSize.height } }
    LaunchedEffect(target, height) {
        if (target < 0) return@LaunchedEffect
        delay(150)
        list.animateScrollToItem(target, -24)
    }

    LaunchedEffect(list, follow, writing, menuOpen) {
        if (follow && !writing && !menuOpen) snapshotFlow { active to word }.collectLatest { (b, w) ->
            if (b >= 0) list.follow(b, w.toFloat() / bubbles[b].words.size)
        }
    }

    val times = remember(call.id) { TimelineState() }
    val sound = rememberSound(call, audio, timeline)
    LaunchedEffect(timeline) {
        if (timeline) {
            // Se entra por donde se estaba leyendo, y se vuelve al mismo sitio.
            editing = -1; adding = null; splitting = -1
            times.open(if (follow) now else bubbles.getOrNull(list.firstVisibleItemIndex)?.start ?: 0.0)
        } else if (times.opened) {
            follow = false
            list.scrollToItem(bubbles.indexOfFirst { it.end >= times.top }.coerceAtLeast(0))
            times.opened = false
        }
    }
    BackHandler(timeline, onTimelineClose)

    fun seek(ms: Long) {
        follow = true
        times.follow = true
        player.seek(ms)
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (writing || timeline) Unit // todo el sitio para el texto
            else if (call.voices == 1) Hint(tr(R.string.one_voice))
            else if (!call.sidesConfirmed && call.bubbles.isNotEmpty()) SidesQuestion(onUpdate)
            else if (!settings.marksExplained && call.bubbles.any { b -> b.words.any { it.doubtful || it.unheard } })
                Hint(tr(R.string.marks)) {
                    TextButton({ onSettings { it.copy(marksExplained = true) } }) { Text(tr(R.string.got_it)) }
                }
            Box(Modifier.weight(1f)) {
                if (timeline) Timeline(call, times, player, sound, onTimelineChange)
                else if (call.bubbles.isEmpty() && adding == null) Notice(tr(R.string.nobody), tr(R.string.nobody_text)) {}
                else LazyColumn(
                    Modifier.fillMaxSize(), list,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                ) {
                    fun messages(from: Int, to: Int) = items(to - from, key = { from + it }) { k ->
                        val i = from + k
                        val b = call.bubbles[i]
                        if (i == splitting) SplitItem(
                            b, call.me, pieces, if (i == active) word else -1, { pieces = it },
                        ) { save ->
                            val p = pieces
                            if (save) onUpdate { it.withSplit(i, p) }
                            splitting = -1
                        } else BubbleItem(
                            b, mine = b.speaker == call.me,
                            firstOfTurn = i == 0 || call.bubbles[i - 1].speaker != b.speaker,
                            activeWord = if (i == active) word else -1,
                            draft = draft.takeIf { i == editing }, onDraft = { draft = it },
                            times = {
                                TimeEditor(
                                    span, call.durationMs / 1000.0, now, timing, if (b.speaker == call.me) LocalChatColors.current.onMine else LocalChatColors.current.onTheirs,
                                    ::adjustTime, { span = it },
                                ) { player.playSpan((span.start * 1000).toLong(), (span.end * 1000).toLong()) }
                            },
                            keyboard = !timing, onTime = { edit(i, true) }, onMenu = onMenu,
                            onEdit = { edit(i) }, onSplit = { split(i) }.takeIf { b.words.size > 1 }, onAdd = { add(b.end.coerceAtLeast(b.start), 1 - b.speaker) }, onRemove = { removing = i },
                            onEdited = { save ->
                                val text = draft.text
                                val to = span
                                if (save) onUpdate { it.withEdit(i, text, to) }
                                editing = -1
                            },
                            onSeek = { s -> seek((s * 1000).toLong()); player.play() },
                            onMove = {
                                onUpdate { c ->
                                    c.copy(bubbles = c.bubbles.mapIndexed { k, x -> if (k == i) x.copy(speaker = 1 - x.speaker) else x })
                                }
                            },
                            onCopy = { onCopy(b.text) },
                        )
                    }
                    val new = adding
                    messages(0, new?.index ?: call.bubbles.size)
                    if (new != null) {
                        item(key = "nuevo") {
                            NewBubble(new.speaker == call.me, draft, { draft = it }, { adding = new.copy(speaker = 1 - new.speaker) }) { save ->
                                val text = draft.text
                                if (save) onUpdate { it.withMessage(new.at, new.speaker, text) }
                                adding = null
                            }
                        }
                        messages(new.index, call.bubbles.size)
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    !follow && !writing && !timeline, Modifier.align(Alignment.BottomCenter).padding(12.dp), fadeIn(), fadeOut(),
                ) {
                    Surface(
                        { follow = true }, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 4.dp,
                    ) {
                        Row(Modifier.padding(start = 10.dp, end = 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(painterResource(R.drawable.ic_down), null, Modifier.size(20.dp))
                            Text(tr(R.string.follow), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            PlayerBar(
                call, player, onSeek = ::seek, onPlay = { follow = true; times.follow = true; player.toggle() },
                onAdd = {
                    val speaker = bubbles.getOrNull(active)?.let { 1 - it.speaker } ?: call.me
                    if (timeline) times.create(call, speaker, now, onTimelineChange) else add(now, speaker)
                },
            )
        }
    }
    if (removing >= 0) AlertDialog(
        onDismissRequest = { removing = -1 },
        title = { Text(tr(R.string.msg_delete_ask)) },
        text = { Text(tr(R.string.msg_delete_text)) },
        confirmButton = {
            TextButton({
                val i = removing
                onUpdate { c -> c.copy(bubbles = c.bubbles.filterIndexed { k, _ -> k != i }) }
                removing = -1
            }) { Text(tr(R.string.delete)) }
        },
        dismissButton = { TextButton({ removing = -1 }) { Text(tr(R.string.cancel)) } },
    )
}

private data class NewMessage(val index: Int, val at: Double, val speaker: Int)

/** Burbuja en blanco para escribir lo que el modelo no ha sacado. */
@Composable
private fun NewBubble(
    mine: Boolean, draft: TextFieldValue, onDraft: (TextFieldValue) -> Unit, onSwitch: () -> Unit, onDone: (Boolean) -> Unit,
) {
    val colors = LocalChatColors.current
    val fg = if (mine) colors.onMine else colors.onTheirs
    Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(
            Modifier.padding(start = if (mine) 56.dp else 0.dp, end = if (mine) 0.dp else 56.dp).widthIn(max = 480.dp)
                .clip(RoundedCornerShape(18.dp)).background(if (mine) colors.mine else colors.theirs)
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp),
        ) {
            Row(Modifier.selectableGroup(), Arrangement.spacedBy(8.dp)) {
                for ((label, on) in listOf(tr(R.string.other) to !mine, tr(R.string.you) to mine)) Text(
                    label,
                    Modifier.clip(RoundedCornerShape(50))
                        .selectable(on, role = Role.RadioButton) { if (!on) onSwitch() }
                        .background(if (on) fg.copy(alpha = 0.18f) else Color.Transparent)
                        .border(1.dp, fg.copy(alpha = if (on) 0f else 0.4f), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    color = fg, style = MaterialTheme.typography.labelLarge,
                )
            }
            Editor(draft, fg, onDraft, onDone, tr(R.string.msg_write), Modifier.padding(top = 10.dp))
        }
    }
}

/** Lleva la palabra que suena a algo más de un tercio de la pantalla, con un desplazamiento suave. */
private suspend fun LazyListState.follow(index: Int, fraction: Float) {
    val view = layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset
    val target = view * 0.4f
    val item = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
    if (item == null) {
        animateScrollToItem(index, -target.toInt())
        return
    }
    val delta = item.offset + item.size * fraction - target
    if (abs(delta) > 4) animateScrollBy(delta, tween(450))
}

@Composable
private fun Hint(text: String, actions: @Composable () -> Unit = {}) = Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
        actions()
    }
}

@Composable
private fun SidesQuestion(onUpdate: ((Call) -> Call) -> Unit) = Hint(tr(R.string.sides)) {
    TextButton({ onUpdate { it.copy(me = 1 - it.me, sidesConfirmed = true) } }) { Text(tr(R.string.sides_no)) }
    TextButton({ onUpdate { it.copy(sidesConfirmed = true) } }) { Text(tr(R.string.yes)) }
}

@Composable
private fun BubbleItem(
    b: Bubble, mine: Boolean, firstOfTurn: Boolean, activeWord: Int,
    draft: TextFieldValue?, onDraft: (TextFieldValue) -> Unit, onEdit: () -> Unit, onEdited: (Boolean) -> Unit,
    times: @Composable () -> Unit, keyboard: Boolean, onTime: () -> Unit, onMenu: (BubbleMenu) -> Unit,
    onSplit: (() -> Unit)?, onAdd: () -> Unit, onRemove: () -> Unit,
    onSeek: (Double) -> Unit, onMove: () -> Unit, onCopy: () -> Unit,
) {
    val colors = LocalChatColors.current
    val fg = if (mine) colors.onMine else colors.onTheirs
    val haptic = LocalHapticFeedback.current
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val openMenu by rememberUpdatedState {
        place?.takeIf { it.isAttached }?.let {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onMenu(
                BubbleMenu(
                    it.boundsInRoot(), mine, firstOfTurn,
                    above = listOfNotNull(
                        BubbleAction(R.drawable.ic_edit, tr(R.string.act_edit), tr(R.string.msg_edit), run = onEdit),
                        onSplit?.let { f -> BubbleAction(R.drawable.ic_split, tr(R.string.act_split), tr(R.string.msg_split), run = f) },
                        BubbleAction(R.drawable.ic_copy, tr(R.string.act_copy), tr(R.string.msg_copy), run = onCopy),
                    ),
                    side = BubbleAction(R.drawable.ic_swap, tr(R.string.act_move), tr(R.string.msg_move), run = onMove),
                    below = listOf(
                        BubbleAction(R.drawable.ic_add_message, tr(R.string.act_add), tr(R.string.msg_add), run = onAdd),
                        BubbleAction(R.drawable.ic_delete, tr(R.string.delete), tr(R.string.msg_delete), danger = true, run = onRemove),
                    ),
                )
            )
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val starts = remember(b) { b.words.runningFold(0) { at, w -> at + w.text.length + 1 } }
    val text = buildAnnotatedString {
        append(b.text)
        b.words.forEachIndexed { k, w ->
            if (w.unheard) addStyle(SpanStyle(color = fg.copy(alpha = 0.72f), fontStyle = FontStyle.Italic), starts[k], starts[k] + w.text.length)
        }
        if (activeWord >= 0) addStyle(
            SpanStyle(background = colors.word, color = colors.onWord),
            starts[activeWord], starts[activeWord] + b.words[activeWord].text.length,
        )
    }
    val seek by rememberUpdatedState(onSeek)
    val big = 18.dp
    val tail = if (firstOfTurn) 4.dp else big
    Box(
        Modifier.fillMaxWidth().padding(top = if (firstOfTurn) 10.dp else 3.dp),
        contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Column(
            (if (draft != null) 16.dp else 56.dp).let { Modifier.padding(start = if (mine) it else 0.dp, end = if (mine) 0.dp else it) }
                .widthIn(max = 480.dp)
                .onPlaced { place = it }
                .clip(RoundedCornerShape(if (mine) big else tail, if (mine) tail else big, big, big))
                .background(if (mine) colors.mine else colors.theirs)
                .then(if (draft != null) Modifier else Modifier.semantics(mergeDescendants = true) {
                    contentDescription = tr(if (mine) R.string.you else R.string.other) + ": " + b.text
                    onClick(tr(R.string.listen_here)) { onSeek(b.start); true }
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(tr(R.string.msg_edit)) { onEdit(); true },
                        CustomAccessibilityAction(tr(R.string.time_adjust)) { onTime(); true },
                        onSplit?.let { CustomAccessibilityAction(tr(R.string.msg_split)) { it(); true } },
                        CustomAccessibilityAction(tr(R.string.msg_add)) { onAdd(); true },
                        CustomAccessibilityAction(tr(R.string.msg_delete)) { onRemove(); true },
                        CustomAccessibilityAction(tr(R.string.msg_move)) { onMove(); true },
                        CustomAccessibilityAction(tr(R.string.msg_copy)) { onCopy(); true },
                    )
                }.pointerInput(Unit) { detectTapGestures(onLongPress = { openMenu() }) })
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = if (draft != null) 6.dp else 2.dp),
        ) {
            if (draft != null) {
                times()
                Editor(draft, fg, onDraft, onEdited, keyboard = keyboard)
                return@Column
            }
            Text(
                text,
                Modifier.drawBehind { layout?.let { l -> b.words.forEachIndexed { k, w -> if (w.doubtful) dots(l, starts[k], w.text.length, fg) } } }.pointerInput(b) {
                    detectTapGestures(
                        onLongPress = { openMenu() },
                        onTap = { at ->
                            val c = layout?.getOffsetForPosition(at) ?: 0
                            val k = starts.indexOfLast { it <= c }.coerceIn(0, b.words.size - 1)
                            seek(b.words[k].start)
                        },
                    )
                },
                color = fg, fontSize = 16.sp, lineHeight = 22.sp, onTextLayout = { layout = it },
            )
            Text(
                clock((b.start * 1000).toLong()),
                // Tocar la hora es la forma corta de ajustarla.
                Modifier.align(Alignment.End).clip(RoundedCornerShape(8.dp))
                    .combinedClickable(onClickLabel = tr(R.string.time_adjust), onLongClick = { openMenu() }, onClick = onTime)
                    .padding(start = 12.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                color = fg.copy(alpha = 0.72f), style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

/** El tramo de audio del mensaje que se corrige. Plegado solo lo dice; desplegado, lo ajusta por décimas o con el reproductor. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimeEditor(
    span: Span, duration: Double, now: Double, open: Boolean, fg: Color,
    onOpen: () -> Unit, onSpan: (Span) -> Unit, onListen: () -> Unit,
) = Column(Modifier.padding(bottom = 8.dp)) {
    if (!open) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).clickable(onClickLabel = tr(R.string.time_adjust), role = Role.Button, onClick = onOpen)
                .border(1.dp, fg.copy(alpha = 0.4f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 8.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_time), null, Modifier.size(16.dp), tint = fg)
            Text("${clockTenths(span.start)} – ${clockTenths(span.end)}", color = fg, style = MaterialTheme.typography.labelLarge)
        }
        return@Column
    }
    fun tenth(t: Double, d: Int) = (Math.round(t * 10) + d) / 10.0
    // Paso a paso, un borde se para al llegar al otro; «aquí», en cambio, puede llevarse el mensaje entero.
    TimeRow(tr(R.string.time_start), span.start, fg) { onSpan(span.startingAt(minOf(tenth(span.start, it), span.end - Span.MIN), duration)) }
    TimeRow(tr(R.string.time_end), span.end, fg) { onSpan(span.endingAt(maxOf(tenth(span.end, it), span.start + Span.MIN), duration)) }
    Text(
        tr(R.string.time_here_help, clockTenths(now)), Modifier.padding(top = 4.dp, bottom = 6.dp),
        color = fg.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((label, run) in listOf<Pair<Int, () -> Unit>>(
            R.string.time_start_here to { onSpan(span.startingAt(now, duration)) },
            R.string.time_end_here to { onSpan(span.endingAt(now, duration)) },
            R.string.time_listen to onListen,
        )) Text(
            tr(label),
            Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = run)
                .border(1.dp, fg.copy(alpha = 0.4f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 9.dp),
            color = fg, style = MaterialTheme.typography.labelLarge,
        )
    }
}

@Composable
private fun TimeRow(label: String, value: Double, fg: Color, onStep: (Int) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f), color = fg, style = MaterialTheme.typography.bodyLarge)
    Step("−", tr(R.string.time_less, label), fg) { onStep(-1) }
    Text(
        clockTenths(value), Modifier.widthIn(min = 72.dp), color = fg, textAlign = TextAlign.Center,
        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
    )
    Step("+", tr(R.string.time_more, label), fg) { onStep(1) }
}

/** Una décima por toque; si se deja pulsado, sigue. */
@Composable
private fun Step(sign: String, description: String, fg: Color, onStep: () -> Unit) {
    val step by rememberUpdatedState(onStep)
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    var repeated by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (!pressed) return@LaunchedEffect
        repeated = false
        delay(450)
        repeated = true
        while (true) {
            step()
            delay(70)
        }
    }
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(50))
            .clickable(touches, LocalIndication.current, role = Role.Button) { if (!repeated) step(); repeated = false }
            .semantics { contentDescription = description },
        Alignment.Center,
    ) { Text(sign, color = fg, fontSize = 24.sp) }
}

/** El mensaje mientras se divide: cada trozo ya en el lado y con el color de quien lo dice. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SplitItem(
    b: Bubble, me: Int, pieces: List<Piece>, activeWord: Int, onPieces: (List<Piece>) -> Unit, onDone: (Boolean) -> Unit,
) = Surface(
    Modifier.fillMaxWidth().padding(vertical = 10.dp), shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp,
) {
    Column(Modifier.padding(12.dp), Arrangement.spacedBy(6.dp)) {
        Text(tr(R.string.split_help), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val colors = LocalChatColors.current
        pieces.forEachIndexed { k, p ->
            val mine = p.speaker == me
            val fg = if (mine) colors.onMine else colors.onTheirs
            val who = tr(if (mine) R.string.you else R.string.other)
            Box(Modifier.fillMaxWidth(), if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                Column(
                    Modifier.padding(start = if (mine) 32.dp else 0.dp, end = if (mine) 0.dp else 32.dp).widthIn(max = 480.dp)
                        .clip(RoundedCornerShape(14.dp)).background(if (mine) colors.mine else colors.theirs)
                        .border(1.dp, fg.copy(alpha = 0.2f), RoundedCornerShape(14.dp)).padding(8.dp),
                ) {
                    Row(
                        Modifier.clip(RoundedCornerShape(50))
                            .clickable(onClickLabel = tr(R.string.msg_move), role = Role.Button) {
                                onPieces(pieces.mapIndexed { n, x -> if (n == k) x.copy(speaker = 1 - x.speaker) else x })
                            }
                            .border(1.dp, fg.copy(alpha = 0.4f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 8.dp),
                        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
                    ) {
                        Text(who, color = fg, style = MaterialTheme.typography.labelLarge)
                        Icon(painterResource(R.drawable.ic_swap), null, Modifier.size(16.dp), tint = fg)
                    }
                    FlowRow {
                        for (n in p.from until (pieces.getOrNull(k + 1)?.from ?: b.words.size)) {
                            val on = n == activeWord
                            Text(
                                b.words[n].text,
                                Modifier.clip(RoundedCornerShape(6.dp))
                                    .clickable(
                                        n > 0, tr(if (n == p.from) R.string.split_join else R.string.split_here), Role.Button,
                                    ) { onPieces(pieces.toggled(n)) }
                                    .padding(vertical = 5.dp)
                                    .background(if (on) colors.word else Color.Transparent, RoundedCornerShape(4.dp))
                                    .padding(horizontal = 3.dp, vertical = 3.dp),
                                color = if (on) colors.onWord else fg, fontSize = 16.sp, lineHeight = 22.sp,
                            )
                        }
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.End)) {
            TextButton({ onDone(false) }) { Text(tr(R.string.cancel)) }
            TextButton({ onDone(true) }, enabled = pieces != listOf(Piece(0, b.speaker))) { Text(tr(R.string.save)) }
        }
    }
}

/** Línea de puntos bajo una palabra dudosa. */
private fun DrawScope.dots(l: TextLayoutResult, start: Int, length: Int, color: Color) {
    if (start + length > l.layoutInput.text.length) return // aún es el texto anterior
    val line = l.getLineForOffset(start)
    val last = (start + length - 1).coerceAtMost(l.getLineEnd(line) - 1)
    val y = l.getLineBaseline(line) + 4.dp.toPx()
    val dot = 2.dp.toPx()
    drawLine(
        color, Offset(l.getBoundingBox(start).left + dot / 2, y), Offset(l.getBoundingBox(last).right, y), dot, StrokeCap.Round,
        PathEffect.dashPathEffect(floatArrayOf(0.01f, dot * 2)),
    )
}

/** El texto del mensaje, para corregirlo sin salir del chat y oyendo el audio con el reproductor de abajo. */
@Composable
private fun Editor(
    draft: TextFieldValue, fg: Color, onDraft: (TextFieldValue) -> Unit, onEdited: (Boolean) -> Unit,
    hint: String = "", modifier: Modifier = Modifier, keyboard: Boolean = true,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (keyboard) focus.requestFocus() }
    Column(modifier) {
        BasicTextField(
            draft, onDraft, Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = tr(R.string.msg_text) },
            textStyle = TextStyle(color = fg, fontSize = 16.sp, lineHeight = 22.sp), cursorBrush = SolidColor(fg),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
            decorationBox = { field ->
                if (draft.text.isEmpty()) Text(hint, color = fg.copy(alpha = 0.72f), fontSize = 16.sp, lineHeight = 22.sp)
                field()
            },
        )
        Row(Modifier.align(Alignment.End)) {
            val style = ButtonDefaults.textButtonColors(contentColor = fg, disabledContentColor = fg.copy(alpha = 0.5f))
            TextButton({ onEdited(false) }, colors = style) { Text(tr(R.string.cancel)) }
            TextButton({ onEdited(true) }, enabled = draft.text.isNotBlank(), colors = style) { Text(tr(R.string.save)) }
        }
    }
}

@Composable
private fun PlayerBar(call: Call, player: CallPlayer, onSeek: (Long) -> Unit, onPlay: () -> Unit, onAdd: () -> Unit) =
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
            if (player.failed) Text(
                tr(R.string.no_play), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
            Waveform(call, player.positionMs, onSeek)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                val style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                Text(clock(player.positionMs), style = style)
                Text(clock(call.durationMs), style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.fillMaxWidth()) {
                ActionIcon(R.drawable.ic_add_message, tr(R.string.add_now), Modifier.align(Alignment.CenterStart), onAdd)
                Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                    Skip(R.drawable.ic_rewind, tr(R.string.rewind)) { onSeek(player.positionMs - 5000) }
                    FilledIconButton(onPlay, Modifier.size(56.dp)) {
                        Icon(
                            painterResource(if (player.playing) R.drawable.ic_pause else R.drawable.ic_play),
                            if (player.playing) tr(R.string.pause) else tr(R.string.play), Modifier.size(30.dp),
                        )
                    }
                    Skip(R.drawable.ic_forward, tr(R.string.forward)) { onSeek(player.positionMs + 5000) }
                }
                TextButton(player::nextSpeed, Modifier.align(Alignment.CenterEnd).semantics { contentDescription = tr(R.string.speed, player.speed.toString()) }) {
                    Text("${java.text.NumberFormat.getInstance().format(player.speed)}×")
                }
            }
        }
    }

@Composable
private fun Skip(icon: Int, label: String, onClick: () -> Unit) = IconButton(onClick, Modifier.size(52.dp)) {
    Box(contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), label, Modifier.size(34.dp))
        Text("5", Modifier.padding(top = 3.dp), fontSize = 10.sp)
    }
}

/** Onda de la llamada: el color dice quién habla. Se toca o se arrastra para saltar. */
@Composable
private fun Waveform(call: Call, positionMs: Long, onSeek: (Long) -> Unit) {
    val colors = LocalChatColors.current
    val silent = MaterialTheme.colorScheme.onSurfaceVariant
    val duration = call.durationMs.coerceAtLeast(1)
    val seek by rememberUpdatedState(onSeek)
    Canvas(
        Modifier.fillMaxWidth().height(44.dp)
            .semantics {
                contentDescription = tr(R.string.position)
                progressBarRangeInfo = ProgressBarRangeInfo(positionMs.toFloat(), 0f..duration.toFloat())
                setProgress { seek(it.toLong()); true }
            }
            .pointerInput(duration) { detectTapGestures { seek((it.x / size.width * duration).toLong()) } }
            .pointerInput(duration) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    seek((change.position.x / size.width * duration).toLong())
                }
            },
    ) {
        val step = 5.dp.toPx()
        val bar = 3.dp.toPx()
        val n = (size.width / step).toInt().coerceAtLeast(1)
        val x0 = positionMs.toFloat() / duration * size.width
        var b = 0
        for (i in 0 until n) {
            val from = i * call.peaks.size / n
            val to = ((i + 1) * call.peaks.size / n).coerceIn(from, call.peaks.size)
            val peak = if (from < to) call.peaks.subList(from, to).max() else call.peaks.getOrElse(from) { 0 }
            val t = (i + 0.5) / n * duration / 1000
            while (b < call.bubbles.size && call.bubbles[b].end + 0.3 < t) b++
            val who = call.bubbles.getOrNull(b)?.takeIf { it.start - 0.3 <= t }?.speaker
            val color = when (who) { null -> silent; call.me -> colors.myWave; else -> colors.theirWave }
            val h = (size.height * peak / 100f).coerceAtLeast(bar)
            val x = i * step
            drawRoundRect(
                color.copy(alpha = if (x <= x0) 1f else 0.35f), Offset(x, (size.height - h) / 2), Size(bar, h), CornerRadius(bar / 2),
            )
        }
        drawRoundRect(silent, Offset(x0 - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height), CornerRadius(1.dp.toPx()))
    }
}
