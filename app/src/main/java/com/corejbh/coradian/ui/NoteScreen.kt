package com.corejbh.coradian.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.data.Note
import com.corejbh.coradian.markdown.WikiLinks
import com.corejbh.coradian.ui.components.BarIcon
import com.corejbh.coradian.ui.components.CyberTopBar
import com.corejbh.coradian.ui.components.NeonButton
import com.corejbh.coradian.ui.components.NeonRule
import com.corejbh.coradian.ui.components.SectionLabel
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.MetaStyle
import com.corejbh.coradian.ui.theme.Mono
import com.corejbh.coradian.util.Format

/**
 * One note: read it, edit it, follow its links, see who links back.
 *
 * Editing is explicit but not fragile: leaving the screen, switching to
 * preview, sharing, or renaming all flush an unsaved draft first, and the
 * footer keeps an UNSAVED marker until the file on disk matches the editor.
 */
@Composable
fun NoteScreen(
    note: Note,
    state: VaultUiState,
    onBack: () -> Unit,
    onOpenNote: (Note) -> Unit,
    onOpenTag: (String) -> Unit,
    onSave: (content: String, onDone: () -> Unit) -> Unit,
    onRename: (newTitle: String) -> Unit,
    onDelete: () -> Unit,
    onShare: (Note) -> Unit,
    onCreateLinked: (String) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var editing by remember(note.fileName) { mutableStateOf(false) }
    var value by remember(note.fileName) { mutableStateOf(TextFieldValue(note.content)) }
    var menuOpen by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var pendingCreate by remember { mutableStateOf<String?>(null) }

    val dirty = value.text.trimEnd('\n') != note.content.trimEnd('\n')
    fun saveIfDirty(then: () -> Unit) {
        if (dirty) onSave(value.text) { then() } else then()
    }
    fun leave() = saveIfDirty { onBack() }

    BackHandler { leave() }

    Column(modifier.fillMaxSize()) {
        CyberTopBar(
            title = note.title,
            overline = if (editing) {
                "EDITOR · ${wordCount(value.text)} WORDS"
            } else {
                "NOTE · ${Format.date(note.modifiedAt)} · ${Format.bytes(note.sizeBytes)}"
            },
            onBack = { leave() },
            actions = {
                NeonButton(
                    text = if (editing) "PREVIEW" else "EDIT",
                    onClick = {
                        if (editing) {
                            saveIfDirty { editing = false }
                        } else {
                            editing = true
                        }
                    },
                    modifier = Modifier.padding(end = 6.dp)
                )
                Box {
                    BarIcon(Icons.Default.MoreVert, "Note menu", onClick = { menuOpen = true })
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        NoteMenuRow("Rename", Icons.Default.Edit) {
                            menuOpen = false
                            showRename = true
                        }
                        NoteMenuRow("Share .md", Icons.Default.Share) {
                            menuOpen = false
                            if (dirty) onSave(value.text) {}
                            onShare(note.copy(content = value.text))
                        }
                        NoteMenuRow("Delete", Icons.Default.Delete, danger = true) {
                            menuOpen = false
                            showDelete = true
                        }
                    }
                }
            }
        )

        if (editing) {
            EditorPane(
                value = value,
                onValueChange = { value = it },
                dirty = dirty,
                onSave = { onSave(value.text) {} },
                modifier = Modifier.weight(1f)
            )
        } else {
            PreviewPane(
                note = note,
                state = state,
                onOpenNote = onOpenNote,
                onOpenTag = onOpenTag,
                onWikiClick = { target ->
                    val resolved = WikiLinks.resolve(target, state.notes)
                    if (resolved != null) onOpenNote(resolved) else pendingCreate = target
                },
                onLinkClick = { link ->
                    onMessage("Link copied: $link")
                },
                onBacklinkClick = onOpenNote,
                onCreateDangling = { pendingCreate = it },
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (showRename) {
        var title by remember { mutableStateOf(note.title) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            containerColor = Ink.PanelRaised,
            title = { Text("RENAME NOTE", style = LabelStyle.copy(fontSize = 11.sp), color = Ink.Cyan) },
            text = {
                Column {
                    Text("TITLE", style = MetaStyle, color = Ink.Muted)
                    Spacer(Modifier.height(8.dp))
                    BasicTextField(
                        value = title,
                        onValueChange = { title = it },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = Mono, fontSize = 14.sp, color = Ink.Text),
                        cursorBrush = SolidColor(Ink.Cyan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Ink.Panel, RoundedCornerShape(2.dp))
                            .border(1.dp, Ink.Border, RoundedCornerShape(2.dp))
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "The file is renamed and [[links]] to the old title are rewritten.",
                        style = MetaStyle.copy(fontSize = 10.sp),
                        color = Ink.Dim
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = title.isNotBlank() && title.trim() != note.title,
                    onClick = {
                        val next = title.trim()
                        showRename = false
                        if (dirty) onSave(value.text) { onRename(next) } else onRename(next)
                    }
                ) {
                    Text(
                        "RENAME",
                        style = MetaStyle.copy(fontSize = 11.sp, letterSpacing = 1.4.sp),
                        color = if (title.isNotBlank()) Ink.Cyan else Ink.Dim
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showRename = false }) {
                    Text("CANCEL", style = MetaStyle.copy(fontSize = 11.sp), color = Ink.Muted)
                }
            }
        )
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            containerColor = Ink.PanelRaised,
            title = { Text("DELETE NOTE", style = LabelStyle.copy(fontSize = 11.sp), color = Ink.Danger) },
            text = {
                Text(
                    "\"${note.title}\" and its file are removed from the vault. This cannot be undone unless you exported the vault.",
                    style = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
                    color = Ink.Muted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    onDelete()
                }) {
                    Text("DELETE", style = MetaStyle.copy(fontSize = 11.sp, letterSpacing = 1.4.sp), color = Ink.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDelete = false }) {
                    Text("CANCEL", style = MetaStyle.copy(fontSize = 11.sp), color = Ink.Muted)
                }
            }
        )
    }

    pendingCreate?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingCreate = null },
            containerColor = Ink.PanelRaised,
            title = { Text("MISSING NOTE", style = LabelStyle.copy(fontSize = 11.sp), color = Ink.Amber) },
            text = {
                Text(
                    "No note is titled \"$target\". Create it now and keep the link?",
                    style = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
                    color = Ink.Muted
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingCreate = null
                    onCreateLinked(target)
                }) {
                    Text("CREATE + OPEN", style = MetaStyle.copy(fontSize = 11.sp), color = Ink.Cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingCreate = null }) {
                    Text("CANCEL", style = MetaStyle.copy(fontSize = 11.sp), color = Ink.Muted)
                }
            }
        )
    }
}

