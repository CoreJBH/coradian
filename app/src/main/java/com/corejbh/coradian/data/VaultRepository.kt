package com.corejbh.coradian.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.corejbh.coradian.graph.LinkIndex
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TagCount(val tag: String, val count: Int)

data class VaultSnapshot(
    val notes: List<Note> = emptyList(),
    val index: LinkIndex = LinkIndex.EMPTY,
    val tags: List<TagCount> = emptyList(),
    val totalBytes: Long = 0L
)

/**
 * The Android side of the vault: where it lives, what it starts with, and the
 * file handling around it (cache exports, share files, SAF imports). The file
 * logic itself stays in [VaultStore] and [VaultArchive], which know nothing
 * about Android and are unit-tested on the JVM.
 */
class VaultRepository(context: Context) {

    private val appContext = context.applicationContext
    private val store = VaultStore(File(appContext.filesDir, "vault"))
    private val initializedMarker = File(appContext.filesDir, ".vault-initialized")
    private val exportDir = File(appContext.cacheDir, "exports")

    val vaultDir: File get() = store.root

    /**
     * Seeds the sample notes once, on the first launch of this install.
     *
     * The marker is outside the vault, so deleting every note (or importing a
     * different vault) never brings the samples back.
     */
    fun ensureInitialized() {
        if (initializedMarker.exists()) return
        if (store.mdFiles().isEmpty()) {
            SeedNotes.notes.forEach { seed -> store.create(seed.title, seed.content) }
        }
        initializedMarker.writeText("1", Charsets.UTF_8)
    }

    fun snapshot(): VaultSnapshot {
        val notes = store.listNotes()
        val index = LinkIndex.build(notes)

        val counts = LinkedHashMap<String, Int>()
        notes.forEach { note ->
            note.tags.distinct().forEach { tag -> counts[tag] = (counts[tag] ?: 0) + 1 }
        }
        val tags = counts.map { TagCount(it.key, it.value) }
            .sortedWith(compareByDescending<TagCount> { it.count }.thenBy { it.tag })

        return VaultSnapshot(notes, index, tags, store.totalBytes())
    }

    fun note(fileName: String): Note? = store.read(fileName)

    fun create(title: String): Note? = try {
        store.create(title, "")
    } catch (_: Exception) {
        null
    }

    fun save(fileName: String, content: String): Note? = try {
        store.save(fileName, content)
    } catch (_: Exception) {
        null
    }

    fun rename(fileName: String, newTitle: String): Note? = try {
        store.rename(fileName, newTitle)
    } catch (_: Exception) {
        null
    }

    fun delete(fileName: String): Boolean = try {
        store.delete(fileName)
    } catch (_: Exception) {
        false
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
                FileOutputStream(temp).use { output -> copyCapped(input, output, VaultArchive.MAX_TOTAL_BYTES + 1) }
            }
            when {
                copied == null -> VaultArchive.ImportResult(skipped = listOf("unreadable file"))
                copied > VaultArchive.MAX_TOTAL_BYTES ->
                    VaultArchive.ImportResult(skipped = listOf("file larger than 32 MB"))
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

    private fun displayName(uri: Uri): String? = try {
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
