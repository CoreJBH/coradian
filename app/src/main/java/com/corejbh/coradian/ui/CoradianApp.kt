package com.corejbh.coradian.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.corejbh.coradian.ui.components.MessageBanner
import com.corejbh.coradian.ui.theme.CyberBackground
import com.corejbh.coradian.ui.theme.Ink
import kotlinx.coroutines.delay

/**
 * Navigation and the pieces that need an Activity: the document picker for
 * imports, the share sheet for exports, and the one snackbar the whole app uses.
 *
 * Routes are three strings rather than a navigation library — vault, graph, or
 * one note — because that is the entire depth of the app.
 */
@Composable
fun CoradianApp(viewModel: VaultViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var splashVisible by remember { mutableStateOf(true) }
    var route by rememberSaveable { mutableStateOf("vault") }
    var noteFile by rememberSaveable { mutableStateOf<String?>(null) }
    var filterTag by rememberSaveable { mutableStateOf<String?>(null) }
    var localMessage by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importFrom(uri)
    }

    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null) {
            localMessage = message
            viewModel.consumeMessage()
        }
    }
    LaunchedEffect(localMessage) {
        if (localMessage != null) {
            delay(2800)
            localMessage = null
        }
    }

    val activeNote = noteFile?.let { file -> state.notes.firstOrNull { it.fileName == file } }

    Box(Modifier.fillMaxSize().background(Ink.Night)) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            CyberBackground(Modifier.fillMaxSize())
            when (route) {
                "graph" -> GraphScreen(
                    notes = state.notes,
                    index = state.index,
                    onBack = { route = "vault" },
                    onOpenNote = { note ->
                        noteFile = note.fileName
                        route = "note"
                    }
                )

                "note" -> {
                    val note = activeNote
                    if (note == null) {
                        LaunchedEffect(noteFile) {
                            route = "vault"
                            noteFile = null
                        }
                    } else {
                        NoteScreen(
                            note = note,
                            state = state,
                            onBack = {
                                noteFile = null
                                route = "vault"
                            },
                            onOpenNote = { target ->
                                noteFile = target.fileName
                                route = "note"
                            },
                            onOpenTag = { tag ->
                                filterTag = tag
                                noteFile = null
                                route = "vault"
                            },
                            onSave = { content, done ->
                                viewModel.saveNote(note.fileName, content) { done() }
                            },
                            onRename = { newTitle ->
                                viewModel.renameNote(note.fileName, newTitle) { renamed ->
                                    if (renamed != null) noteFile = renamed.fileName
                                }
                            },
                            onDelete = {
                                viewModel.deleteNote(note.fileName) {
                                    noteFile = null
                                    route = "vault"
                                }
                            },
                            onShare = { share ->
                                viewModel.prepareNoteShare(share) { file ->
                                    shareFile(context, file, "text/markdown", "Share note")
                                }
                            },
                            onCreateLinked = { title ->
                                viewModel.createNote(title) { created ->
                                    noteFile = created.fileName
                                    route = "note"
                                }
                            },
                            onMessage = { localMessage = it }
                        )
                    }
                }

                else -> VaultScreen(
                    state = state,
                    filterTag = filterTag,
                    onFilterTag = { filterTag = it },
                    onOpenNote = { note ->
                        noteFile = note.fileName
                        route = "note"
                    },
                    onOpenGraph = { route = "graph" },
                    onCreate = { title ->
                        viewModel.createNote(title) { created ->
                            noteFile = created.fileName
                            route = "note"
                        }
                    },
                    onImport = {
                        importLauncher.launch(
                            arrayOf(
                                "application/zip",
                                "text/markdown",
                                "text/x-markdown",
                                "text/plain",
                                "application/octet-stream"
                            )
                        )
                    },
                    onExport = {
                        viewModel.exportVault { file, count ->
                            if (count == 0) {
                                localMessage = "The vault is empty"
                            } else {
                                shareFile(context, file, "application/zip", "Export vault")
                            }
                        }
                    }
                )
            }
        }

        AnimatedVisibility(
            visible = splashVisible,
            enter = EnterTransition.None,
            exit = fadeOut(animationSpec = tween(320))
        ) {
            SplashScreen(onFinished = { splashVisible = false })
        }

        localMessage?.let { message ->
            MessageBanner(
                message = message,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 16.dp, end = 16.dp, bottom = 92.dp)
            )
        }
    }
}
