package com.corejbh.coradian.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.data.Note
import com.corejbh.coradian.ui.components.Glyph
import com.corejbh.coradian.ui.components.GlyphIcon
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.MetaStyle
import com.corejbh.coradian.ui.theme.Mono
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The vault sidebar: a folder tree, a search box, and the four things you can do
 * from it.
 *
 * It slides over the home screen from the left with a scrim, the way the design
 * preview showed: the wordmark at the top, a hairline, the tree, then a row of
 * bare glyphs at the bottom (new note, new folder, graph, settings). Tapping a
 * folder expands it in place; long-pressing any row opens its actions, which is
 * where rename, move and delete live so the tree itself stays uncluttered.
 *
 * The drawer is a container, not an overlay: [content] is the page it belongs to,
 * and the drawer is laid out after it so it draws on top. That is what lets a
 * rightward swipe anywhere on that page pull the drawer out — the gesture needs
 * the page as its touch surface, and a 24 dp strip on the very edge (v1.1.5) was
 * both too small to find and in the way of the top bar's sidebar button.
 */
@Composable
fun VaultDrawer(
    open: Boolean,
    state: CoradianUiState,
    onClose: () -> Unit,
    onOpen: () -> Unit = {},
    edgeSwipeEnabled: Boolean = true,
    onOpenNote: (Note) -> Unit,
    onCreateNote: (String?) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRename: (String, Boolean) -> Unit,
    onMove: (String, Boolean) -> Unit,
    onDelete: (String, Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onToggleAi: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onTidy: () -> Unit = {},
    onReorderNotes: (String, List<String>) -> Unit = { _, _ -> },
    onReorderFolders: (String, List<String>) -> Unit = { _, _ -> },
    content: @Composable () -> Unit
) {
    val strings = state.strings
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    var query by remember { mutableStateOf("") }

    // The drawer is one surface that moves, not a surface that appears. Its
    // position is a single value between 0 (open) and 1 (off screen to the left):
    // a swipe moves it with the finger, and a release or the open flag settles it
    // to one end with an animation. v1.1.3 could only be opened from the button
    // in the top bar — the AnimatedVisibility it used reacted to the flag and had
    // nothing to drag — so a left-to-right swipe on the home screen did nothing.
    val scope = rememberCoroutineScope()
    val drawerWidth = 292.dp
    val widthPx = with(LocalDensity.current) { drawerWidth.toPx() }
    val progress = remember { Animatable(DrawerMotion.progressFor(open)) }
    var swiping by remember { mutableStateOf(false) }
    val scrimInteraction = remember { MutableInteractionSource() }

    // While the drawer is closed nothing of it is composed at all. v1.1.4 kept a
    // scrim over the whole screen and only flipped its `clickable` off: a
    // disabled Compose clickable still consumes pointer events instead of
    // letting them through, so a transparent layer sat over the home screen and
    // every tap and every scroll died on it. The drawer is put together only
    // when part of it can be seen, and its scrim is clickable only when the
    // drawer is actually open.
    val onScreen = DrawerMotion.onScreen(progress.value)
    val composed = open || swiping || onScreen

    LaunchedEffect(open) {
        if (!swiping) {
            progress.animateTo(
                if (open) 0f else 1f,
                tween(240, easing = FastOutSlowInEasing)
            )
        }
        if (!open) {
            // The tree starts clean the next time it slides out.
            query = ""
            expanded.clear()
        }
    }

    fun follow(value: Float) {
        scope.launch { progress.snapTo(value) }
    }

    /**
     * Ends a drag: a pull of a fifth of the width, or a flick, decides the end;
     * anything shorter falls back to the end the gesture started from.
     *
     * The flag is set before the animation, not after it. `open` is the drawer's
     * state; the animation only shows it. Waiting for the tween to finish to
     * report the new state meant a second touch that interrupted it could leave
     * the drawer half open with a flag that disagreed — and a composed scrim over
     * a closed screen is exactly the layer that ate every touch in v1.1.4.
     */
    fun settle(at: Float, fromOpen: Boolean, velocity: Float) {
        swiping = false
        val shouldOpen = DrawerMotion.opensOnRelease(at, fromOpen, velocity, widthPx)
        if (shouldOpen) onOpen() else onClose()
        scope.launch {
            progress.snapTo(at)
            progress.animateTo(
                if (shouldOpen) 0f else 1f,
                tween(220, easing = FastOutSlowInEasing)
            )
        }
    }

    /** The gesture was taken away from us: put the drawer back where it started. */
    fun fallBack(fromOpen: Boolean) {
        swiping = false
        scope.launch {
            progress.animateTo(if (fromOpen) 0f else 1f, tween(220, easing = FastOutSlowInEasing))
        }
    }

    // Pulling the drawer out: a rightward drag on the page it belongs to, while
    // it is closed. Pushing it back: a leftward drag on the drawer or its scrim,
    // while it is open.
    val pull = Modifier.drawerSwipe(
        widthPx = widthPx,
        rightward = true,
        progressNow = { progress.value },
        onClaim = { swiping = true },
        onDrag = ::follow,
        onRelease = { value, velocity, fromOpen -> settle(value, fromOpen, velocity) },
        onCancel = ::fallBack
    )
    val push = Modifier.drawerSwipe(
        widthPx = widthPx,
        rightward = false,
        progressNow = { progress.value },
        onClaim = { swiping = true },
        onDrag = ::follow,
        onRelease = { value, velocity, fromOpen -> settle(value, fromOpen, velocity) },
        onCancel = ::fallBack
    )
    Box(Modifier.fillMaxSize().clipToBounds()) {
        // The page the drawer belongs to. The pull gesture is attached above it
        // but claims nothing until a finger has crossed the touch slop to the
        // right, so a tap still reaches the button under it and a mostly vertical
        // drag is left to the list: the drawer never eats a scroll.
        Box(
            Modifier
                .fillMaxSize()
                .then(if (edgeSwipeEnabled && !open) pull else Modifier)
        ) {
            content()
        }

        // Scrim: drawn while any part of the drawer is on screen, and only
        // clickable once the drawer is open, so a tap on a closed screen is not
        // swallowed by an invisible layer. When it is closed there is no layer
        // here to swallow anything in the first place. While it is open, a
        // leftward drag anywhere on it pushes the drawer back.
        if (composed) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 1f - progress.value }
                    .background(Ink.Night.copy(alpha = 0.55f))
                    .then(
                        if (open) {
                            Modifier
                                .clickable(
                                    interactionSource = scrimInteraction,
                                    indication = null,
                                    onClick = onClose
                                )
                                .then(push)
                        } else {
                            Modifier
                        }
                    )
            )
        }

        if (composed) {
            Column(
                Modifier
                    .width(drawerWidth)
                    .fillMaxHeight()
                    .graphicsLayer { translationX = -widthPx * progress.value }
                    .background(Ink.PanelRaised)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .then(if (open) push else Modifier)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 10.dp, top = 18.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "CORADIAN",
                        style = TextStyle(
                            fontFamily = Mono,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.2.sp
                        ),
                        color = Ink.CyanDeep
                    )
                    Spacer(Modifier.weight(1f))
                    GlyphIcon(Glyph.CLOSE, "Close", tint = Ink.Dim, onClick = onClose)
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Border))

                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatePill(
                        label = if (state.aiEnabled) strings.aiOn else strings.aiOff,
                        active = state.aiEnabled,
                        onClick = onToggleAi
                    )
                    StatePill(
                        label = state.modelName ?: strings.noModels,
                        active = state.modelName != null,
                        onClick = onOpenSettings
                    )
                }

                Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                    StatePill(
                        label = state.tidy.items.size.let { if (it > 0) "${strings.tidy} · $it" else strings.tidy },
                        active = state.tidy.items.isNotEmpty() || state.tidy.running,
                        onClick = onTidy
                    )
                }

                SearchRow(query, strings.searchNotes) { query = it }

                val rows = remember(
                    state.notes,
                    state.folders,
                    expanded.toMap(),
                    query,
                    state.noteOrder,
                    state.folderOrder
                ) {
                    val notes = if (query.isBlank()) state.notes else state.notes.filter { note ->
                        val haystack = (note.title + "\n" + note.path + "\n" + note.content).lowercase()
                        query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
                            .all { haystack.contains(it) }
                    }
                    val folders = if (query.isBlank()) state.folders else {
                        val filtered = state.folders.filter { folder ->
                            folder.lowercase().contains(query.trim().lowercase())
                        }
                        filtered.ifEmpty { state.folders }
                    }
                    VaultTree.rows(
                        notes,
                        folders,
                        expanded.filterValues { it }.keys,
                        state.noteOrder,
                        state.folderOrder
                    )
                }

                val rowHeight = with(LocalDensity.current) { 40.dp.toPx() }
                var dragging by remember { mutableStateOf<String?>(null) }
                var dragOffset by remember { mutableFloatStateOf(0f) }

                // Rows that can be dragged past each other: folders sharing a
                // parent, or notes sharing a folder. An expanded folder puts its
                // children between two siblings, so a drag is resolved by
                // walking the rows it crossed and remembering the last sibling
                // it passed — not by dividing the offset by the row height.
                fun familyOf(row: SidebarRow): List<SidebarRow> =
                    if (row.isFolder) {
                        val parent = row.path.substringBeforeLast('/', "")
                        rows.filter { it.isFolder && it.path.substringBeforeLast('/', "") == parent }
                    } else {
                        val folder = row.note?.folder ?: return emptyList()
                        rows.filter { !it.isFolder && it.note?.folder == folder }
                    }

                fun finishDrag(row: SidebarRow) {
                    val family = familyOf(row)
                    val start = family.indexOfFirst { it.path == row.path }
                    val delta = (dragOffset / rowHeight).roundToInt()
                    dragging = null
                    dragOffset = 0f
                    if (start < 0 || delta == 0) return

                    val startVisible = rows.indexOfFirst { it.path == row.path }
                    if (startVisible < 0) return
                    val step = if (delta > 0) 1 else -1
                    var cursor = startVisible
                    var landed = start
                    val end = (startVisible + delta).coerceIn(0, rows.lastIndex)
                    while (cursor != end) {
                        cursor += step
                        val candidate = rows[cursor]
                        val index = family.indexOfFirst { it.path == candidate.path }
                        if (index >= 0) landed = index
                    }
                    if (landed == start) return

                    val names = family.map { it.name }
                    val newOrder = NoteOrdering.move(names, start, landed)
                    if (row.isFolder) {
                        onReorderFolders(row.path.substringBeforeLast('/', ""), newOrder)
                    } else {
                        onReorderNotes(row.note?.folder ?: "", newOrder)
                    }
                }

                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    if (rows.isEmpty()) {
                        item {
                            Text(
                                strings.noNotes,
                                style = MetaStyle.copy(fontSize = 10.sp),
                                color = Ink.Dim,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp)
                            )
                        }
                    }
                    itemsIndexed(rows, key = { _, row -> (if (row.isFolder) "f:" else "n:") + row.path }) { _, row ->
                        val isDragging = dragging == row.path
                        DrawerRow(
                            row = row,
                            strings = strings,
                            modifier = if (isDragging) {
                                Modifier
                                    .zIndex(1f)
                                    .graphicsLayer { translationY = dragOffset }
                            } else {
                                Modifier
                            },
                            dragHandle = if (query.isBlank()) {
                                {
                                    Box(
                                        Modifier
                                            .size(24.dp)
                                            .pointerInput(row.path) {
                                                detectDragGestures(
                                                    onDragStart = {
                                                        dragging = row.path
                                                        dragOffset = 0f
                                                    },
                                                    onDrag = { change, amount ->
                                                        change.consume()
                                                        dragOffset += amount.y
                                                    },
                                                    onDragEnd = { finishDrag(row) },
                                                    onDragCancel = {
                                                        dragging = null
                                                        dragOffset = 0f
                                                    }
                                                )
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        GlyphIcon(
                                            Glyph.GRIP,
                                            "Reorder ${row.name}",
                                            tint = if (isDragging) Ink.Cyan else Ink.Dim,
                                            strokeWidth = 1.4f
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                            onToggleFolder = {
                                expanded[row.path] = !(expanded[row.path] ?: false)
                            },
                            onOpenNote = { row.note?.let(onOpenNote) },
                            onCreateNote = { onCreateNote(if (row.isFolder) row.path else null) },
                            onCreateFolder = { onCreateFolder(if (row.isFolder) row.path else "") },
                            onRename = { onRename(row.path, row.isFolder) },
                            onMove = { onMove(row.path, row.isFolder) },
                            onDelete = { onDelete(row.path, row.isFolder) }
                        )
                    }
                }

                Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Border))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlyphIcon(Glyph.NOTE_NEW, strings.newNote, tint = Ink.Muted) { onCreateNote(null) }
                    GlyphIcon(Glyph.FOLDER_NEW, strings.newFolder, tint = Ink.Muted) { onCreateFolder("") }
                    GlyphIcon(Glyph.IMPORT, strings.importVault, tint = Ink.Muted, onClick = onImport)
                    GlyphIcon(Glyph.EXPORT, strings.exportVault, tint = Ink.Muted, onClick = onExport)
                    GlyphIcon(Glyph.GEAR, strings.settings, tint = Ink.Muted, onClick = onOpenSettings)
                }
            }
        }
    }
}

