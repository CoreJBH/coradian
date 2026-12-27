package com.corejbh.coradian.ui

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.corejbh.coradian.ai.AiEngine
import com.corejbh.coradian.ai.AiEvent
import com.corejbh.coradian.ai.AiMessage
import com.corejbh.coradian.ai.AnswerCost
import com.corejbh.coradian.ai.AnswerTiming
import com.corejbh.coradian.ai.Attachment
import com.corejbh.coradian.ai.CpuProfile
import com.corejbh.coradian.ai.HuggingFaceClient
import com.corejbh.coradian.ai.LlamaBridge
import com.corejbh.coradian.ai.ModelCandidate
import com.corejbh.coradian.ai.ModelCatalog
import com.corejbh.coradian.ai.ModelRanker
import com.corejbh.coradian.ai.ModelStore
import com.corejbh.coradian.ai.Preload
import com.corejbh.coradian.ai.PromptFit
import com.corejbh.coradian.ai.RankedModel
import com.corejbh.coradian.ai.Sampling
import com.corejbh.coradian.ai.ThinkFilter
import com.corejbh.coradian.ai.ThinkingMode
import com.corejbh.coradian.ai.Tidier
import com.corejbh.coradian.ai.TidyJob
import com.corejbh.coradian.ai.WhisperBridge
import com.corejbh.coradian.ai.Workshop
import com.corejbh.coradian.data.AppLanguage
import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteOrderStore
import com.corejbh.coradian.data.SettingsStore
import com.corejbh.coradian.data.TidyItem
import com.corejbh.coradian.data.TidyPlan
import com.corejbh.coradian.data.Twins
import com.corejbh.coradian.data.VaultSnapshot
import com.corejbh.coradian.graph.LinkIndex
import com.corejbh.coradian.voice.AudioDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ChatRole { USER, ASSISTANT, TOOL }

data class ChatEntry(
    val id: Long,
    val role: ChatRole,
    val text: String,
    val streaming: Boolean = false,
    /** The model is inside its reasoning block: show the mark, not the words. */
    val thinking: Boolean = false,
    val tool: String? = null,
    val notePath: String? = null,
    val elapsedMillis: Long? = null,
    /** What the answer cost the engine, for the line under it. */
    val cost: AnswerCost? = null,
    val timing: AnswerTiming? = null,
    /** Notes that share words with the question, there before the first word is. */
    val found: List<String> = emptyList(),
    /** The model that wrote this answer. */
    val model: String? = null,
    val failed: Boolean = false
)

enum class AiStatus { IDLE, LOADING, THINKING, STREAMING, TOOL }

data class VoiceState(
    val running: Boolean = false,
    val stage: Stage = Stage.IDLE,
    val text: String = "",
    val notePath: String? = null
) {
    enum class Stage { IDLE, DECODING, TRANSCRIBING, SUMMARISING, DONE, FAILED }
}

/** The suggestions for tidying the vault, and the run that looks for them. */
data class TidyState(
    val items: List<TidyItem> = emptyList(),
    val picked: Set<String> = emptySet(),
    val running: Boolean = false,
    /** Notes the run has behind it, of [total], and the one it is reading. */
    val done: Int = 0,
    val total: Int = 0,
    val reading: String = "",
    /** Why the last run ended before the last note, or null. */
    val stopped: String? = null,
    /** The last run got to the end. */
    val finished: Boolean = false,
    /** How many notes one undo would put back. */
    val undoable: Int = 0,
    /** Files are being written; nothing else may be started. */
    val writing: Boolean = false,
    val whileCharging: Boolean = true
)

data class CoradianUiState(
    val language: AppLanguage = AppLanguage.EN,
    val notes: List<Note> = emptyList(),
    val folders: List<String> = emptyList(),
    val index: LinkIndex = LinkIndex.EMPTY,
    val totalBytes: Long = 0,
    val aiEnabled: Boolean = true,
    val webEnabled: Boolean = SettingsStore.WEB_ENABLED_DEFAULT,
    /** The chat's `Fast` mode: shorter answers, no web lookup, more threads. */
    val fastMode: Boolean = false,
    val chat: List<ChatEntry> = emptyList(),
    val status: AiStatus = AiStatus.IDLE,
    val activeTool: String? = null,
    val message: String? = null,
    val modelName: String? = null,
    val whisperName: String? = null,
    val whisperLanguage: String = "",
    val availableRam: Long = 0,
    val installedModels: List<String> = emptyList(),
    val shop: List<RankedModel> = emptyList(),
    val shopLoading: Boolean = false,
    val downloads: Map<String, Float> = emptyMap(),
    val voice: VoiceState = VoiceState(),
    val busy: Boolean = false,
    val documentsAttached: Int = 0,
    /** What [CoradianViewModel.measureSpeed] found, line by line; empty before. */
    val speedLines: List<String> = emptyList(),
    /** Folder path -> note file names in the order the user dragged them into. */
    val noteOrder: Map<String, List<String>> = emptyMap(),
    /** Parent folder path -> folder names, likewise dragged into place. */
    val folderOrder: Map<String, List<String>> = emptyMap(),
    val tidy: TidyState = TidyState()
) {
    val strings: Strings get() = LocalizedStrings.of(language)
    val assistantBusy: Boolean get() = status != AiStatus.IDLE
}

