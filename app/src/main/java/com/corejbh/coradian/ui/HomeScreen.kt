package com.corejbh.coradian.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.data.Note
import com.corejbh.coradian.ui.components.Glyph
import com.corejbh.coradian.ui.components.GlyphIcon
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.MetaStyle
import com.corejbh.coradian.ui.theme.Mono
import kotlinx.coroutines.delay

/**
 * The home screen: an empty black field with the hypercube in the middle, a slim
 * input pill at the bottom, and a drawer one tap away.
 *
 * With AI on, the screen is the assistant — the cube turns while a model is
 * working, answers stream in above the pill, and a tool call appears as one
 * quiet line rather than a panel. With AI off, the same screen becomes the note
 * list: no prompt, no cube, just the vault.
 */
@Composable
fun HomeScreen(
    state: CoradianUiState,
    onOpenDrawer: () -> Unit,
    onNewNote: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNote: (Note) -> Unit,
    onSend: (String) -> Unit,
    onAttach: () -> Unit,
    onVoice: () -> Unit,
    onStop: () -> Unit,
    onNewChat: () -> Unit,
    onToggleFast: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onTidy: () -> Unit,
    typeWelcome: Boolean = false,
    onWelcomeTyped: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val strings = state.strings
    var input by remember { mutableStateOf("") }

    Column(modifier.fillMaxSize().imePadding()) {
        HomeTopBar(
            strings = strings,
            fast = state.fastMode,
            showFast = state.aiEnabled,
            onOpenDrawer = onOpenDrawer,
            onNewNote = onNewNote,
            onNewChat = onNewChat,
            onToggleFast = onToggleFast,
            onImport = onImport,
            onExport = onExport,
            tidyCount = state.tidy.items.size,
            onTidy = onTidy,
            onOpenSettings = onOpenSettings,
            onRefreshChat = if (state.chat.isNotEmpty()) onNewChat else null,
            refreshLabel = strings.refresh
        )

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!state.aiEnabled) {
                NotesView(state = state, onOpenNote = onOpenNote, onNewNote = onNewNote)
            } else if (state.chat.isEmpty()) {
                Hero(state, typeWelcome = typeWelcome, onWelcomeTyped = onWelcomeTyped)
            } else {
                ChatList(state = state, onOpenPath = { path -> state.notes.firstOrNull { it.path == path }?.let(onOpenNote) })
            }
        }

        if (state.aiEnabled) {
            InputPill(
                state = state,
                value = input,
                onValueChange = { input = it },
                onSend = {
                    if (input.isNotBlank()) {
                        onSend(input)
                        input = ""
                    }
                },
                onAttach = onAttach,
                onVoice = onVoice,
                onStop = onStop
            )
        } else {
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun MenuItem(label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, style = TextStyle(fontFamily = Mono, fontSize = 12.sp), color = Ink.Muted) },
        onClick = onClick
    )
}

