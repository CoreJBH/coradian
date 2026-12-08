package com.corejbh.coradian.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.BuildConfig
import com.corejbh.coradian.R
import com.corejbh.coradian.data.Note
import com.corejbh.coradian.ui.components.BarGlyph
import com.corejbh.coradian.ui.components.BarIcon
import com.corejbh.coradian.ui.components.CyberTopBar
import com.corejbh.coradian.ui.components.EmptyState
import com.corejbh.coradian.ui.components.GraphGlyph
import com.corejbh.coradian.ui.components.NeonButton
import com.corejbh.coradian.ui.components.SectionLabel
import com.corejbh.coradian.ui.components.TagPill
import com.corejbh.coradian.ui.theme.HeadingStyle
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.MetaStyle
import com.corejbh.coradian.ui.theme.Mono
import com.corejbh.coradian.util.Format
import kotlinx.coroutines.delay

/**
 * The vault: search, tag filters and every note as a row.
 *
 * The list is derived from the ViewModel's snapshot on every change rather than
 * cached separately, so a save in the editor shows up here without a refresh
 * button.
 */
@Composable
fun VaultScreen(
    state: VaultUiState,
    filterTag: String?,
    onFilterTag: (String?) -> Unit,
    onOpenNote: (Note) -> Unit,
    onOpenGraph: () -> Unit,
    onCreate: (String) -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier
) {
    var query by rememberSaveable { mutableStateOf("") }
    var menuOpen by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }

    val visibleNotes = remember(state.notes, query, filterTag) {
        val base = if (filterTag == null) state.notes else state.notes.filter { filterTag in it.tags }
        if (query.isBlank()) {
            base
        } else {
            val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
            base.filter { note ->
                val haystack = (note.title + "\n" + note.content).lowercase()
                terms.all { haystack.contains(it) }
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        CyberTopBar(
            title = "CORADIAN",
            overline = "LOCAL VAULT · ${Format.counter(state.notes.size)} NOTES · ${Format.bytes(state.totalBytes)}",
            actions = {
                BarGlyph("Graph view", onOpenGraph) {
                    GraphGlyph(Modifier.size(23.dp))
                }
                Box {
                    BarIcon(Icons.Default.MoreVert, "Vault menu", onClick = { menuOpen = true })
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        MenuRow("Import .md or .zip", Icons.Default.Refresh) { menuOpen = false; onImport() }
                        MenuRow("Export vault as .zip", Icons.Default.Share) { menuOpen = false; onExport() }
                        MenuRow("About Coradian", Icons.Default.Info) { menuOpen = false; showAbout = true }
                    }
                }
            }
        )

        Spacer(Modifier.height(14.dp))
        SearchField(query) { query = it }
        Spacer(Modifier.height(12.dp))

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${Format.counter(state.notes.size)} NOTES",
                style = LabelStyle,
                color = Ink.Cyan.copy(alpha = 0.8f)
            )
            Text("  ·  ", style = LabelStyle, color = Ink.Dim)
            Text(
                "${Format.counter(state.index.edges.size)} LINKS",
                style = LabelStyle,
                color = Ink.Muted
            )
            Text("  ·  ", style = LabelStyle, color = Ink.Dim)
            Text("${Format.counter(state.tags.size)} TAGS", style = LabelStyle, color = Ink.Muted)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(5.dp).background(Ink.Cyan, RoundedCornerShape(1.dp)))
            Spacer(Modifier.width(6.dp))
            Text("OFFLINE", style = LabelStyle, color = Ink.Cyan.copy(alpha = 0.7f))
        }

        Spacer(Modifier.height(12.dp))

        if (state.tags.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                item {
                    TagPill("all", active = filterTag == null, count = state.notes.size) { onFilterTag(null) }
                }
                items(state.tags, key = { it.tag }) { tag ->
                    TagPill(tag.tag, active = filterTag == tag.tag, count = tag.count) {
                        onFilterTag(if (filterTag == tag.tag) null else tag.tag)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                if (visibleNotes.isEmpty()) {
                    item {
                        EmptyState(
                            title = if (state.notes.isEmpty()) "NO NOTES YET" else "NO MATCHES",
                            detail = if (state.notes.isEmpty()) {
                                "Tap + to write the first note. It becomes a .md file in the vault."
                            } else {
                                "Nothing in this vault matches that search or tag."
                            }
                        )
                    }
                }
                items(visibleNotes, key = { it.fileName }) { note ->
                    NoteRow(
                        note = note,
                        outbound = state.index.outgoingCount(note.id),
                        inbound = state.index.backlinkCount(note.id),
                        onClick = { onOpenNote(note) }
                    )
                }
            }

            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp)
                    .size(58.dp)
                    .background(Ink.Cyan, RoundedCornerShape(4.dp))
                    .clickable { showCreate = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = "New note",
                    tint = Ink.Night,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }

    if (showCreate) {
        CreateNoteDialog(
            onDismiss = { showCreate = false },
            onCreate = { title ->
                showCreate = false
                onCreate(title)
            }
        )
    }

    if (showAbout) {
        AboutDialog(onDismiss = { showAbout = false })
    }
}