/**
 * Everything the screens read and every action they can take.
 *
 * The vault is the source of truth: after any write the snapshot is rebuilt from
 * disk, so a note created by the editor, the drawer or the AI shows up in the
 * same refresh. The model handle belongs to [AiEngine]; this class only decides
 * when to load, unload and ask.
 */
class CoradianViewModel(app: Application) : AndroidViewModel(app) {

    private val workshop = Workshop.of(app)
    private val settings = workshop.settings
    private val vault = workshop.vault
    private val models: ModelStore = workshop.models
    private val engine: AiEngine = workshop.engine
    private val audio = AudioDecoder(app)
    private val orderStore = NoteOrderStore(app)

    private val _state = MutableStateFlow(
        CoradianUiState(
            language = settings.languageOrDefault(),
            aiEnabled = settings.aiEnabled,
            webEnabled = settings.webEnabled,
            fastMode = settings.fastMode,
            modelName = settings.llamaModel,
            whisperName = settings.whisperModel,
            whisperLanguage = settings.whisperLanguage,
            noteOrder = orderStore.allNotes(),
            folderOrder = orderStore.allFolders(),
            tidy = TidyState(whileCharging = settings.tidyWhileCharging)
        )
    )
    val state: StateFlow<CoradianUiState> = _state.asStateFlow()

    private var nextEntryId = 1L
    private var answerJob: Job? = null

    /** Makes the model ready ahead of a question; at most one at a time. */
    private var prepareJob: Job? = null

    /** Frees the model some time after the app was left. */
    private var leavingJob: Job? = null

    /** Looks through the notes for what could be tidied. */
    private var tidyJob: Job? = null

    /** Unloaded by hand: it stays that way until a question or another choice needs it. */
    private var heldBack = false
    private var attachmentText: String? = null
    private var attachmentName: String? = null

    init {
        refresh()
        refreshInstalledModels()
        _state.update { it.copy(availableRam = availableMemory(app)) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { TidyJob.plan(app) }
            // What was found while the phone charged is there from the first moment.
            showTidy()
        }
    }

    // ------------------------------------------------------------------ vault

    fun refresh() {
        viewModelScope.launch { refreshNow() }
    }

    /**
     * Rebuilds the snapshot and *waits* for it.
     *
     * Anything that navigates has to see the vault as it is after the write: the
     * editor route resolves its note out of [CoradianUiState.notes], so a note
     * created a moment ago is invisible until this returns.
     */
    private suspend fun refreshNow() {
        val snapshot = withContext(Dispatchers.IO) { vault.snapshot() }
        _state.update {
            it.copy(
                notes = snapshot.notes,
                folders = snapshot.folders,
                index = snapshot.index,
                totalBytes = snapshot.totalBytes
            )
        }
    }

    fun note(path: String): Note? = _state.value.notes.firstOrNull { it.path == path }

    /**
     * Remembers the order a drawer drag produced for one folder. The vault
     * itself is untouched: only the sidebar's view of it changes.
     */
    fun reorderNotes(folder: String, order: List<String>) {
        orderStore.saveNotes(folder, order)
        _state.update { it.copy(noteOrder = it.noteOrder + (folder to order)) }
    }

    /** The same for folders: a sibling order that is a view, not a rename. */
    fun reorderFolders(parent: String, order: List<String>) {
        orderStore.saveFolders(parent, order)
        _state.update { it.copy(folderOrder = it.folderOrder + (parent to order)) }
    }

