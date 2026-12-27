package com.corejbh.coradian.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteNames
import com.corejbh.coradian.ui.components.Glyph
import com.corejbh.coradian.ui.components.GlyphIcon
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.MetaStyle
import com.corejbh.coradian.ui.theme.Mono

/**
 * One note: read it as Markdown, or edit the raw `.md` text.
 *
 * The screen has no panels — a single black page with a hairline header. The
 * editor is the file: what is on screen is exactly the bytes in the vault, saved
 * after a pause in typing or when leaving, and the preview is the same content
 * rendered from the same Markdown parser the graph and links use.
 */
@Composable
fun NoteScreen(
    note: Note,
    state: CoradianUiState,
    onBack: () -> Unit,
    onOpenNote: (String) -> Unit,
    onSave: (String) -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onMove: () -> Unit,
    onShare: () -> Unit,
    onCreateLinked: (String) -> Unit,
    startEditing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val strings = state.strings
    // A note the user just created opens in the editor, cursor where the text
    // should go; a note they opened from the vault opens as a preview.
    var editing by remember(note.path) { mutableStateOf(startEditing) }
    var draft by remember(note.path) { mutableStateOf(note.content) }
    var menuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(note.path, note.content) {
        if (!editing) draft = note.content
    }

    // Save when the note is closed or the draft goes idle for a moment.
    LaunchedEffect(draft, editing) {
        if (editing && draft != note.content) {
            kotlinx.coroutines.delay(700)
            if (draft != note.content) onSave(draft)
        }
    }

    Column(modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlyphIcon(Glyph.BACK, "Back", tint = Ink.Cyan) {
                if (editing && draft != note.content) onSave(draft)
                onBack()
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    note.title,
                    style = TextStyle(fontFamily = Mono, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    color = Ink.Cyan,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    note.path,
                    style = MetaStyle.copy(fontSize = 8.5.sp),
                    color = Ink.Dim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                if (editing) strings.preview else strings.edit,
                style = MetaStyle.copy(fontSize = 10.sp, letterSpacing = 1.sp),
                color = Ink.CyanDeep,
                modifier = Modifier
                    .clickable {
                        if (editing) {
                            onSave(draft)
                            editing = false
                        } else {
                            draft = note.content
                            editing = true
                        }
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            )
            Box {
                GlyphIcon(Glyph.DOTS, strings.settings, tint = Ink.Muted) { menuOpen = true }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    Item(strings.rename) { menuOpen = false; onRename() }
                    Item(strings.moveTo) { menuOpen = false; onMove() }
                    Item(strings.share) { menuOpen = false; onShare() }
                    Item(strings.delete) { menuOpen = false; onDelete() }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Border))

        if (editing) {
            BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                textStyle = TextStyle(fontFamily = Mono, fontSize = 13.sp, lineHeight = 21.sp, color = Ink.Cyan),
                cursorBrush = SolidColor(Ink.Cyan)
            )
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                // The same rule the graph is drawn by, so that a link by path or file name
                // opens its note instead of offering to write a new one.
                val names = remember(state.notes) { NoteNames.of(state.notes) }
                MarkdownBody(
                    content = note.content,
                    noteExists = { names.of(it) != null },
                    onWikiClick = { target ->
                        names.of(target)?.let { state.notes[it] }
                            ?.let { onOpenNote(it.path) }
                            ?: onCreateLinked(target)
                    },
                    onTagClick = { },
                    onLinkClick = { }
                )
                Spacer(Modifier.height(28.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${note.wordCount} ${strings.words} · ${com.corejbh.coradian.util.Format.bytes(note.sizeBytes)}",
                        style = MetaStyle.copy(fontSize = 9.sp),
                        color = Ink.Dim
                    )
                    Spacer(Modifier.weight(1f))
                    val backlinks = state.index.backlinkCount(note.id)
                    if (backlinks > 0) {
                        Text(
                            "${strings.backlinks} $backlinks",
                            style = MetaStyle.copy(fontSize = 9.sp),
                            color = Ink.CyanDeep
                        )
                    }
                }
                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@Composable
private fun Item(label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, style = TextStyle(fontFamily = Mono, fontSize = 12.sp), color = Ink.Muted) },
        onClick = onClick
    )
}