@Composable
private fun HomeTopBar(
    strings: Strings,
    fast: Boolean,
    showFast: Boolean,
    onOpenDrawer: () -> Unit,
    onNewNote: () -> Unit,
    onNewChat: () -> Unit,
    onToggleFast: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    tidyCount: Int,
    onTidy: () -> Unit,
    onOpenSettings: () -> Unit,
    onRefreshChat: (() -> Unit)? = null,
    refreshLabel: String = ""
) {
    // The menu is anchored to the glyph that opens it. It used to be a sibling of
    // this row, inside a Box at the start of the screen's Column, so a tap on `⋮`
    // unfolded it under the sidebar button on the far left instead of under the
    // button the finger had just touched.
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // A 48 dp target around a 24 dp mark, pulled 12 dp left so the mark
        // stays exactly where the design puts it. v1.1.5 clicked on the glyph
        // itself — 24 dp, half the minimum a thumb can find — and a 24 dp drag
        // strip that could not be seen sat on top of two thirds of it.
        Box(
            Modifier
                .offset(x = (-12).dp)
                .size(48.dp)
                .clickable(onClick = onOpenDrawer),
            contentAlignment = Alignment.Center
        ) {
            GlyphIcon(Glyph.SIDEBAR, "Open vault", tint = Ink.Cyan)
        }
        // Fast is a mode of the chat, so it lives in the chat's own bar and
        // not in a settings page: one tap from the question it shortens.
        if (showFast) {
            FastToggle(
                label = strings.fastMode,
                description = if (fast) strings.fastOn else strings.fastOff,
                on = fast,
                onToggle = onToggleFast
            )
        }
        Spacer(Modifier.weight(1f))
        // A conversation can be wiped from here as well as from the menu: one
        // tap back to the blank mark and the welcome line.
        if (onRefreshChat != null) {
            GlyphIcon(Glyph.REFRESH, refreshLabel, tint = Ink.Muted, onClick = onRefreshChat)
            Spacer(Modifier.width(18.dp))
        }
        GlyphIcon(Glyph.PLUS, "New note", tint = Ink.Muted, onClick = onNewNote)
        Spacer(Modifier.width(20.dp))
        Box {
            GlyphIcon(Glyph.DOTS, "Menu", tint = Ink.Muted, onClick = { menuOpen = true })
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                MenuItem(strings.newChat) { menuOpen = false; onNewChat() }
                MenuItem(if (tidyCount > 0) "${strings.tidy} · $tidyCount" else strings.tidy) { menuOpen = false; onTidy() }
                MenuItem(strings.importVault) { menuOpen = false; onImport() }
                MenuItem(strings.exportVault) { menuOpen = false; onExport() }
                MenuItem(strings.settings) { menuOpen = false; onOpenSettings() }
            }
        }
        Spacer(Modifier.width(4.dp))
    }
}

/**
 * The chat's `Fast` switch: a 26 dp capsule beside the sidebar mark.
 *
 * Not the settings screen's switch and not a full-width pill — it is a mode of
 * the next answer, so it is the bolt, the word, and a hairline that goes cyan
 * when the mode is on. Off, it is the dimmest thing in the bar; on, it is the
 * one piece of cyan the user just touched.
 */
@Composable
private fun FastToggle(label: String, description: String, on: Boolean, onToggle: () -> Unit) {
    // The capsule is 26 dp tall so it reads as a label rather than a button, but
    // the thing a thumb taps is the full height of the bar — v1.1.5 learned that
    // a 24 dp mark is half the target a thumb can find.
    Box(
        Modifier
            .height(48.dp)
            .clickable(onClickLabel = description, onClick = onToggle)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Row(
            Modifier
                .height(26.dp)
                .background(
                    if (on) Ink.Cyan.copy(alpha = 0.12f) else Color.Transparent,
                    RoundedCornerShape(13.dp)
                )
                .border(1.dp, if (on) Ink.BorderBright else Ink.Border, RoundedCornerShape(13.dp))
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlyphIcon(
                Glyph.BOLT,
                null,
                tint = if (on) Ink.Cyan else Ink.Dim,
                strokeWidth = 1.6f,
                iconSize = 11.dp
            )
            Spacer(Modifier.width(5.dp))
            Text(
                label,
                style = MetaStyle.copy(fontSize = 9.sp, letterSpacing = 0.8.sp),
                color = if (on) Ink.Cyan else Ink.Dim
            )
        }
    }
}

/** The cube, its glow, and one line of welcome text that types itself in. */
@Composable
private fun Hero(
    state: CoradianUiState,
    typeWelcome: Boolean,
    onWelcomeTyped: () -> Unit
) {
    val working = state.status != AiStatus.IDLE
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size(108.dp), contentAlignment = Alignment.Center) {
            Tesseract(Modifier.fillMaxSize(), working = working)
        }
        Spacer(Modifier.height(26.dp))
        // One line under the mark: the welcome, or what the model is doing. The
        // status used to be printed twice while a model was loading.
        if (working) {
            Text(
                statusLine(state),
                style = TextStyle(fontFamily = Mono, fontSize = 14.sp, letterSpacing = 0.3.sp),
                color = Ink.Cyan
            )
        } else {
            Typewriter(
                text = state.strings.welcome,
                type = typeWelcome,
                style = TextStyle(fontFamily = Mono, fontSize = 14.sp, letterSpacing = 0.3.sp),
                color = Ink.Cyan,
                onFinished = onWelcomeTyped
            )
        }
    }
}

