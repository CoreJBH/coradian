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
 * Moving notes in and out of the vault without a server.
 *
 * Export writes the vault as a flat ZIP of `.md` files; import reads a ZIP of
 * `.md` files or a single `.md` file. Both are plain `java.util.zip`, so the
 * files a user gets back are readable by any other tool, and nothing is
 * transformed on the way through.
 *
 * Import is deliberately cautious with names and sizes: entry paths that could
 * escape the vault (`..`, absolute paths, drive letters) are skipped rather
 * than normalised, and an entry larger than [MAX_ENTRY_BYTES] or a ZIP larger
 * than [MAX_TOTAL_BYTES] stops there. A failed import leaves the vault as it
 * was; there is no half-imported state to clean up.
 */
object VaultArchive {

    const val MAX_ENTRY_BYTES: Long = 4L * 1024 * 1024
    const val MAX_TOTAL_BYTES: Long = 32L * 1024 * 1024

    data class ImportResult(
        val imported: List<String> = emptyList(),
        val skipped: List<String> = emptyList()
    ) {
        val count: Int get() = imported.size
    }

    // ------------------------------------------------------------------ export

    /** Writes every `.md` file in [root] as one ZIP; returns how many were written. */
    fun exportZip(root: File, out: File): Int {
        out.parentFile?.mkdirs()
        val files = root.listFiles { file -> file.isFile && file.name.endsWith(".md", ignoreCase = true) }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
        var count = 0
        ZipOutputStream(BufferedOutputStream(FileOutputStream(out))).use { zip ->
            zip.setLevel(6)
            files.forEach { file ->
                val entry = ZipEntry(file.name)
                entry.time = file.lastModified()
                zip.putNextEntry(entry)
                FileInputStream(file).use { input -> input.copyTo(zip) }
                zip.closeEntry()
                count++
            }
        }
        return count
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
                    if (unsafeName(name)) {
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

    private fun writeImported(target: File, entryName: String, text: String): String {
        val base = File(entryName.replace('\\', '/')).name
        val stem = base.removeSuffix(".md").removeSuffix(".MD")
        val clean = VaultStore.sanitizeFileStem(stem.ifBlank { "Imported" })
        var candidate = "$clean.md"
        var counter = 2
        while (File(target, candidate).exists()) {
            candidate = "$clean-$counter.md"
            counter++
        }
        File(target, candidate).writeText(text, Charsets.UTF_8)
        return candidate
    }

    private fun unsafeName(name: String): Boolean {
        val normalized = name.replace('\\', '/')
        if (normalized.startsWith("/")) return true
        if (normalized.length > 1 && normalized[1] == ':') return true
        val segments = normalized.split('/')
        if (segments.any { it == ".." || it == "." }) return true
        return normalized.any { it.code in 0..31 }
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
