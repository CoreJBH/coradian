package com.corejbh.coradian.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.data.TidyItem
import com.corejbh.coradian.ui.components.Glyph
import com.corejbh.coradian.ui.components.GlyphIcon
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.MetaStyle
import java.util.Locale

/**
 * What the AI suggests for the notes, and the only place where it is carried out.
 *
 * Nothing is picked beforehand: a small model is often right and not always, so each line
 * that changes a note is one the person has touched. The button at the bottom says how many
 * that are, and once it was pressed, one more takes all of it back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TidyScreen(
    state: CoradianUiState,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onPick: (String) -> Unit,
    onPickAll: () -> Unit,
    onApply: () -> Unit,
    onDecline: () -> Unit,
    onUndo: () -> Unit,
    onFromStart: () -> Unit,
    onWhileCharging: (Boolean) -> Unit,
    onOpenNote: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = state.strings
    val tidy = state.tidy
    val idle = !tidy.running && !tidy.writing

    Column(modifier.fillMaxSize()) {
        Header("TIDY", strings.tidy, onBack)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)
        ) {
            item(key = "top") {
                Text(strings.tidyIntro, style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp), color = Ink.Muted)
                Spacer(Modifier.height(12.dp))
                if (tidy.running) {
                    if (tidy.total > 0) {
                        Text(
                            String.format(Locale.US, strings.tidyReading, tidy.done + 1, tidy.total, tidy.reading),
                            style = MetaStyle.copy(fontSize = 11.sp),
                            color = Ink.Cyan,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(strings.loadingModel, style = MetaStyle.copy(fontSize = 11.sp), color = Ink.Cyan)
                    }
                    Spacer(Modifier.height(10.dp))
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (tidy.running) Action(strings.stop, onStop)
                    if (idle && state.aiEnabled && !state.assistantBusy) {
                        Action(strings.tidyStart, onStart)
                        if (tidy.finished) Action(strings.tidyAgain, onFromStart)
                    }
                    if (idle && tidy.undoable > 0) {
                        Action(String.format(Locale.US, strings.tidyUndo, tidy.undoable), onUndo)
                    }
                }
                val line = when {
                    tidy.running -> null
                    !state.aiEnabled -> strings.aiOff
                    tidy.stopped != null -> tidy.stopped
                    tidy.finished && tidy.items.isEmpty() -> strings.tidyNothing
                    else -> null
                }
                if (line != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(line, style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp), color = Ink.Cyan)
                }
                Spacer(Modifier.height(10.dp))
                ToggleRow(strings.tidyCharging, strings.tidyChargingDetail, tidy.whileCharging, onWhileCharging)
            }

            TidyItem.Kind.entries.forEach { kind ->
                val ofKind = tidy.items.filter { it.kind == kind }
                if (ofKind.isEmpty()) return@forEach
                item(key = "kind $kind") {
                    val (title, detail) = when (kind) {
                        TidyItem.Kind.TITLE -> strings.tidyTitles to ""
                        TidyItem.Kind.FOLDER -> strings.tidyFolders to ""
                        TidyItem.Kind.TAGS -> strings.tidyTags to ""
                        TidyItem.Kind.TWINS -> strings.tidyTwins to strings.tidyTwinsDetail
                    }
                    Section("$title · ${ofKind.size}", detail)
                }
                items(ofKind, key = { it.id }) { item ->
                    TidyRow(item, picked = item.id in tidy.picked, enabled = !tidy.writing, { onPick(item.id) }, onOpenNote)
                }
            }
        }

        if (tidy.items.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Border))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val all = tidy.picked.size == tidy.items.size
                Action(if (all) strings.tidyPickNone else strings.tidyPickAll, onPickAll)
                Spacer(Modifier.weight(1f))
                if (idle && tidy.picked.isEmpty()) Action(strings.tidyDecline, onDecline)
                if (idle && tidy.picked.isNotEmpty()) {
                    Action(String.format(Locale.US, strings.tidyApply, tidy.picked.size), onApply)
                }
            }
        }
    }
}

/** One suggestion. The box picks it; for twins each title opens its note, to compare them. */
@Composable
private fun TidyRow(
    item: TidyItem,
    picked: Boolean,
    enabled: Boolean,
    onPick: () -> Unit,
    onOpenNote: (String) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .border(1.dp, if (picked) Ink.BorderBright else Ink.Border, RoundedCornerShape(8.dp))
            .toggleable(value = picked, enabled = enabled, role = Role.Checkbox, onValueChange = { onPick() })
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(18.dp).border(1.dp, if (picked) Ink.Cyan else Ink.Dim, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (picked) GlyphIcon(Glyph.CHECK, null, tint = Ink.Cyan, strokeWidth = 2.2f, iconSize = 14.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            item.titles.forEachIndexed { index, title ->
                val path = item.paths[index]
                val folder = path.substringBeforeLast('/', "")
                Text(
                    if (folder.isEmpty()) title else "$folder / $title",
                    style = TextStyle(fontSize = if (item.to.isEmpty()) 13.5.sp else 12.sp),
                    color = Ink.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clickable { onOpenNote(path) }
                        .padding(vertical = if (item.to.isEmpty()) 5.dp else 2.dp)
                )
            }
            if (item.to.isNotEmpty()) {
                Text(
                    if (item.kind == TidyItem.Kind.TAGS) item.to else "→ ${item.to}",
                    style = TextStyle(fontSize = 14.sp),
                    color = Ink.Cyan,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