/** What the model is doing, in the user's language. */
private fun statusLine(state: CoradianUiState): String = when (state.status) {
    AiStatus.LOADING -> state.strings.loadingModel
    AiStatus.THINKING -> state.strings.thinking
    AiStatus.STREAMING -> state.strings.streaming
    AiStatus.TOOL -> state.activeTool?.let { toolLabel(state, it) } ?: state.strings.thinking
    AiStatus.IDLE -> ""
}

/**
 * Types [text] one character at a time, fast enough to read as the screen
 * wiring itself up rather than an animation the user waits for — 28 ms a
 * character puts the whole welcome line on screen in about a quarter of a
 * second, just as the splash fades away.
 *
 * [type] is false once the line has been shown in this process, so coming back
 * from Settings or the drawer does not retype it.
 */
@Composable
private fun Typewriter(
    text: String,
    type: Boolean,
    style: TextStyle,
    color: Color,
    charMillis: Long = 28,
    startDelay: Long = 700,
    onFinished: () -> Unit = {}
) {
    var shown by remember(text, type) { mutableIntStateOf(if (type) 0 else text.length) }
    val finished = rememberUpdatedState(onFinished)
    LaunchedEffect(text, type) {
        if (!type) return@LaunchedEffect
        if (startDelay > 0) delay(startDelay)
        while (shown < text.length) {
            delay(charMillis)
            shown += 1
        }
        finished.value()
    }
    Text(text.substring(0, shown.coerceAtMost(text.length)), style = style, color = color)
}

@Composable
private fun ChatList(state: CoradianUiState, onOpenPath: (String) -> Unit) {
    val listState = rememberLazyListState()
    // Following the streaming answer is keyed to a coarse step, not to every
    // character: a scroll per token made the list re-measure ~30 times a second
    // while the model was writing, which is exactly when the mark above is meant
    // to be turning smoothly.
    val lastLengthStep = state.chat.lastOrNull()?.text?.length?.div(96)
    LaunchedEffect(state.chat.size, lastLengthStep) {
        if (state.chat.isNotEmpty()) listState.scrollToItem(state.chat.size - 1)
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(state.chat, key = { it.id }) { entry ->
            when (entry.role) {
                ChatRole.USER -> UserBubble(entry)
                ChatRole.ASSISTANT -> AssistantBlock(entry, state, onOpenPath)
                ChatRole.TOOL -> ToolLine(entry, state)
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
    }
}

@Composable
private fun UserBubble(entry: ChatEntry) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Text(
            entry.text.trim(),
            modifier = Modifier
                .background(Ink.PanelRaised, RoundedCornerShape(18.dp))
                .border(1.dp, Ink.Border, RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .widthIn(max = 300.dp),
            style = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
            color = Ink.Cyan
        )
    }
}

@Composable
private fun AssistantBlock(entry: ChatEntry, state: CoradianUiState, onOpenPath: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        if (entry.found.isNotEmpty()) FoundNotes(entry.found, state, onOpenPath)
        if (entry.streaming && entry.text.isBlank()) {
            // The model has the question and has not said anything yet: the
            // mark turns here instead of three dots, and nothing of the raw
            // reasoning is shown.
            ThinkingLine(state, entry.thinking)
        } else {
            Text(
                entry.text.trim(),
                style = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
                color = if (entry.failed) Ink.Muted else Ink.Cyan
            )
            if (entry.streaming) {
                Spacer(Modifier.height(8.dp))
                SpeakingLine(state)
            }
            entry.elapsedMillis?.let { elapsed ->
                Spacer(Modifier.height(8.dp))
                Text(
                    listOfNotNull(
                        "${(elapsed / 100.0).toInt() / 10.0}s",
                        entry.timing?.let(state.strings::answerTiming),
                        entry.cost?.let(state.strings::answerCost),
                        entry.model ?: state.modelName ?: "on-device"
                    ).joinToString(" · "),
                    style = MetaStyle.copy(fontSize = 9.sp),
                    color = Ink.Dim
                )
            }
        }
    }
}