@Composable
private fun NoteMenuRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        text = {
            Text(
                label,
                style = TextStyle(fontFamily = Mono, fontSize = 12.sp),
                color = if (danger) Ink.Danger else Ink.Text
            )
        },
        onClick = onClick,
        leadingIcon = {
            Icon(
                icon,
                contentDescription = null,
                tint = if (danger) Ink.Danger else Ink.Cyan,
                modifier = Modifier.size(18.dp)
            )
        }
    )
}

// --------------------------------------------------------------------- preview

@Composable
private fun PreviewPane(
    note: Note,
    state: VaultUiState,
    onOpenNote: (Note) -> Unit,
    onOpenTag: (String) -> Unit,
    onWikiClick: (String) -> Unit,
    onLinkClick: (String) -> Unit,
    onBacklinkClick: (Note) -> Unit,
    onCreateDangling: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val backlinkNotes = state.index.backlinks[note.id].orEmpty()
        .mapNotNull { id -> state.notes.firstOrNull { it.id == id } }
    val outboundNotes = state.index.outgoing[note.id].orEmpty()
        .mapNotNull { id -> state.notes.firstOrNull { it.id == id } }
    val dangling = state.index.dangling[note.id].orEmpty()

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 44.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${Format.date(note.modifiedAt)} · ${Format.clock(note.modifiedAt)} · ${Format.bytes(note.sizeBytes)}",
                style = MetaStyle.copy(fontSize = 9.sp),
                color = Ink.Dim
            )
            Spacer(Modifier.weight(1f))
            Text(
                "↗${outboundNotes.size}  ↘${backlinkNotes.size}  ◆${dangling.size}",
                style = MetaStyle.copy(fontSize = 9.sp),
                color = Ink.Dim
            )
        }

        if (note.tags.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                note.tags.forEach { tag ->
                    TagChip(tag) { onOpenTag(tag) }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        MarkdownBody(
            content = note.content,
            noteExists = { target -> WikiLinks.resolve(target, state.notes) != null },
            onWikiClick = onWikiClick,
            onTagClick = onOpenTag,
            onLinkClick = { link ->
                clipboard.setText(AnnotatedString(link))
                onLinkClick(link)
            }
        )

        if (dangling.isNotEmpty()) {
            Spacer(Modifier.height(26.dp))
            SectionLabel("UNRESOLVED LINKS", trailing = dangling.size.toString())
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                dangling.forEach { target ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(Ink.Amber.copy(alpha = 0.06f), RoundedCornerShape(2.dp))
                            .border(1.dp, Ink.Amber.copy(alpha = 0.35f), RoundedCornerShape(2.dp))
                            .clickable { onCreateDangling(target) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("+", style = TextStyle(fontFamily = Mono, fontSize = 13.sp), color = Ink.Amber)
                        Spacer(Modifier.width(9.dp))
                        Text(
                            target,
                            style = TextStyle(fontFamily = Mono, fontSize = 12.sp),
                            color = Ink.Amber.copy(alpha = 0.9f)
                        )
                        Spacer(Modifier.weight(1f))
                        Text("CREATE", style = LabelStyle.copy(fontSize = 8.sp), color = Ink.Amber.copy(alpha = 0.7f))
                    }
                }
            }
        }

        Spacer(Modifier.height(28.dp))
        SectionLabel("BACKLINKS", trailing = backlinkNotes.size.toString())
        Spacer(Modifier.height(10.dp))
        if (backlinkNotes.isEmpty()) {
            Text(
                "No note links here yet. Type [[${note.title}]] in another note to point at this one.",
                style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                color = Ink.Dim
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                backlinkNotes.forEach { backlink ->
                    BacklinkRow(backlink) { onBacklinkClick(backlink) }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        SectionLabel("LINKS OUT", trailing = outboundNotes.size.toString())
        Spacer(Modifier.height(10.dp))
        if (outboundNotes.isEmpty()) {
            Text(
                "No outgoing links. Write [[Another Note]] in the editor to connect them.",
                style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                color = Ink.Dim
            )
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                outboundNotes.forEach { linked ->
                    Row(
                        Modifier
                            .background(Ink.Panel, RoundedCornerShape(2.dp))
                            .border(1.dp, Ink.Border, RoundedCornerShape(2.dp))
                            .clickable { onOpenNote(linked) }
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text("◈ ", style = TextStyle(fontFamily = Mono, fontSize = 11.sp), color = Ink.Cyan.copy(alpha = 0.7f))
                        Text(
                            linked.title,
                            style = TextStyle(fontFamily = Mono, fontSize = 11.sp),
                            color = Ink.CyanSoft,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TagChip(tag: String, onClick: () -> Unit) {
    Row(
        Modifier
            .background(Ink.Cyan.copy(alpha = 0.08f), RoundedCornerShape(2.dp))
            .border(1.dp, Ink.Cyan.copy(alpha = 0.3f), RoundedCornerShape(2.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text("#$tag", style = MetaStyle, color = Ink.CyanSoft)
    }
}

@Composable
private fun BacklinkRow(note: Note, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Ink.Panel.copy(alpha = 0.6f), RoundedCornerShape(2.dp))
            .border(1.dp, Ink.Border, RoundedCornerShape(2.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                note.title,
                style = TextStyle(fontFamily = Mono, fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                color = Ink.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Text(
                Format.snippet(note.content, 90),
                style = TextStyle(fontSize = 11.5.sp, lineHeight = 16.sp),
                color = Ink.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        Text("→", style = TextStyle(fontFamily = Mono, fontSize = 12.sp), color = Ink.Cyan.copy(alpha = 0.5f))
    }
}

// ---------------------------------------------------------------------- editor

@Composable
private fun EditorPane(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    dirty: Boolean,
    onSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    fun insert(prefix: String, suffix: String = "", placeholder: String = "") {
        val text = value.text
        val start = value.selection.min.coerceIn(0, text.length)
        val end = value.selection.max.coerceIn(0, text.length)
        val selected = text.substring(start, end)
        val body = selected.ifEmpty { placeholder }
        val newText = buildString {
            append(text, 0, start)
            append(prefix)
            append(body)
            append(suffix)
            append(text, end, text.length)
        }
        val selection = if (selected.isEmpty() && placeholder.isNotEmpty()) {
            TextRange(start + prefix.length, start + prefix.length + body.length)
        } else {
            TextRange(start + prefix.length + body.length)
        }
        onValueChange(TextFieldValue(newText, selection))
    }

    Column(modifier.fillMaxSize()) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            textStyle = TextStyle(
                fontFamily = Mono,
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = Ink.Text
            ),
            cursorBrush = SolidColor(Ink.Cyan),
            decorationBox = { inner ->
                Box {
                    if (value.text.isEmpty()) {
                        Text(
                            "Write in Markdown. [[Links]] and #tags work here.",
                            style = TextStyle(fontFamily = Mono, fontSize = 13.sp, lineHeight = 21.sp),
                            color = Ink.Dim
                        )
                    }
                    inner()
                }
            }
        )
        NeonRule()
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            EditorTool("B", "Bold") { insert("**", "**", "bold") }
            EditorTool("I", "Italic") { insert("*", "*", "italic") }
            EditorTool("</>", "Code") { insert("`", "`", "code") }
            EditorTool("[[ ]]", "Link") { insert("[[", "]]", "Note title") }
            EditorTool("#", "Tag") { insert("#", "", "tag") }
            EditorTool("H2", "Heading") { insert("## ", "", "Heading") }
            EditorTool("-", "Bullet") { insert("- ", "", "item") }
            EditorTool(">", "Quote") { insert("> ", "", "quote") }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 14.dp, top = 2.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${wordCount(value.text)} WORDS · ${value.text.length} CHARS",
                style = MetaStyle.copy(fontSize = 9.sp),
                color = Ink.Dim
            )
            Spacer(Modifier.weight(1f))
            if (dirty) {
                Text("● UNSAVED", style = MetaStyle.copy(fontSize = 9.sp), color = Ink.Amber)
                Spacer(Modifier.width(12.dp))
            }
            NeonButton("SAVE", onClick = onSave, primary = dirty, enabled = dirty)
        }
    }
}

@Composable
private fun EditorTool(label: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier
            .height(32.dp)
            .background(Ink.Panel.copy(alpha = 0.6f), RoundedCornerShape(2.dp))
            .border(1.dp, Ink.Border, RoundedCornerShape(2.dp))
            .clickable(onClickLabel = description, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MetaStyle.copy(fontSize = 11.sp), color = Ink.CyanSoft)
    }
}

private fun wordCount(text: String): Int =
    text.trim().takeIf { it.isNotEmpty() }?.split(Regex("\\s+"))?.size ?: 0