@Composable
private fun MenuRow(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, style = TextStyle(fontFamily = Mono, fontSize = 12.sp), color = Ink.Text) },
        onClick = onClick,
        leadingIcon = { Icon(icon, contentDescription = null, tint = Ink.Cyan, modifier = Modifier.size(18.dp)) }
    )
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit) {
    val hasQuery = query.isNotEmpty()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(44.dp)
            .background(Ink.Panel.copy(alpha = 0.7f), RoundedCornerShape(3.dp))
            .border(1.dp, if (hasQuery) Ink.Cyan.copy(alpha = 0.5f) else Ink.Border, RoundedCornerShape(3.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Default.Search,
            contentDescription = null,
            tint = Ink.Muted,
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(9.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TextStyle(fontFamily = Mono, fontSize = 13.sp, color = Ink.Text),
            cursorBrush = SolidColor(Ink.Cyan),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) {
                        Text(
                            "SEARCH TITLE OR CONTENT",
                            style = MetaStyle.copy(fontSize = 11.sp, letterSpacing = 1.1.sp),
                            color = Ink.Dim
                        )
                    }
                    inner()
                }
            }
        )
        if (hasQuery) {
            Box(Modifier.size(24.dp).clickable { onQueryChange("") }, contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Clear search",
                    tint = Ink.Muted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun NoteRow(note: Note, outbound: Int, inbound: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(Ink.Panel.copy(alpha = 0.62f), RoundedCornerShape(3.dp))
            .border(1.dp, Ink.Border, RoundedCornerShape(3.dp))
            .clickable(onClick = onClick)
    ) {
        Box(
            Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(Ink.Cyan.copy(alpha = 0.55f))
        )
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    note.title,
                    style = TextStyle(fontFamily = Mono, fontSize = 14.5.sp, fontWeight = FontWeight.Bold),
                    color = Ink.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "↗$outbound  ↘$inbound",
                    style = MetaStyle.copy(fontSize = 9.sp),
                    color = Ink.Dim
                )
            }
            Spacer(Modifier.height(7.dp))
            val snippet = Format.snippet(note.content, 130)
            Text(
                snippet.ifBlank { "Empty note" },
                style = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = Ink.Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${Format.date(note.modifiedAt)} · ${Format.bytes(note.sizeBytes)}",
                    style = MetaStyle.copy(fontSize = 9.sp),
                    color = Ink.Dim
                )
                Spacer(Modifier.weight(1f))
                note.tags.take(2).forEach { tag ->
                    Text(
                        "#$tag",
                        style = MetaStyle.copy(fontSize = 9.sp),
                        color = Ink.Cyan.copy(alpha = 0.55f),
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CreateNoteDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var title by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(160)
        focus.requestFocus()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.PanelRaised,
        title = { Text("NEW NOTE", style = LabelStyle.copy(fontSize = 11.sp), color = Ink.Cyan) },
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
                        .focusRequester(focus)
                        .background(Ink.Panel, RoundedCornerShape(2.dp))
                        .border(1.dp, Ink.Border, RoundedCornerShape(2.dp))
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Saved as a Markdown file named after the title.",
                    style = MetaStyle.copy(fontSize = 10.sp),
                    color = Ink.Dim
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (title.isNotBlank()) onCreate(title.trim()) },
                enabled = title.isNotBlank()
            ) {
                Text(
                    "CREATE",
                    style = MetaStyle.copy(fontSize = 11.sp, letterSpacing = 1.4.sp),
                    color = if (title.isNotBlank()) Ink.Cyan else Ink.Dim
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL", style = MetaStyle.copy(fontSize = 11.sp), color = Ink.Muted)
            }
        }
    )
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.PanelRaised,
        title = { Text("ABOUT", style = LabelStyle.copy(fontSize = 11.sp), color = Ink.Cyan) },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        modifier = Modifier.size(46.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "CORADIAN",
                            style = LabelStyle.copy(fontSize = 9.sp),
                            color = Ink.Cyan.copy(alpha = 0.9f)
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "v${BuildConfig.VERSION_NAME}",
                            style = HeadingStyle.copy(fontSize = 16.sp),
                            color = Ink.Text
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                AboutLine("NETWORK", "None. The app has no internet permission and no networking code.")
                AboutLine("STORAGE", "Your notes are .md files in this app's private vault. Nothing is uploaded.")
                AboutLine("BACKUP", "Export the vault as a .zip whenever you want a copy you hold.")
                AboutLine("LINKS", "[[Note title]] links notes; #tag files them. Renaming a note rewrites its links.")
                AboutLine("GRAPH", "Node size is a note, a line is a link. Drag to pan, pinch to zoom, tap to open.")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("CLOSE", style = MetaStyle.copy(fontSize = 11.sp, letterSpacing = 1.4.sp), color = Ink.Cyan)
            }
        }
    )
}

@Composable
private fun AboutLine(label: String, value: String) {
    Column(Modifier.padding(bottom = 10.dp)) {
        Text(label, style = LabelStyle.copy(fontSize = 8.sp), color = Ink.Cyan.copy(alpha = 0.7f))
        Spacer(Modifier.height(3.dp))
        Text(value, style = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp), color = Ink.Muted)
    }
}
