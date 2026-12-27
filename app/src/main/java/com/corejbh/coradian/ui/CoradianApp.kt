package com.corejbh.coradian.ui

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.corejbh.coradian.ai.Tidy
import com.corejbh.coradian.ui.components.MessageBanner
import com.corejbh.coradian.ui.theme.CyberBackground
import com.corejbh.coradian.ui.theme.Ink
import kotlinx.coroutines.delay

/**
 * Navigation and the pieces that need an Activity: the document pickers, the
 * share sheet, and the one snackbar the whole app uses.
 *
 * Routes are five strings — home, one note, tidying, settings, model shop —
 * because that is the whole depth of the app. The drawer is not a route: it
 * slides over the home screen and closes when something inside it is chosen.
 */
@Composable
fun CoradianApp(viewModel: CoradianViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var splashVisible by remember { mutableStateOf(true) }
    var welcomeTyped by rememberSaveable { mutableStateOf(false) }
    var route by rememberSaveable { mutableStateOf("home") }
    var notePath by rememberSaveable { mutableStateOf<String?>(null) }
    // Where a note goes back to: the suggestions, when it was opened from them.
    var noteFrom by rememberSaveable { mutableStateOf("home") }
    var drawerOpen by rememberSaveable { mutableStateOf(false) }

    // The note a creation just produced, so it opens straight in the editor.
    var editOnOpen by remember { mutableStateOf<String?>(null) }
    var promptNewNote by remember { mutableStateOf<String?>(null) }
    var promptNewNoteActive by remember { mutableStateOf(false) }
    var promptNewFolder by remember { mutableStateOf<String?>(null) }
    var promptNewFolderActive by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var deleteTarget by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var moveTarget by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    val strings = state.strings

    // v1.1.12: an opened app must not open with a keyboard. The window says
    // stateAlwaysHidden (AndroidManifest.xml), and these two drops cover a
    // system that had already decided to show the IME before the flag was
    // read: one on the first frame, one as the splash hands over, which is the
    // first moment the home screen is the thing on screen. Both are no-ops when
    // no IME is up, and neither touches focus — tapping the input pill still
    // opens the keyboard through the field's own show request.
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }

    // The model is made ready while the chat is on the screen, and goes a while after the
    // app was left, or sooner when Android runs short of memory.
    LifecycleStartEffect(Unit) {
        viewModel.appShown()
        onStopOrDispose { viewModel.appHidden() }
    }
    LifecycleStartEffect(route) {
        if (route == "home") viewModel.chatShown()
        if (route == "tidy") viewModel.tidyShown()
        onStopOrDispose { }
    }
    DisposableEffect(Unit) {
        val memory = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                val info = ActivityManager.MemoryInfo()
                context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info)
                if (info.lowMemory) viewModel.memoryIsShort()
            }

            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = viewModel.memoryIsShort()
        }
        context.registerComponentCallbacks(memory)
        onDispose { context.unregisterComponentCallbacks(memory) }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importFrom(uri)
    }
    val attachLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.attachDocument(uri)
    }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.transcribeVoice(uri)
    }
    val modelLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importModel(uri)
    }

    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(2600)
            viewModel.consumeMessage()
        }
    }

    val activeNote = NoteOpening.resolve(state.notes, notePath)

    BackHandler(enabled = drawerOpen) { drawerOpen = false }
    fun leave() {
        route = if (route == "note") noteFrom else "home"
        noteFrom = "home"
        notePath = null
    }
    BackHandler(enabled = !drawerOpen && route != "home") { leave() }

    Box(Modifier.fillMaxSize().background(Ink.Night)) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            VaultDrawer(
                open = drawerOpen,
                state = state,
                onClose = { drawerOpen = false },
                onOpen = { drawerOpen = true },
                // The drawer belongs to the home screen: a note or a settings
                // page keeps its own horizontal gestures to itself.
                edgeSwipeEnabled = route == "home",
                onOpenNote = { note ->
                    drawerOpen = false
                    notePath = note.path
                    route = "note"
                },
                onCreateNote = { folder ->
                    promptNewNote = folder
                    promptNewNoteActive = true
                },
                onCreateFolder = { parent ->
                    promptNewFolder = parent
                    promptNewFolderActive = true
                },
                onRename = { path, isFolder -> renameTarget = path to isFolder },
                onMove = { path, isFolder -> moveTarget = path to isFolder },
                onDelete = { path, isFolder -> deleteTarget = path to isFolder },
                onOpenSettings = { drawerOpen = false; route = "settings" },
                onToggleAi = { viewModel.setAiEnabled(!state.aiEnabled) },
                onImport = {
                    drawerOpen = false
                    importLauncher.launch(
                        arrayOf("application/zip", "text/markdown", "text/plain", "application/octet-stream")
                    )
                },
                onExport = {
                    drawerOpen = false
                    viewModel.exportVault { file, count ->
                        if (count == 0) viewModel.message(strings.nothingImported)
                        else shareFile(context, file, "application/zip", strings.exportVault)
                    }
                },
                onTidy = { drawerOpen = false; route = "tidy" },
                onReorderNotes = viewModel::reorderNotes,
                onReorderFolders = viewModel::reorderFolders
            ) {
                CyberBackground(Modifier.fillMaxSize())
                when (route) {
                    "settings" -> SettingsScreen(
                        state = state,
                        onBack = { route = "home" },
                        onSetLanguage = viewModel::setLanguage,
                        onToggleAi = viewModel::setAiEnabled,
                        onToggleWeb = viewModel::setWebEnabled,
                        onOpenShop = { route = "models" },
                        onUnload = viewModel::unloadModel,
                        onMeasure = viewModel::measureSpeed,
                        onDownload = viewModel::downloadModel,
                        onSelectModel = viewModel::selectModel,
                        onTranscribe = { voiceLauncher.launch(arrayOf("audio/*")) },
                        onSetWhisperLanguage = viewModel::setWhisperLanguage
                    )

                    "tidy" -> TidyScreen(
                        state = state,
                        onBack = { leave() },
                        onStart = viewModel::startTidy,
                        onStop = viewModel::stopTidy,
                        onPick = viewModel::pickTidy,
                        onPickAll = viewModel::pickAllTidy,
                        onApply = viewModel::applyTidy,
                        onDecline = viewModel::declineTidy,
                        onUndo = viewModel::undoTidy,
                        onFromStart = viewModel::tidyFromStart,
                        onWhileCharging = viewModel::setTidyWhileCharging,
                        onOpenNote = { path ->
                            noteFrom = "tidy"
                            notePath = path
                            route = "note"
                        }
                    )

                    "models" -> ModelShopScreen(
                        state = state,
                        onBack = { route = "settings" },
                        onRefresh = viewModel::loadShop,
                        onDownload = viewModel::downloadModel,
                        onImport = { modelLauncher.launch(arrayOf("*/*")) },
                        onDelete = viewModel::deleteModel,
                        onSelect = { name ->
                            viewModel.selectModel(name)
                            viewModel.message(strings.installed + ": " + name)
                        }
                    )

                    "note" -> {
                        val note = activeNote
                        if (note == null) {
                            LaunchedEffect(notePath) { leave() }
                        } else {
                            NoteScreen(
                                note = note,
                                state = state,
                                startEditing = editOnOpen == note.path,
                                onBack = {
                                    editOnOpen = null
                                    leave()
                                },
                                onOpenNote = { path ->
                                    notePath = path
                                    route = "note"
                                },
                                onSave = { content -> viewModel.saveNote(note.path, content) },
                                onRename = { renameTarget = note.path to false },
                                onDelete = { deleteTarget = note.path to false },
                                onMove = { moveTarget = note.path to false },
                                onShare = {
                                    viewModel.noteShareFile(note) { file ->
                                        shareFile(context, file, "text/markdown", strings.share)
                                    }
                                },
                                onCreateLinked = { title ->
                                    viewModel.createNote(title, null) { created ->
                                        if (created != null) {
                                            editOnOpen = created.path
                                            notePath = created.path
                                            route = "note"
                                        }
                                    }
                                }
                            )
                        }
                    }

                    else -> HomeScreen(
                        state = state,
                        onOpenDrawer = { drawerOpen = true },
                        onNewNote = {
                            promptNewNote = null
                            promptNewNoteActive = true
                        },
                        onOpenSettings = { route = "settings" },
                        onOpenNote = { note ->
                            notePath = note.path
                            route = "note"
                        },
                        // Asked for in the chat, the suggestions open at once: which notes
                        // to change is picked there, and no model has to work that out.
                        onSend = { text ->
                            if (state.documentsAttached == 0 && Tidy.asked(text)) {
                                route = "tidy"
                                viewModel.startTidy()
                            } else {
                                viewModel.send(text)
                            }
                        },
                        onTidy = { route = "tidy" },
                        onAttach = { attachLauncher.launch(arrayOf("*/*")) },
                        onVoice = { voiceLauncher.launch(arrayOf("audio/*")) },
                        onStop = viewModel::stopAnswering,
                        onNewChat = viewModel::newChat,
                        onToggleFast = { viewModel.setFastMode(!state.fastMode) },
                        onImport = {
                            importLauncher.launch(
                                arrayOf("application/zip", "text/markdown", "text/plain", "application/octet-stream")
                            )
                        },
                        onExport = {
                            viewModel.exportVault { file, count ->
                                if (count == 0) viewModel.message(strings.nothingImported)
                                else shareFile(context, file, "application/zip", strings.exportVault)
                            }
                        },
                        typeWelcome = !welcomeTyped,
                        onWelcomeTyped = { welcomeTyped = true }
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = splashVisible,
            enter = EnterTransition.None,
            exit = fadeOut(animationSpec = tween(260))
        ) {
            SplashScreen(onFinished = { splashVisible = false; keyboard?.hide() })
        }

        state.message?.let { message ->
            MessageBanner(
                message = message,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 16.dp, end = 16.dp, bottom = 88.dp)
            )
        }
    }

    // ---- dialogs ------------------------------------------------------------

    if (promptNewNoteActive) {
        TextPromptDialog(
            title = strings.newNote,
            hint = strings.title,
            confirmLabel = strings.create,
            onDismiss = { promptNewNoteActive = false },
            onConfirm = { title ->
                promptNewNoteActive = false
                viewModel.createNote(title, promptNewNote) { created ->
                    if (created != null) {
                        drawerOpen = false
                        editOnOpen = created.path
                        notePath = created.path
                        route = "note"
                    }
                }
            }
        )
    }

    if (promptNewFolderActive) {
        TextPromptDialog(
            title = strings.newFolder,
            hint = strings.folderName,
            confirmLabel = strings.create,
            onDismiss = { promptNewFolderActive = false },
            onConfirm = { name ->
                promptNewFolderActive = false
                val parent = promptNewFolder.orEmpty()
                val path = if (parent.isEmpty()) name else "$parent/$name"
                viewModel.createFolder(path)
                drawerOpen = true
            }
        )
    }

    renameTarget?.let { (path, isFolder) ->
        val current = if (isFolder) path.substringAfterLast('/') else {
            state.notes.firstOrNull { it.path == path }?.title ?: path.substringAfterLast('/')
        }
        TextPromptDialog(
            title = strings.rename,
            initial = current,
            hint = if (isFolder) strings.folderName else strings.title,
            confirmLabel = strings.rename,
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                renameTarget = null
                if (isFolder) viewModel.renameFolder(path, name) else viewModel.renameNote(path, name)
            }
        )
    }

    moveTarget?.let { (path, isFolder) ->
        val folder = if (isFolder) path.substringBeforeLast('/', "") else {
            state.notes.firstOrNull { it.path == path }?.folder.orEmpty()
        }
        MoveDialog(
            title = strings.moveTo,
            folders = state.folders,
            rootLabel = strings.rootFolder,
            cancelLabel = strings.cancel,
            currentFolder = folder,
            onDismiss = { moveTarget = null },
            onPick = { target ->
                moveTarget = null
                if (isFolder) viewModel.moveFolder(path, target) else viewModel.moveNote(path, target)
            }
        )
    }

    deleteTarget?.let { (path, isFolder) ->
        ConfirmDialog(
            title = if (isFolder) strings.deleteFolderTitle else strings.deleteNoteTitle,
            body = if (isFolder) strings.deleteFolderBody else strings.deleteNoteBody,
            confirmLabel = strings.delete,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                deleteTarget = null
                if (isFolder) {
                    viewModel.deleteFolder(path)
                } else {
                    viewModel.deleteNote(path) {
                        if (notePath == path) leave()
                    }
                }
            }
        )
    }
}
