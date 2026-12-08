package com.corejbh.coradian.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Moving a vault in and out without a server.
 *
 * Export writes the whole tree as one ZIP, with each note at its vault-relative
 * path, so folders survive a round trip and any other tool can still read the
 * files. Import reads a ZIP of `.md` files (flat or nested) or a single `.md`.
 *
 * Import is deliberately cautious: entry paths that could escape the vault
 * (`..`, absolute paths, drive letters, control characters) are skipped rather
 * than normalised, an entry larger than [MAX_ENTRY_BYTES] or an archive larger
 * than [MAX_TOTAL_BYTES] stops the import, and a name that already exists gets a
 * numeric suffix instead of overwriting. Both are plain `java.util.zip`, so the
 * behaviour is covered by JVM tests.
 */
object VaultArchive {

    const val MAX_ENTRY_BYTES: Long = 8L * 1024 * 1024
    const val MAX_TOTAL_BYTES: Long = 64L * 1024 * 1024

    data class ImportResult(
        val imported: List<String> = emptyList(),
        val skipped: List<String> = emptyList()
    ) {
        val count: Int get() = imported.size
    }

    // ------------------------------------------------------------------ export

    /** Writes every `.md` file below [root] as one ZIP; returns how many were written. */
    fun exportZip(root: File, out: File): Int {
        out.parentFile?.mkdirs()
        val files = collectMarkdown(root).sortedBy { it.pathTo(root).lowercase() }
        var count = 0
        ZipOutputStream(BufferedOutputStream(FileOutputStream(out))).use { zip ->
            zip.setLevel(6)
            files.forEach { file ->
                val entry = ZipEntry(file.pathTo(root))
                entry.time = file.lastModified()
                zip.putNextEntry(entry)
                FileInputStream(file).use { input -> input.copyTo(zip) }
                zip.closeEntry()
                count++
            }
        }
        return count
    }

    private fun collectMarkdown(dir: File, depth: Int = 0): List<File> {
        if (depth > VaultStore.MAX_DEPTH) return emptyList()
        val entries = dir.listFiles() ?: return emptyList()
        val out = ArrayList<File>()
        entries.forEach { entry ->
            if (entry.name.startsWith(".")) return@forEach
            if (entry.isDirectory) out += collectMarkdown(entry, depth + 1)
            else if (entry.name.endsWith(".md", ignoreCase = true)) out += entry
        }
        return out
    }

    // ------------------------------------------------------------------ import

    fun isZip(file: File): Boolean {
        if (!file.isFile || file.length() < 4) return false
        return try {
            FileInputStream(file).use { input ->
                val head = ByteArray(4)
                if (input.read(head) != 4) return false
                head[0] == 0x50.toByte() && head[1] == 0x4B.toByte() &&
                    (head[2] == 0x03.toByte() || head[2] == 0x05.toByte() || head[2] == 0x07.toByte()) &&
                    (head[3] == 0x04.toByte() || head[3] == 0x06.toByte() || head[3] == 0x08.toByte())
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Adds every safe `.md` entry of [zip] to [target]; existing names are kept. */
    fun importZip(zip: File, target: File): ImportResult {
        if (!target.exists()) target.mkdirs()
        val imported = ArrayList<String>()
        val skipped = ArrayList<String>()
        var total = 0L
        try {
            ZipInputStream(BufferedInputStream(FileInputStream(zip))).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    val name = entry.name
                    if (entry.isDirectory || !name.endsWith(".md", ignoreCase = true)) {
                        input.closeEntry()
                        continue
                    }
                    if (!isSafeEntryName(name)) {
                        skipped += name
                        input.closeEntry()
                        continue
                    }
                    val bytes = readCapped(input, MAX_ENTRY_BYTES)
                    if (bytes == null) {
                        skipped += name
                        input.closeEntry()
                        continue
                    }
                    total += bytes.size
                    if (total > MAX_TOTAL_BYTES) {
                        skipped += name
                        break
                    }
                    val text = String(bytes, Charsets.UTF_8)
                    imported += writeImported(target, name, text)
                    input.closeEntry()
                }
            }
        } catch (_: Exception) {
            skipped += zip.name
        }
        return ImportResult(imported, skipped)
    }

    /** Adds one plain `.md` file; [fallbackTitle] names it when the file has no heading. */
    fun importMarkdown(file: File, target: File, fallbackTitle: String? = null): ImportResult {
        val bytes = try {
            FileInputStream(file).use { readCapped(it, MAX_ENTRY_BYTES) }
        } catch (_: Exception) {
            null
        } ?: return ImportResult(skipped = listOf(file.name))
        val text = String(bytes, Charsets.UTF_8)
        val suggested = fallbackTitle ?: file.name.removeSuffix(".md")
        return ImportResult(imported = listOf(writeImported(target, "$suggested.md", text)))
    }

    fun importMarkdownText(text: String, suggestedTitle: String, target: File): ImportResult {
        if (!target.exists()) target.mkdirs()
        return ImportResult(imported = listOf(writeImported(target, "$suggestedTitle.md", text)))
    }

    // ------------------------------------------------------------------ helpers

    /**
     * True when an entry name stays inside the vault.
     *
     * Traversal, absolute paths, drive letters and control characters are
     * refused; characters that are merely unwritable on some filesystem (`:`,
     * `*`, `?`) are not traversal and are sanitised by [writeImported] instead,
     * so a ZIP made on Windows still imports.
     */
    fun isSafeEntryName(name: String): Boolean {
        val normalized = name.replace('\\', '/').trim()
        if (normalized.isEmpty() || normalized.length > VaultStore.MAX_PATH_CHARS) return false
        if (normalized.startsWith("/")) return false
        if (normalized.length > 1 && normalized[1] == ':') return false
        if (normalized.any { it.code in 0..31 || it.code == 127 }) return false
        val segments = normalized.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty() || segments.size > VaultStore.MAX_DEPTH) return false
        return segments.none { it == "." || it == ".." }
    }

    /**
     * Writes [text] at [entryPath] below [target], creating parent folders.
     * The name is sanitised per segment and de-duplicated with `-2`, `-3`, …
     */
    private fun writeImported(target: File, entryPath: String, text: String): String {
        val segments = entryPath.replace('\\', '/').split('/').filter { it.isNotEmpty() }
        val rawName = segments.lastOrNull() ?: "Imported.md"
        val stem = rawName.removeSuffix(".md").removeSuffix(".MD")
        val cleanName = VaultStore.sanitizeFileStem(stem.ifBlank { "Imported" })
        val folderSegments = segments.dropLast(1).map { VaultStore.sanitizeFileStem(it) }
            .filter { it.isNotBlank() && it != "Untitled" }
        val folderPath = folderSegments.joinToString("/")
        val folder = if (folderPath.isEmpty()) target else File(target, folderPath)
        folder.mkdirs()

        var candidate = "$cleanName.md"
        var counter = 2
        while (File(folder, candidate).exists()) {
            candidate = "$cleanName-$counter.md"
            counter++
        }
        File(folder, candidate).writeText(text, Charsets.UTF_8)
        return if (folderPath.isEmpty()) candidate else "$folderPath/$candidate"
    }

    private fun readCapped(input: InputStream, cap: Long): ByteArray? {
        val buffer = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > cap) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