    fun createNote(title: String, folder: String?, onCreated: (Note?) -> Unit = {}) {
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) { vault.create(title, folder) }
            // v1.1.3 fired the callback while the refresh was still running, so
            // the editor route found no note, gave up, and dropped the user back
            // on the home screen. The snapshot is rebuilt first, and only then is
            // the note opened.
            refreshNow()
            onCreated(created)
        }
    }

    fun saveNote(path: String, content: String, onSaved: (Note?) -> Unit = {}) {
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { vault.save(path, content) }
            refresh()
            onSaved(saved)
        }
    }

    fun renameNote(path: String, newTitle: String, onRenamed: (Note?) -> Unit = {}) {
        viewModelScope.launch {
            val renamed = withContext(Dispatchers.IO) { vault.rename(path, newTitle) }
            refresh()
            onRenamed(renamed)
        }
    }

    fun deleteNote(path: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { vault.delete(path) }
            refresh()
            onDone()
        }
    }

    fun moveNote(path: String, folder: String?, onMoved: (Note?) -> Unit = {}) {
        viewModelScope.launch {
            val moved = withContext(Dispatchers.IO) { vault.move(path, folder) }
            refresh()
            onMoved(moved)
        }
    }

    fun createFolder(path: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { vault.createFolder(path) }
            refresh()
            if (!ok) _state.update { it.copy(message = it.strings.folderNotEmpty) }
        }
    }

    fun renameFolder(path: String, newName: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { vault.renameFolder(path, newName) }
            refresh()
        }
    }

    fun deleteFolder(path: String) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { vault.deleteFolder(path) }
            refresh()
            if (!ok) _state.update { it.copy(message = it.strings.folderNotEmpty) }
        }
    }

    fun moveFolder(path: String, folder: String?) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { vault.moveFolder(path, folder) }
            refresh()
        }
    }

    fun importFrom(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { vault.importFrom(uri) }
            refresh()
            val strings = _state.value.strings
            val message = if (result.count > 0) {
                String.format(Locale.US, strings.importedCount, result.count)
            } else {
                strings.nothingImported
            }
            _state.update { it.copy(message = message) }
        }
    }

    fun exportVault(onReady: (java.io.File, Int) -> Unit) {
        viewModelScope.launch {
            val exported = withContext(Dispatchers.IO) { vault.exportVaultZip() }
            if (exported != null) onReady(exported.first, exported.second)
        }
    }

    fun noteShareFile(note: Note, onReady: (java.io.File) -> Unit) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) { vault.exportNoteFile(note) }
            if (file != null) onReady(file)
        }
    }

    fun search(query: String): List<Note> {
        if (query.isBlank()) return _state.value.notes
        val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return _state.value.notes.filter { note ->
            val haystack = (note.title + "\n" + note.path + "\n" + note.content).lowercase()
            terms.all { haystack.contains(it) }
        }
    }

    // ------------------------------------------------------------------ settings

    fun setLanguage(language: AppLanguage) {
        settings.language = language
        settings.languageChosen = true
        _state.update { it.copy(language = language) }
        // Another language has other rules.
        engine.stopPreparing()
        prepareModel()
    }

    fun setAiEnabled(enabled: Boolean) {
        settings.aiEnabled = enabled
        _state.update { it.copy(aiEnabled = enabled) }
        planTidying()
        if (!enabled) {
            stopTidy()
            // Handing back a gigabyte of weights takes a moment, so it stays off
            // the main thread.
            viewModelScope.launch(Dispatchers.IO) { engine.unload() }
            _state.update { it.copy(modelName = null, status = AiStatus.IDLE, activeTool = null) }
        } else {
            heldBack = false
            _state.update { it.copy(modelName = settings.llamaModel) }
            prepareModel()
        }
    }

    // ------------------------------------------------------------------ readiness

    /** The chat is on the screen, so a question is likely. */
    fun chatShown() = prepareModel()

    fun appShown() {
        workshop.onScreen = true
        leavingJob?.cancel()
        leavingJob = null
    }

    /**
     * The app was left. The model stays for a while, in case the person comes right back,
     * and goes at once when the phone runs short of memory ([memoryIsShort]).
     */
    fun appHidden() {
        workshop.onScreen = false
        stopTidy()
        leavingJob?.cancel()
        leavingJob = viewModelScope.launch {
            do delay(Preload.KEEP_AFTER_LEAVING_MILLIS) while (_state.value.assistantBusy)
            withContext(Dispatchers.IO) { engine.unload() }
        }
    }

    /** Android asks for memory back while the app is out of sight. */
    fun memoryIsShort() {
        if (leavingJob == null || _state.value.assistantBusy) return
        viewModelScope.launch(Dispatchers.IO) { engine.unload() }
    }

    /**
     * Loads the model and has it read the rules, ahead of the question ([AiEngine.prepare]).
     *
     * Also called after each answer and when a switch like `Fast` has changed a line under
     * the rules. A question that is being answered is left alone; this comes after it.
     */
    private fun prepareModel(delayMillis: Long = PREPARE_DELAY_MILLIS) {
        val now = _state.value
        if (!now.aiEnabled || now.assistantBusy || now.voice.running || now.tidy.running || heldBack) return
        // What the engine is reading goes on: the rules are the same for every chat and
        // switch, and stopping would only begin them again.
        prepareJob?.cancel()
        prepareJob = viewModelScope.launch {
            // Two taps in a row, or the first frames of the app, come before this.
            delay(delayMillis)
            val state = _state.value
            if (!state.aiEnabled || state.assistantBusy || state.voice.running || state.tidy.running) return@launch
            engine.prepare(state.language, state.webEnabled, state.fastMode, told(state.chat))
        }
    }

    fun setWebEnabled(enabled: Boolean) {
        settings.webEnabled = enabled
        _state.update { it.copy(webEnabled = enabled) }
        prepareModel()
    }

    /**
     * Turns the chat's `Fast` mode on or off.
     *
     * The choice is kept and counts from the next question. It shortens the answer and
     * leaves the web out; it no longer takes more cores, which only made the phone hot.
     */
    fun setFastMode(enabled: Boolean) {
        settings.fastMode = enabled
        _state.update {
            it.copy(
                fastMode = enabled,
                message = if (enabled) it.strings.fastOn else it.strings.fastOff
            )
        }
        prepareModel()
    }

    fun message(text: String?) {
        _state.update { it.copy(message = text) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    // ------------------------------------------------------------------ chat

    fun newChat() {
        // Only an answer is stopped. What is being made ready serves the new chat too.
        if (_state.value.assistantBusy) engine.cancel()
        answerJob?.cancel()
        attachmentText = null
        attachmentName = null
        _state.update {
            it.copy(chat = emptyList(), status = AiStatus.IDLE, activeTool = null, documentsAttached = 0)
        }
        // The rules stay, the chat goes.
        prepareModel()
    }

    fun attachDocument(uri: Uri) {
        viewModelScope.launch {
            val document = withContext(Dispatchers.IO) { vault.readDocument(uri) }
            val strings = _state.value.strings
            if (!document.ok) {
                _state.update {
                    it.copy(message = document.error ?: strings.audioFailed)
                }
                return@launch
            }
            val header = StringBuilder()
            header.append("[").append(document.name).append("]\n")
            header.append(document.text)
            attachmentText = header.toString().take(MAX_ATTACHMENT_CHARS)
            attachmentName = document.name
            _state.update { it.copy(documentsAttached = 1, message = strings.attached + ": " + document.name) }
        }
    }

    fun clearAttachment() {
        attachmentText = null
        attachmentName = null
        _state.update { it.copy(documentsAttached = 0) }
    }

    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _state.value.assistantBusy) return
        if (!_state.value.aiEnabled) return
        // A question comes first; the notes that are left are looked at another time.
        stopTidy()
        heldBack = false
        val language = _state.value.language
        val webEnabled = _state.value.webEnabled
        val fast = _state.value.fastMode

        val document = attachmentText
        attachmentText = null
        attachmentName = null

        val userEntry = ChatEntry(
            id = nextEntryId++,
            role = ChatRole.USER,
            text = Attachment.join(trimmed, document)
        )
        val answerId = nextEntryId++
        val history = told(_state.value.chat) + AiMessage("user", userEntry.text)

        _state.update {
            it.copy(
                chat = it.chat + userEntry + ChatEntry(answerId, ChatRole.ASSISTANT, "", streaming = true),
                status = AiStatus.THINKING,
                activeTool = null,
                documentsAttached = 0
            )
        }

        answerJob = viewModelScope.launch {
            engine.answer(history, language, webEnabled, fast) { event -> onAiEvent(answerId, event) }
        }
    }

    /** The chat as the model is told it: questions and answers, without tools and failures. */
    private fun told(chat: List<ChatEntry>): List<AiMessage> = chat
        .filter { it.role == ChatRole.USER || (it.role == ChatRole.ASSISTANT && !it.failed) }
        .map { AiMessage(if (it.role == ChatRole.USER) "user" else "assistant", it.text) }

    private fun onAiEvent(answerId: Long, event: AiEvent) {
        when (event) {
            AiEvent.LoadingModel -> {
                updateEntry(answerId) { it.copy(streaming = true) }
                _state.update {
                    it.copy(
                        status = AiStatus.LOADING,
                        modelName = engine.loadedModelName()
                    )
                }
            }
            is AiEvent.NotesFound -> updateEntry(answerId) { it.copy(found = event.paths) }
            AiEvent.Reading -> _state.update {
                it.copy(status = AiStatus.THINKING, modelName = engine.loadedModelName() ?: it.modelName)
            }
            is AiEvent.Token -> {
                updateEntry(answerId) { entry -> entry.copy(text = entry.text + event.text, failed = false) }
                _state.update { it.copy(status = AiStatus.STREAMING) }
            }
            is AiEvent.Thinking -> {
                updateEntry(answerId) { it.copy(thinking = event.active) }
                if (event.active) _state.update { it.copy(status = AiStatus.THINKING) }
            }
            is AiEvent.ToolStarted -> {
                _state.update { it.copy(status = AiStatus.TOOL, activeTool = event.tool) }
                val toolId = nextEntryId++
                _state.update {
                    it.copy(
                        chat = it.chat + ChatEntry(
                            id = toolId,
                            role = ChatRole.TOOL,
                            text = "",
                            tool = event.tool
                        )
                    )
                }
            }
            is AiEvent.ToolFinished -> {
                _state.update { it.copy(status = AiStatus.STREAMING, activeTool = null) }
                _state.update { current ->
                    val lastTool = current.chat.indexOfLast { it.role == ChatRole.TOOL }
                    if (lastTool < 0) return@update current
                    val entries = current.chat.toMutableList()
                    entries[lastTool] = entries[lastTool].copy(
                        text = if (event.ok) "ok" else "failed",
                        notePath = event.notePath
                    )
                    current.copy(chat = entries)
                }
            }
            is AiEvent.NoteChanged -> refresh()
            is AiEvent.Done -> {
                val emptyAnswer = _state.value.strings.emptyAnswer
                updateEntry(answerId) {
                    val answer = it.text.trim().ifEmpty { event.text.trim() }
                    it.copy(
                        text = answer.ifEmpty { emptyAnswer },
                        // The app's own words must not come back to the model as its answer.
                        failed = answer.isEmpty(),
                        streaming = false,
                        thinking = false,
                        elapsedMillis = event.elapsedMillis,
                        cost = event.cost,
                        timing = event.timing,
                        model = event.model
                    )
                }
                _state.update {
                    it.copy(
                        status = AiStatus.IDLE,
                        activeTool = null,
                        modelName = engine.loadedModelName() ?: it.modelName
                    )
                }
                // The next question should find this answer read. It nearly always is, so
                // this takes a moment; after a very short prompt or a cut it takes longer.
                prepareModel(delayMillis = 0L)
            }
            is AiEvent.Failed -> {
                val strings = _state.value.strings
                val message = when (event.reason) {
                    AiEvent.Reason.ENGINE_MISSING -> strings.engineMissing
                    AiEvent.Reason.MODEL_MISSING -> strings.modelMissing
                    AiEvent.Reason.MODEL_EMPTY -> strings.modelEmpty
                    AiEvent.Reason.MODEL_NOT_GGUF -> strings.modelNotGguf
                    AiEvent.Reason.ARCH_UNSUPPORTED -> String.format(
                        Locale.US,
                        strings.modelArchUnsupported,
                        event.detail ?: "?"
                    )
                    AiEvent.Reason.OUT_OF_MEMORY -> strings.modelOutOfMemory
                    AiEvent.Reason.MODEL_LOAD_FAILED ->
                        listOfNotNull(strings.modelLoadFailed, event.detail).joinToString("\n")
                    AiEvent.Reason.CONTEXT_FULL -> strings.contextFull
                    AiEvent.Reason.GENERATION_FAILED -> strings.generationFailed
                }
                updateEntry(answerId) { it.copy(text = message, streaming = false, thinking = false, failed = true) }
                _state.update { it.copy(status = AiStatus.IDLE, activeTool = null) }
            }
            AiEvent.Unloaded -> _state.update { it.copy(status = AiStatus.IDLE, modelName = null) }
        }
    }

    private fun updateEntry(id: Long, transform: (ChatEntry) -> ChatEntry) {
        _state.update { current ->
            val index = current.chat.indexOfFirst { it.id == id }
            if (index < 0) return@update current
            val entries = current.chat.toMutableList()
            entries[index] = transform(entries[index])
            current.copy(chat = entries)
        }
    }

    fun stopAnswering() {
        engine.cancel()
    }

    // ------------------------------------------------------------------ tidying

    /** Reads the vault and the shelf anew, for the screen with the suggestions. */
    fun tidyShown() {
        viewModelScope.launch {
            refreshNow()
            showTidy()
        }
    }

    /**
     * Puts on the screen what is on the shelf for the vault as it is.
     *
     * [twins] is the slow part, a comparison of every note with every other, and nothing the
     * model does changes it, so a run hands its own back in.
     */
    private suspend fun showTidy(snapshot: VaultSnapshot? = null, twins: List<List<Note>>? = null) {
        val (items, undoable) = withContext(Dispatchers.IO) {
            val vaultNow = snapshot ?: vault.snapshot()
            workshop.shelf.items(vaultNow.notes, vaultNow.folders, twins ?: Twins.find(vaultNow.notes)) to
                workshop.tidy.undoable()
        }
        val ids = items.mapTo(HashSet()) { it.id }
        _state.update { it.copy(tidy = it.tidy.copy(items = items, picked = it.tidy.picked intersect ids, undoable = undoable)) }
    }

    /** Has the model look at every note it has not seen as it is now. */
    fun startTidy() {
        val now = _state.value
        if (now.tidy.running || now.tidy.writing || now.assistantBusy || now.voice.running) return
        if (!now.aiEnabled) return
        prepareJob?.cancel()
        engine.stopPreparing()
        heldBack = false
        _state.update {
            it.copy(tidy = it.tidy.copy(running = true, done = 0, total = 0, reading = "", stopped = null, finished = false))
        }
        tidyJob = viewModelScope.launch {
            var outcome = Tidier.Outcome(Tidier.End.STOPPED)
            try {
                val snapshot = withContext(Dispatchers.IO) { vault.snapshot() }
                val twins = withContext(Dispatchers.Default) { Twins.find(snapshot.notes) }
                showTidy(snapshot, twins)
                val tidier = Tidier(workshop.shelf) { question -> engine.tidy(question, ahead = false) }
                outcome = withContext(Dispatchers.Default) {
                    tidier.run(snapshot.notes, snapshot.folders, snapshot.tags) { done, total, title ->
                        _state.update { it.copy(tidy = it.tidy.copy(done = done, total = total, reading = title)) }
                        if (done > 0) showTidy(snapshot, twins)
                    }
                }
                showTidy(snapshot, twins)
            } finally {
                val strings = _state.value.strings
                val stopped = when (outcome.end) {
                    Tidier.End.DONE, Tidier.End.STOPPED -> null
                    Tidier.End.WARM -> strings.tidyWarm
                    Tidier.End.NO_ROOM -> strings.modelOutOfMemory
                    Tidier.End.FAILED -> when (outcome.reason) {
                        AiEvent.Reason.MODEL_MISSING -> strings.modelMissing
                        AiEvent.Reason.ENGINE_MISSING -> strings.engineMissing
                        AiEvent.Reason.OUT_OF_MEMORY -> strings.modelOutOfMemory
                        AiEvent.Reason.GENERATION_FAILED -> strings.generationFailed
                        else -> strings.modelLoadFailed
                    }
                }
                _state.update {
                    it.copy(
                        tidy = it.tidy.copy(
                            running = false,
                            reading = "",
                            stopped = stopped,
                            finished = outcome.end == Tidier.End.DONE
                        ),
                        modelName = engine.loadedModelName() ?: it.modelName
                    )
                }
                // The chat finds its model ready again. A question that ended this run is
                // already being answered, and then this does nothing.
                if (outcome.end == Tidier.End.DONE) prepareModel()
            }
        }
    }

    fun stopTidy() {
        if (!_state.value.tidy.running) return
        tidyJob?.cancel()
        engine.stopTidying()
    }

    fun pickTidy(id: String) = _state.update {
        val picked = it.tidy.picked
        it.copy(tidy = it.tidy.copy(picked = if (id in picked) picked - id else picked + id))
    }

    /** Picks everything, or nothing when everything is picked. */
    fun pickAllTidy() = _state.update {
        val all = it.tidy.items.mapTo(HashSet()) { item -> item.id }
        it.copy(tidy = it.tidy.copy(picked = if (it.tidy.picked.size == all.size) emptySet() else all))
    }

    /** Carries out what is picked, and only that. */
    fun applyTidy() {
        val picked = _state.value.tidy.let { tidy -> tidy.items.filter { it.id in tidy.picked } }
        if (picked.isEmpty()) return
        changeNotes {
            val notes = vault.snapshot().notes
            val changes = TidyPlan.make(
                notes = notes,
                edits = workshop.shelf.edits(picked, notes),
                twins = picked.filter { it.kind == TidyItem.Kind.TWINS }.map { it.paths },
                seeAlso = _state.value.strings.tidySeeAlso
            )
            val changed = workshop.tidy.apply(changes)
            if (changed > 0) workshop.shelf.follow(changes, picked, vault.snapshot().notes)
            val strings = _state.value.strings
            if (changed > 0) String.format(Locale.US, strings.tidyApplied, changed) else strings.tidyNotApplied
        }
    }

    /** Takes the last tidying back, all of it. */
    fun undoTidy() = changeNotes {
        val undone = workshop.tidy.undo()
        workshop.shelf.back()
        val strings = _state.value.strings
        if (undone.kept == 0) String.format(Locale.US, strings.tidyUndone, undone.restored)
        else String.format(Locale.US, strings.tidyUndoneKept, undone.restored, undone.kept)
    }

    /** Drops every suggestion on the screen. The notes stay as they are. */
    fun declineTidy() = changeNotes {
        workshop.shelf.decline(_state.value.tidy.items, vault.snapshot().notes)
        null
    }

    /** Looks at every note once more, also at those it had nothing to say about. */
    fun tidyFromStart() {
        if (_state.value.tidy.running) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { workshop.shelf.clear() }
            startTidy()
        }
    }

    fun setTidyWhileCharging(enabled: Boolean) {
        settings.tidyWhileCharging = enabled
        _state.update { it.copy(tidy = it.tidy.copy(whileCharging = enabled)) }
        planTidying()
    }

    private fun planTidying() {
        viewModelScope.launch(Dispatchers.IO) { TidyJob.plan(getApplication()) }
    }

    /** Runs [work] on the files, one at a time and never beside a run, and says what it says. */
    private fun changeNotes(work: suspend () -> String?) {
        val tidy = _state.value.tidy
        if (tidy.writing || tidy.running) return
        _state.update { it.copy(tidy = it.tidy.copy(writing = true)) }
        viewModelScope.launch {
            try {
                val message = withContext(Dispatchers.IO) { work() }
                refreshNow()
                showTidy()
                if (message != null) _state.update { it.copy(message = message) }
            } finally {
                _state.update { it.copy(tidy = it.tidy.copy(writing = false)) }
            }
        }
    }

    // ------------------------------------------------------------------ models

    fun refreshInstalledModels() {
        _state.update {
            it.copy(
                installedModels = models.files().map { file -> file.name },
                modelName = models.file(settings.llamaModel)?.name ?: settings.llamaModel,
                whisperName = models.file(settings.whisperModel)?.name ?: settings.whisperModel,
                availableRam = availableMemory(getApplication())
            )
        }
    }

    fun loadShop() {
        if (_state.value.shopLoading) return
        _state.update { it.copy(shopLoading = true) }
        viewModelScope.launch {
            val ram = withContext(Dispatchers.IO) { availableMemory(getApplication()) }
            val client = HuggingFaceClient()
            val ranked = withContext(Dispatchers.IO) {
                runCatching { client.shoppingList(ram) }
                    .getOrElse { ModelRanker.rank(ModelCatalog.curated(), ram) }
            }
            _state.update { it.copy(shop = ranked, shopLoading = false, availableRam = ram) }
        }
    }

    fun downloadModel(candidate: ModelCandidate) {
        if (_state.value.downloads.containsKey(candidate.repoId)) return
        _state.update { it.copy(downloads = it.downloads + (candidate.repoId to 0f)) }
        viewModelScope.launch {
            val result = runCatching {
                models.download(candidate) { progress ->
                    _state.update { current ->
                        current.copy(downloads = current.downloads + (candidate.repoId to progress.fraction))
                    }
                }
            }
            _state.update { it.copy(downloads = it.downloads - candidate.repoId) }
            val file = result.getOrNull()
            if (file == null) {
                _state.update { it.copy(message = it.strings.downloadFailed) }
            } else {
                selectModel(file.name)
                planTidying()
                _state.update { it.copy(message = "${it.strings.installed}: ${file.name}") }
            }
            refreshInstalledModels()
        }
    }

    fun importModel(uri: Uri) {
        viewModelScope.launch {
            val name = vault.displayName(uri) ?: "model.gguf"
            val file = withContext(Dispatchers.IO) {
                try {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
                        models.importFile(name, input)
                    }
                } catch (_: Exception) {
                    null
                }
            }
            if (file == null) {
                _state.update { it.copy(message = it.strings.modelLoadFailed) }
                return@launch
            }
            selectModel(file.name)
            refreshInstalledModels()
            planTidying()
            _state.update { it.copy(message = "${it.strings.installed}: ${file.name}") }
        }
    }

    fun deleteModel(name: String) {
        viewModelScope.launch {
            if (engine.loadedModelName() == name) engine.unload()
            withContext(Dispatchers.IO) { models.delete(name) }
            if (settings.llamaModel == name) settings.llamaModel = null
            if (settings.whisperModel == name) settings.whisperModel = null
            refreshInstalledModels()
        }
    }

    fun selectModel(name: String) {
        if (name.endsWith(".bin", true)) {
            settings.whisperModel = name
        } else {
            if (engine.loadedModelName() != name) engine.unload()
            settings.llamaModel = name
            heldBack = false
        }
        refreshInstalledModels()
        _state.update { it.copy(modelName = settings.llamaModel) }
        prepareModel()
    }

    /** Measures reading and writing with each number of cores. Offered in the preview build. */
    fun measureSpeed() {
        if (_state.value.assistantBusy || _state.value.tidy.running || !_state.value.aiEnabled) return
        prepareJob?.cancel()
        _state.update { it.copy(speedLines = emptyList(), status = AiStatus.LOADING) }
        answerJob = viewModelScope.launch {
            try {
                engine.measure { line -> _state.update { it.copy(speedLines = it.speedLines + line) } }
            } finally {
                _state.update { it.copy(status = AiStatus.IDLE) }
            }
            prepareModel()
        }
    }

    fun unloadModel() {
        heldBack = true
        prepareJob?.cancel()
        viewModelScope.launch(Dispatchers.IO) { engine.unload() }
        _state.update { it.copy(modelName = null, message = it.strings.unloaded) }
    }

    fun setWhisperLanguage(code: String) {
        settings.whisperLanguage = code
        _state.update { it.copy(whisperLanguage = code) }
    }

    // ------------------------------------------------------------------ voice

    fun transcribeVoice(uri: Uri) {
        if (_state.value.voice.running) return
        val whisperModel = models.file(settings.whisperModel) ?: models.firstWhisperModel()
        if (whisperModel == null || !WhisperBridge.available()) {
            _state.update { it.copy(message = it.strings.whisperMissing) }
            return
        }
        _state.update { it.copy(voice = VoiceState(running = true, stage = VoiceState.Stage.DECODING)) }
        // Transcribing loads a model of its own, and the summary loads this one with a
        // smaller window. Together with the chat's that would be too much.
        prepareJob?.cancel()
        stopTidy()
        if (!_state.value.assistantBusy) viewModelScope.launch(Dispatchers.IO) { engine.unload() }
        viewModelScope.launch {
            val decoded = withContext(Dispatchers.IO) { audio.decode(uri) }
            if (decoded == null || decoded.samples.isEmpty()) {
                failVoice(_state.value.strings.audioFailed)
                return@launch
            }
            _state.update { it.copy(voice = it.voice.copy(stage = VoiceState.Stage.TRANSCRIBING)) }
            val transcript = withContext(Dispatchers.IO) {
                val handle = WhisperBridge.load(whisperModel.absolutePath)
                if (handle == 0L) return@withContext ""
                try {
                    val threads = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(2, 6)
                    val raw = WhisperBridge.transcribe(handle, decoded.samples, settings.whisperLanguage, threads)
                    WhisperBridge.splitResult(raw).second
                } finally {
                    WhisperBridge.free(handle)
                }
            }
            if (transcript.isBlank()) {
                failVoice(_state.value.strings.audioFailed)
                return@launch
            }
            _state.update { it.copy(voice = it.voice.copy(text = transcript, stage = VoiceState.Stage.SUMMARISING)) }

            val notePath = withContext(Dispatchers.IO) { saveVoiceNote(transcript) }
            _state.update {
                it.copy(
                    voice = VoiceState(
                        running = false,
                        stage = VoiceState.Stage.DONE,
                        text = transcript,
                        notePath = notePath
                    ),
                    message = if (notePath != null) it.strings.summarySaved else null
                )
            }
            refresh()
            prepareModel()
        }
    }

    private fun failVoice(message: String) {
        _state.update {
            it.copy(voice = VoiceState(running = false, stage = VoiceState.Stage.FAILED), message = message)
        }
    }

    /**
     * Writes the transcript and, when a model is available, a short summary.
     * The transcript is always kept — a model that fails to summarise must not
     * cost the user the words they recorded.
     */
    private fun saveVoiceNote(transcript: String): String? {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        val body = StringBuilder()
        body.append("# ").append(stamp).append(" voice memo\n\n")
        val summary = summarise(transcript)
        if (summary != null) {
            body.append("## Summary\n\n").append(summary).append("\n\n")
        }
        body.append("## Transcript\n\n").append(transcript).append('\n')
        return vault.create("Voice memo $stamp", null)?.let { created ->
            vault.save(created.path, body.toString())?.path
        }
    }

    private fun summarise(transcript: String): String? {
        if (!_state.value.aiEnabled || !LlamaBridge.available()) return null
        val file = models.file(settings.llamaModel) ?: models.firstModel() ?: return null
        val handle = LlamaBridge.load(
            path = file.absolutePath,
            contextSize = SUMMARY_CONTEXT,
            threads = CpuProfile.threadsNow(CpuProfile.THERMAL_NONE),
            cores = CpuProfile.mask(CpuProfile.fastCores),
            repack = CpuProfile.mayRepack(availableMemory(getApplication()), file.length())
        )
        if (handle == 0L) return null
        return try {
            // The same two steps a chat answer takes. Without the first a Qwen3.5 model
            // spends the whole budget thinking, and without the second its thoughts were
            // saved in the note as the summary.
            val architecture = LlamaBridge.inspect(file.absolutePath)
            val reasoning = ThinkingMode.reasons(architecture, file.name)
            val room = SUMMARY_CONTEXT - SUMMARY_TOKENS - SUMMARY_PROMPT_TOKENS
            val prompt = ThinkingMode.prepare(
                LlamaBridge.formatChat(
                    handle,
                    listOf(
                        "system" to "Summarise the transcript in at most four short lines, in the transcript's language. Facts only, no preamble.",
                        "user" to PromptFit.shorten(transcript, room) { LlamaBridge.countTokens(handle, it) }
                    ),
                    addAssistant = true
                ),
                reasoning
            )
            val sampling = Sampling.forModel(architecture).copy(temperature = 0.3f)
            val out = LlamaBridge.generate(handle, prompt, 0, SUMMARY_TOKENS, sampling, "", object : LlamaBridge.TokenSink {
                override fun onToken(piece: String): Boolean = true
            })
            out.takeUnless { it.startsWith("\u0001") }?.let { ThinkFilter.strip(it) }?.trim()?.ifBlank { null }
        } catch (_: Exception) {
            null
        } finally {
            LlamaBridge.free(handle)
        }
    }

    // ------------------------------------------------------------------ housekeeping

    override fun onCleared() {
        engine.unload()
        super.onCleared()
    }

    private fun availableMemory(context: Context): Long {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.availMem
    }

    companion object {
        const val MAX_ATTACHMENT_CHARS = 12_000
        const val PREPARE_DELAY_MILLIS = 250L

        /** The window for a voice memo's summary, and what of it is not transcript. */
        const val SUMMARY_CONTEXT = 4096
        const val SUMMARY_TOKENS = 220
        const val SUMMARY_PROMPT_TOKENS = 120
    }
}