/** What the search found, at once: opening the note is often quicker than any answer. */
@Composable
private fun FoundNotes(paths: List<String>, state: CoradianUiState, onOpenPath: (String) -> Unit) {
    Text(state.strings.foundNotes, style = MetaStyle.copy(fontSize = 10.sp), color = Ink.Dim)
    paths.forEach { path ->
        Text(
            path.removeSuffix(".md"),
            modifier = Modifier.fillMaxWidth().clickable { onOpenPath(path) }.padding(vertical = 6.dp),
            style = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
            color = Ink.CyanDeep,
            maxLines = 1
        )
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ToolLine(entry: ChatEntry, state: CoradianUiState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        GlyphIcon(
            glyph = when (entry.tool) {
                "web_search" -> Glyph.WEB
                "search_notes" -> Glyph.SEARCH
                "read_note" -> Glyph.FILE
                "create_note" -> Glyph.NOTE_NEW
                "append_note" -> Glyph.PENCIL
                else -> Glyph.GRAPH
            },
            contentDescription = null,
            tint = Ink.CyanDeep,
            strokeWidth = 1.4f
        )
        Spacer(Modifier.width(10.dp))
        Text(
            buildString {
                append(toolLabel(state, entry.tool ?: ""))
                if (entry.text.isNotBlank()) append(" · ").append(entry.text)
            },
            style = MetaStyle.copy(fontSize = 10.sp, letterSpacing = 0.8.sp),
            color = Ink.CyanDeep
        )
    }
}

private fun toolLabel(state: CoradianUiState, tool: String): String {
    val strings = state.strings
    return when (tool) {
        "search_notes" -> strings.toolSearchNotes
        "read_note" -> strings.toolReadNote
        "create_note" -> strings.toolCreateNote
        "append_note" -> strings.toolAppendNote
        "web_search" -> strings.toolWebSearch
        else -> strings.toolCall
    }
}

/**
 * The same 4D mark as the home screen, at conversation size.
 *
 * 26.dp of hypercube is a real tesseract - sixteen corners, thirty-two struts -
 * with a thinner pen and no halo, because the halo at this size is only blur.
 * It is what sits where the answer will be while the model is working.
 */
@Composable
private fun MiniTesseract(working: Boolean, size: Dp = 26.dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Tesseract(Modifier.fillMaxSize(), working = working, glow = false, stroke = 0.85.dp)
    }
}

/** Thinking: the mark turns, and one quiet word says why. */
@Composable
private fun ThinkingLine(state: CoradianUiState, thinking: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        MiniTesseract(working = true)
        Spacer(Modifier.width(10.dp))
        Text(
            if (state.status == AiStatus.LOADING && !thinking) state.strings.loadingModel else state.strings.thinking,
            style = MetaStyle.copy(fontSize = 11.sp, letterSpacing = 0.6.sp),
            color = Ink.CyanDeep
        )
    }
}

/** Speaking: the answer streams in, and the mark keeps turning under it. */
@Composable
private fun SpeakingLine(state: CoradianUiState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        MiniTesseract(working = true, size = 22.dp)
        Spacer(Modifier.width(9.dp))
        Text(
            state.strings.streaming,
            style = MetaStyle.copy(fontSize = 9.sp, letterSpacing = 0.8.sp),
            color = Ink.Dim
        )
    }
}

