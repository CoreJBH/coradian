package com.corejbh.coradian.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.corejbh.coradian.docs.DocumentReader
import com.corejbh.coradian.graph.LinkIndex
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TagCount(val tag: String, val count: Int)

/**
 * The four vault operations a tool may use.
 *
 * The agent runs against this interface rather than the repository so its tools
 * can be tested against an in-memory vault, and so the surface a model can reach
 * is exactly these four calls — no file paths, no folder deletion, nothing that
 * reaches outside the notes.
 */
interface NoteVault {
    fun search(query: String): List<Note>
    fun note(path: String): Note?
    fun create(title: String, folder: String? = null): Note?
    fun save(path: String, content: String): Note?
}

data class VaultSnapshot(
    val notes: List<Note> = emptyList(),
    val folders: List<String> = emptyList(),
    val index: LinkIndex = LinkIndex.EMPTY,
    val tags: List<TagCount> = emptyList(),
    val totalBytes: Long = 0L
)

/**
 * The Android side of the vault: where it lives, what it starts with, and the
 * file handling around it (cache exports, share files, SAF imports, documents
 * attached to a chat). The file logic itself stays in [VaultStore] and
 * [VaultArchive], which know nothing about Android and are unit-tested on the
 * JVM.
 *
 * v1.1.0 starts with an empty vault: the launch screen is a blank canvas, so no
 * sample notes are written on first run. Notes that already exist (including the
 * samples an older version seeded) are never touched.
 */
class VaultRepository(context: Context) : NoteVault {

    private val appContext = context.applicationContext
    private val store = VaultStore(File(appContext.filesDir, "vault"))
    private val exportDir = File(appContext.cacheDir, "exports")
    private val attachDir = File(appContext.cacheDir, "attachments")

    val vaultDir: File get() = store.root

    /** The tidying of this vault; what it needs to take itself back is kept in [journal]. */
    fun tidying(journal: File): VaultTidy = VaultTidy(store, journal)

    fun snapshot(): VaultSnapshot {
        val notes = store.listNotes()
        val index = LinkIndex.build(notes)

        val counts = LinkedHashMap<String, Int>()
        notes.forEach { note ->
            note.tags.distinct().forEach { tag -> counts[tag] = (counts[tag] ?: 0) + 1 }
        }
        val tags = counts.map { TagCount(it.key, it.value) }
            .sortedWith(compareByDescending<TagCount> { it.count }.thenBy { it.tag })

        return VaultSnapshot(notes, store.folders(), index, tags, store.totalBytes())
    }

    override fun note(path: String): Note? = store.read(path)

    override fun create(title: String, folder: String?): Note? = try {
        store.create(title, folder)
    } catch (_: Exception) {
        null
    }

    fun createFolder(path: String): Boolean = try {
        store.createFolder(path)
    } catch (_: Exception) {
        false
    }

    override fun save(path: String, content: String): Note? = try {
        store.save(path, content)
    } catch (_: Exception) {
        null
    }

    fun rename(path: String, newTitle: String): Note? = try {
        store.rename(path, newTitle)
    } catch (_: Exception) {
        null
    }

    fun renameFolder(path: String, newName: String): String? = try {
        store.renameFolder(path, newName)
    } catch (_: Exception) {
        null
    }

    fun move(path: String, folder: String?): Note? = try {
        store.move(path, folder)
    } catch (_: Exception) {
        null
    }

    fun moveFolder(path: String, folder: String?): Boolean {
        return try {
            val cleanTarget = VaultStore.normalizedFolder(folder) ?: return false
            if (cleanTarget == path || cleanTarget.startsWith("$path/")) return false
            val source = File(store.root, path)
            if (!source.isDirectory) return false
            val name = path.substringAfterLast('/')
            val targetPath = if (cleanTarget.isEmpty()) name else "$cleanTarget/$name"
            if (File(store.root, targetPath).exists()) return false
            val target = File(store.root, targetPath)
            target.parentFile?.mkdirs()
            source.renameTo(target)
        } catch (_: Exception) {
            false
        }
    }

    fun delete(path: String): Boolean = try {
        store.delete(path)
    } catch (_: Exception) {
        false
    }