@Composable
private fun StatePill(label: String, active: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .background(
                if (active) Ink.Cyan.copy(alpha = 0.10f) else Ink.Panel,
                RoundedCornerShape(12.dp)
            )
            .border(1.dp, if (active) Ink.BorderBright else Ink.Border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(4.dp).background(if (active) Ink.Cyan else Ink.Dim, RoundedCornerShape(2.dp)))
        Spacer(Modifier.width(6.dp))
        Text(
            label,
            style = MetaStyle.copy(fontSize = 9.sp),
            color = if (active) Ink.Cyan else Ink.Dim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SearchRow(query: String, hint: String, onChange: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(38.dp)
            .background(Ink.Night, RoundedCornerShape(19.dp))
            .border(1.dp, Ink.Border, RoundedCornerShape(19.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlyphIcon(Glyph.SEARCH, null, tint = Ink.Dim, strokeWidth = 1.4f)
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onChange,
            singleLine = true,
            modifier = Modifier.weight(1f),
            textStyle = TextStyle(fontSize = 12.sp, color = Ink.Cyan),
            cursorBrush = SolidColor(Ink.Cyan),
            decorationBox = { inner ->
                Box {
                    if (query.isEmpty()) {
                        Text(hint, style = TextStyle(fontSize = 12.sp), color = Ink.Dim, maxLines = 1)
                    }
                    inner()
                }
            }
        )
        if (query.isNotEmpty()) {
            GlyphIcon(Glyph.CLOSE, "Clear", tint = Ink.Dim, strokeWidth = 1.4f) { onChange("") }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerRow(
    row: SidebarRow,
    strings: Strings,
    modifier: Modifier = Modifier,
    dragHandle: (@Composable () -> Unit)? = null,
    onToggleFolder: () -> Unit,
    onOpenNote: () -> Unit,
    onCreateNote: () -> Unit,
    onCreateFolder: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = (6 + row.depth * 14).dp, end = 4.dp)
                .height(40.dp)
                .background(
                    if (!row.isFolder && row.note != null) Ink.Cyan.copy(alpha = 0.04f) else Ink.PanelRaised,
                    RoundedCornerShape(6.dp)
                )
                .combinedClickable(
                    onClick = { if (row.isFolder) onToggleFolder() else onOpenNote() },
                    onLongClick = { menuOpen = true }
                )
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (row.isFolder) {
                GlyphIcon(
                    if (row.expanded) Glyph.CHEVRON_DOWN else Glyph.CHEVRON_RIGHT,
                    if (row.expanded) strings.collapse else strings.expand,
                    tint = Ink.Dim,
                    strokeWidth = 1.3f
                )
                Spacer(Modifier.width(4.dp))
                GlyphIcon(Glyph.FOLDER, null, tint = Ink.CyanDeep, strokeWidth = 1.4f)
            } else {
                Spacer(Modifier.width(24.dp))
                GlyphIcon(Glyph.FILE, null, tint = Ink.CyanDeep, strokeWidth = 1.3f)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                row.name,
                style = TextStyle(
                    fontFamily = Mono,
                    fontSize = 12.5.sp,
                    fontWeight = if (row.isFolder) FontWeight.Medium else FontWeight.Normal
                ),
                color = if (row.isFolder) Ink.Muted else Ink.Cyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (dragHandle != null) {
                Spacer(Modifier.width(4.dp))
                dragHandle()
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            MenuAction(strings.newNote) { menuOpen = false; onCreateNote() }
            if (row.isFolder) MenuAction(strings.newFolder) { menuOpen = false; onCreateFolder() }
            MenuAction(strings.rename) { menuOpen = false; onRename() }
            MenuAction(strings.moveTo) { menuOpen = false; onMove() }
            MenuAction(strings.delete) { menuOpen = false; onDelete() }
        }
    }
}

@Composable
private fun MenuAction(label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, style = TextStyle(fontFamily = Mono, fontSize = 12.sp), color = Ink.Muted) },
        onClick = onClick
    )
}

/**
 * A horizontal drag that moves the drawer, on whatever it is attached to.
 *
 * The gesture is deliberately slow to claim and quick to give up:
 *
 * - Nothing is consumed until the finger has crossed the touch slop in
 *   [rightward]'s direction, so a tap still reaches the button under it and the
 *   drag that opens the drawer never eats a click.
 * - A drag that is mostly vertical, or that starts in the other direction, is
 *   abandoned unconsumed, which leaves the vertical scroll of a list and the
 *   cursor drag of a text field exactly as they were.
 * - A change another gesture already consumed (the tree's own scroll) ends the
 *   drag instead of fighting it.
 * - Once claimed, the movement is consumed and reported as a progress between
 *   [DrawerMotion.OPEN] and [DrawerMotion.CLOSED]; the release carries the
 *   flick's velocity so a quick push is enough to flip the drawer.
 */
private fun Modifier.drawerSwipe(
    widthPx: Float,
    rightward: Boolean,
    progressNow: () -> Float,
    onClaim: () -> Unit,
    onDrag: (Float) -> Unit,
    onRelease: (progress: Float, velocity: Float, fromOpen: Boolean) -> Unit,
    onCancel: (fromOpen: Boolean) -> Unit
): Modifier = pointerInput(widthPx, rightward) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
        var claimed = false
        var startOpen = false
        var dragged = 0f
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            tracker.addPosition(change.uptimeMillis, change.position)
            if (!claimed) {
                if (!change.pressed) break
                if (change.isConsumed) break
                val dx = change.position.x - down.position.x
                val dy = change.position.y - down.position.y
                if (abs(dx) < slop) continue
                val along = if (rightward) dx else -dx
                if (along <= 0f || along < abs(dy)) break
                claimed = true
                dragged = progressNow()
                startOpen = dragged < 0.5f
                onClaim()
            }
            change.consume()
            dragged = DrawerMotion.afterDrag(dragged, change.positionChange().x, widthPx)
            if (change.pressed) {
                onDrag(dragged)
            } else {
                onRelease(dragged, tracker.calculateVelocity().x, startOpen)
                return@awaitEachGesture
            }
        }
        if (claimed) onCancel(startOpen)
    }
}
