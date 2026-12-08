package com.corejbh.coradian.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.TagCount
import com.corejbh.coradian.data.VaultRepository
import com.corejbh.coradian.graph.LinkIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class VaultUiState(
    val loading: Boolean = true,
    val notes: List<Note> = emptyList(),
    val index: LinkIndex = LinkIndex.EMPTY,
    val tags: List<TagCount> = emptyList(),
    val totalBytes: Long = 0L,
    val busy: Boolean = false,
    val message: String? = null
)

/**
 * Holds the vault snapshot and runs every file operation off the main thread.
 *
 * Each mutation writes the file first and only then re-reads the vault, so what
 * the screen shows is what is on disk — there is no in-memory note that can
 * drift from its file.
 */
class VaultViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = VaultRepository(application)
    private val _state = MutableStateFlow(VaultUiState())
    val state: StateFlow<VaultUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                repository.ensureInitialized()
                repository.snapshot()
            }
            _state.update {
                it.copy(
                    loading = false,
                    notes = snapshot.notes,
                    index = snapshot.index,
                    tags = snapshot.tags,
                    totalBytes = snapshot.totalBytes
                )
            }
        }
    }

    fun note(fileName: String): Note? = _state.value.notes.firstOrNull { it.fileName == fileName }

    fun createNote(title: String, onCreated: (Note) -> Unit = {}) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val note = withContext(Dispatchers.IO) { repository.create(title) }
            refreshInternal()
            _state.update { it.copy(busy = false) }
            if (note != null) {
                onCreated(note)
            } else {
                _state.update { it.copy(message = "Could not create the note") }
            }
        }
    }

    fun saveNote(fileName: String, content: String, onSaved: (Note?) -> Unit = {}) {
        viewModelScope.launch {
            val note = withContext(Dispatchers.IO) { repository.save(fileName, content) }
            refreshInternal()
            if (note == null) {
                _state.update { it.copy(message = "Could not save the note") }
            }
            onSaved(note)
        }
    }

    fun renameNote(fileName: String, newTitle: String, onRenamed: (Note?) -> Unit = {}) {
        viewModelScope.launch {
            val renamed = withContext(Dispatchers.IO) { repository.rename(fileName, newTitle) }
            refreshInternal()
            if (renamed == null) {
                _state.update { it.copy(message = "Could not rename the note") }
            }
            onRenamed(renamed)
        }
    }

    fun deleteNote(fileName: String, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { repository.delete(fileName) }
            refreshInternal()
            _state.update { it.copy(message = if (deleted) "Note deleted" else "Could not delete the note") }
            onDeleted()
        }
    }

    fun exportVault(onReady: (File, Int) -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result = withContext(Dispatchers.IO) { repository.exportVaultZip() }
            _state.update {
                it.copy(busy = false, message = if (result == null) "Could not export the vault" else null)
            }
            result?.let { (file, count) -> onReady(file, count) }
        }
    }

    fun prepareNoteShare(note: Note, onReady: (File) -> Unit) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) { repository.exportNoteFile(note) }
            if (file != null) {
                onReady(file)
            } else {
                _state.update { it.copy(message = "Could not prepare the note") }
            }
        }
    }

    fun importFrom(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val result = withContext(Dispatchers.IO) { repository.importFrom(uri) }
            refreshInternal()
            _state.update {
                it.copy(
                    busy = false,
                    message = when {
                        result.count > 0 && result.skipped.isEmpty() ->
                            "Imported ${result.count} note${if (result.count == 1) "" else "s"}"
                        result.count > 0 -> "Imported ${result.count}, skipped ${result.skipped.size}"
                        else -> "Nothing was imported"
                    }
                )
            }
        }
    }

    fun consumeMessage() {
        _state.update { if (it.message == null) it else it.copy(message = null) }
    }

    private suspend fun refreshInternal() {
        val snapshot = withContext(Dispatchers.IO) { repository.snapshot() }
        _state.update {
            it.copy(
                loading = false,
                notes = snapshot.notes,
                index = snapshot.index,
                tags = snapshot.tags,
                totalBytes = snapshot.totalBytes
            )
        }
    }
}