/** The floating pill: message, attach, mic, send (or stop while busy). */
@Composable
private fun InputPill(
    state: CoradianUiState,
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onAttach: () -> Unit,
    onVoice: () -> Unit,
    onStop: () -> Unit
) {
    val strings = state.strings
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp)
            .height(56.dp)
            .background(Ink.Panel, RoundedCornerShape(28.dp))
            .border(1.dp, if (value.isNotEmpty()) Ink.BorderBright else Ink.Border, RoundedCornerShape(28.dp))
            .padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            singleLine = false,
            maxLines = 4,
            textStyle = TextStyle(fontSize = 14.sp, color = Ink.Cyan),
            cursorBrush = SolidColor(Ink.Cyan),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) {
                        Text(
                            strings.placeholder,
                            style = TextStyle(fontSize = 14.sp),
                            color = Ink.Dim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    inner()
                }
            }
        )

        GlyphIcon(Glyph.CLIP, strings.attach, tint = Ink.Muted, onClick = onAttach)
        Spacer(Modifier.width(14.dp))
        GlyphIcon(Glyph.MIC, strings.voiceMemo, tint = Ink.Muted, onClick = onVoice)
        Spacer(Modifier.width(12.dp))

        if (state.assistantBusy) {
            Box(
                Modifier
                    .size(36.dp)
                    .background(Ink.Cyan.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                    .clickable(onClick = onStop),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(10.dp).background(Ink.Cyan, RoundedCornerShape(2.dp)))
            }
        } else {
            val enabled = value.isNotBlank()
            Box(
                Modifier
                    .size(36.dp)
                    .background(if (enabled) Ink.Cyan else Ink.PanelRaised, RoundedCornerShape(18.dp))
                    .clickable(enabled = enabled, onClick = onSend),
                contentAlignment = Alignment.Center
            ) {
                GlyphIcon(
                    Glyph.SEND,
                    strings.send,
                    tint = if (enabled) Ink.Night else Ink.Dim,
                    strokeWidth = 2f
                )
            }
        }
    }
}

/** AI off: the vault itself, with search, and nothing else on the field. */
@Composable
private fun NotesView(state: CoradianUiState, onOpenNote: (Note) -> Unit, onNewNote: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val notes = remember(state.notes, query) {
        if (query.isBlank()) state.notes else state.notes.filter { note ->
            val haystack = (note.title + "\n" + note.path + "\n" + note.content).lowercase()
            query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }.all { haystack.contains(it) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(44.dp)
                .background(Ink.Panel, RoundedCornerShape(22.dp))
                .border(1.dp, Ink.Border, RoundedCornerShape(22.dp))
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlyphIcon(Glyph.SEARCH, null, tint = Ink.Dim, strokeWidth = 1.5f)
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                modifier = Modifier.weight(1f),
                textStyle = TextStyle(fontSize = 13.sp, color = Ink.Cyan),
                cursorBrush = SolidColor(Ink.Cyan),
                decorationBox = { inner ->
                    Box {
                        if (query.isEmpty()) {
                            Text(
                                state.strings.searchNotes,
                                style = TextStyle(fontSize = 13.sp),
                                color = Ink.Dim
                            )
                        }
                        inner()
                    }
                }
            )
            Text(
                state.notes.size.toString(),
                style = MetaStyle.copy(fontSize = 9.sp),
                color = Ink.Dim
            )
        }

        Spacer(Modifier.height(14.dp))

        if (notes.isEmpty()) {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(state.strings.noNotes, style = LabelStyle.copy(letterSpacing = 1.6.sp), color = Ink.Cyan)
                Spacer(Modifier.height(10.dp))
                Text(
                    state.strings.noNotesDetail,
                    style = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
                    color = Ink.Dim,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 48.dp)
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    state.strings.newNote,
                    style = MetaStyle.copy(fontSize = 11.sp, letterSpacing = 1.2.sp),
                    color = Ink.Cyan,
                    modifier = Modifier
                        .border(1.dp, Ink.BorderBright, RoundedCornerShape(16.dp))
                        .clickable(onClick = onNewNote)
                        .padding(horizontal = 18.dp, vertical = 9.dp)
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(notes, key = { it.path }) { note ->
                    NoteLine(note, state, onOpenNote)
                }
            }
        }
    }
}

@Composable
private fun NoteLine(note: Note, state: CoradianUiState, onOpenNote: (Note) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable { onOpenNote(note) }
            .padding(vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                note.title,
                style = TextStyle(fontFamily = Mono, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                color = Ink.Cyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                note.path.substringBeforeLast('/', ""),
                style = MetaStyle.copy(fontSize = 9.sp),
                color = Ink.Dim,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            com.corejbh.coradian.util.Format.snippet(note.content, 120).ifBlank { "—" },
            style = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
            color = Ink.CyanDeep,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