    fun deleteFolder(path: String): Boolean = try {
        store.deleteFolder(path, recursive = false)
    } catch (_: Exception) {
        false
    }

    override fun search(query: String): List<Note> = try {
        store.search(query)
    } catch (_: Exception) {
        emptyList()
    }

    /**
     * [search] with the scores that ordered it, for the engine's proactive
     * context: the same matcher the `search_notes` tool uses, so what the model
     * is handed before it answers is what the tool would have found.
     */
    fun rankedSearch(query: String, limit: Int = Int.MAX_VALUE): List<NoteHit> = try {
        store.rankedSearch(query, limit)
    } catch (_: Exception) {
        emptyList()
    }

    /** [rankedSearch] over notes already read, so a caller holding a snapshot does not read every file twice. */
    fun rankedSearch(query: String, notes: List<Note>, limit: Int = Int.MAX_VALUE): List<NoteHit> =
        try {
            NoteSearch.rank(notes, query, limit)
        } catch (_: Exception) {
            emptyList()
        }

    // ------------------------------------------------------------------ export

    fun exportVaultZip(): Pair<File, Int>? = try {
        exportDir.mkdirs()
        pruneExports()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val out = File(exportDir, "coradian-vault-$stamp.zip")
        val count = VaultArchive.exportZip(store.root, out)
        out to count
    } catch (_: Exception) {
        null
    }

    fun exportNoteFile(note: Note): File? = try {
        exportDir.mkdirs()
        val name = VaultStore.sanitizeFileStem(note.title).ifBlank { "note" }
        val out = File(exportDir, "coradian-$name.md")
        out.writeText(note.content, Charsets.UTF_8)
        out
    } catch (_: Exception) {
        null
    }

    /** Cache copies are throwaway; anything older than a day is removed on export. */
    private fun pruneExports() {
        val cutoff = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        exportDir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoff) file.delete()
        }
    }

    // ------------------------------------------------------------------ import

    fun importFrom(uri: Uri): VaultArchive.ImportResult {
        val temp = File(appContext.cacheDir, "coradian-import.tmp")
        return try {
            val copied = appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output ->
                    copyCapped(input, output, VaultArchive.MAX_TOTAL_BYTES + 1)
                }
            }
            when {
                copied == null -> VaultArchive.ImportResult(skipped = listOf("unreadable file"))
                copied > VaultArchive.MAX_TOTAL_BYTES ->
                    VaultArchive.ImportResult(skipped = listOf("file larger than 64 MB"))
                VaultArchive.isZip(temp) -> VaultArchive.importZip(temp, store.root)
                else -> {
                    val display = displayName(uri)?.removeSuffix(".md").orEmpty().ifBlank { "Imported" }
                    VaultArchive.importMarkdown(temp, store.root, display)
                }
            }
        } catch (_: Exception) {
            VaultArchive.ImportResult(skipped = listOf("import failed"))
        } finally {
            temp.delete()
        }
    }

    /**
     * Copies a picked document into the app cache and returns its extracted
     * text. The file itself is removed when the process later prunes the folder;
     * the text is what the chat or a new note uses.
     */
    fun readDocument(uri: Uri): DocumentReader.Document {
        val name = displayName(uri) ?: "attachment"
        return try {
            attachDir.mkdirs()
            val local = File(attachDir, "${System.currentTimeMillis()}-${VaultStore.sanitizeFileStem(name)}")
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(local).use { output ->
                    copyCapped(input, output, DocumentReader.MAX_DOCUMENT_BYTES + 1)
                }
            } ?: return DocumentReader.Document(name, "", "unreadable file")
            val text = DocumentReader.read(local, name)
            local.delete()
            text
        } catch (error: Exception) {
            DocumentReader.Document(name, "", error.message ?: "could not read this file")
        }
    }

    fun displayName(uri: Uri): String? = try {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    } catch (_: Exception) {
        null
    }

    private fun copyCapped(input: java.io.InputStream, output: FileOutputStream, cap: Long): Long {
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > cap) return total
            output.write(buffer, 0, read)
        }
        return total
    }
}
