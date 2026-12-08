package com.corejbh.coradian.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.MetaStyle
import com.corejbh.coradian.ui.theme.Mono
import kotlinx.coroutines.delay

/**
 * The small dialogs the vault needs: a name, a destination, a confirmation.
 *
 * They are all one shape — black panel, cyan title, hairline field — because a
 * dialog in this app is a held breath, not a new screen.
 */
@Composable
fun TextPromptDialog(
    title: String,
    initial: String = "",
    hint: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var value by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(140)
        focus.requestFocus()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.PanelRaised,
        title = { Text(title, style = LabelStyle.copy(fontSize = 10.sp), color = Ink.Cyan) },
        text = {
            Column {
                Text(hint, style = MetaStyle.copy(fontSize = 9.5.sp), color = Ink.Dim)
                Box(Modifier.padding(top = 10.dp)) {
                    BasicTextField(
                        value = value,
                        onValueChange = { value = it },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = Mono, fontSize = 14.sp, color = Ink.Cyan),
                        cursorBrush = SolidColor(Ink.Cyan),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focus)
                            .background(Ink.Night, RoundedCornerShape(4.dp))
                            .border(1.dp, Ink.Border, RoundedCornerShape(4.dp))
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (value.isNotBlank()) onConfirm(value.trim()) }, enabled = value.isNotBlank()) {
                Text(
                    confirmLabel,
                    style = MetaStyle.copy(fontSize = 10.sp, letterSpacing = 1.2.sp),
                    color = if (value.isNotBlank()) Ink.Cyan else Ink.Dim
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("✕", style = TextStyle(fontSize = 12.sp), color = Ink.Dim)
            }
        }
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.PanelRaised,
        title = { Text(title, style = LabelStyle.copy(fontSize = 10.sp), color = Ink.Cyan) },
        text = { Text(body, style = TextStyle(fontSize = 13.sp, lineHeight = 19.sp), color = Ink.Muted) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    confirmLabel,
                    style = MetaStyle.copy(fontSize = 10.sp, letterSpacing = 1.2.sp),
                    color = Ink.Cyan
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("✕", style = TextStyle(fontSize = 12.sp), color = Ink.Dim)
            }
        }
    )
}

/** A list of folders to move something into; "" is the vault root. */
@Composable
fun MoveDialog(
    title: String,
    folders: List<String>,
    rootLabel: String,
    cancelLabel: String,
    currentFolder: String,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.PanelRaised,
        title = { Text(title, style = LabelStyle.copy(fontSize = 10.sp), color = Ink.Cyan) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                MoveRow(rootLabel, currentFolder.isEmpty()) { onPick("") }
                folders.take(40).forEach { folder ->
                    MoveRow(folder, currentFolder == folder) { onPick(folder) }
                }
                if (folders.isEmpty()) {
                    Text(cancelLabel, style = MetaStyle.copy(fontSize = 9.sp), color = Ink.Dim)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(cancelLabel, style = MetaStyle.copy(fontSize = 10.sp), color = Ink.Dim)
            }
        }
    )
}

@Composable
private fun MoveRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = TextStyle(fontFamily = Mono, fontSize = 12.sp),
        color = if (selected) Ink.Dim else Ink.Muted,
        modifier = Modifier
            .fillMaxWidth()
            .height(36.dp)
            .clickable(enabled = !selected, onClick = onClick)
            .padding(vertical = 8.dp)
    )
}
