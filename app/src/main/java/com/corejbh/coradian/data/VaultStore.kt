package com.corejbh.coradian.data

import java.io.File

/**
 * The vault as a directory of real `.md` files.
 *
 * Every operation is a plain file operation on [root]; there is no database and
 * no cached index that could disagree with what is on disk. The class holds no
 * Android types, so its behaviour (including rename and its link rewrite) is
 * covered by JVM unit tests.
 */
class VaultStore(val root: File) {

    init {
        if (!root.exists()) root.mkdirs()
    }

    // ------------------------------------------------------------------ reading

    fun listNotes(): List<Note> =
        mdFiles()
            .mapNotNull { readFile(it) }
            .sortedWith(compareByDescending<Note> { it.modifiedAt }.thenBy { it.title.lowercase() })

    fun read(fileName: String): Note? {
        val file = fileFor(fileName) ?: return null
        if (!file.isFile) return null
        return readFile(file)
    }

    fun findByTitle(title: String): Note? {
        val key = NoteKeys.normalize(title)
        if (key.isEmpty()) return null
        return listNotes().firstOrNull { NoteKeys.normalize(it.title) == key }
            ?: listNotes().firstOrNull { NoteKeys.fileKey(it.fileName) == key }
    }

    fun existsTitle(title: String): Boolean = findByTitle(title) != null

    fun mdFiles(): List<File> =
        root.listFiles { file -> file.isFile && file.name.endsWith(".md", ignoreCase = true) }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()

    fun totalBytes(): Long = mdFiles().sumOf { it.length() }

    // ------------------------------------------------------------------ writing

    fun create(title: String, content: String): Note {
        val cleanTitle = title.trim().ifBlank { "Untitled" }
        val fileName = uniqueFileName(cleanTitle)
        val body = content.ifBlank { "# $cleanTitle\n" }
        writeAtomic(File(root, fileName), body)
        return read(fileName) ?: error("Note was written but cannot be read: $fileName")
    }

    fun save(fileName: String, content: String): Note? {
        val file = fileFor(fileName) ?: return null
        if (!file.isFile) return null
        val body = if (content.endsWith("\n")) content else content + "\n"
        writeAtomic(file, body)
        return readFile(file)
    }

    fun delete(fileName: String): Boolean {
        val file = fileFor(fileName) ?: return false
        return file.isFile && file.delete()
    }

    /**
     * Renames a note: the heading is updated to [newTitle], the file is renamed
     * to match, and every `[[old title]]` in the vault is rewritten to the new
     * title so the graph does not lose an edge to a rename.
     */
    fun rename(fileName: String, newTitle: String): Note? {
        val note = read(fileName) ?: return null
        val cleanTitle = newTitle.trim()
        if (cleanTitle.isEmpty()) return null

        val targetName = uniqueFileName(cleanTitle, excluding = fileName)
        val rewritten = replaceTitleHeading(note.content, cleanTitle)
        if (targetName != fileName) {
            val source = File(root, fileName)
            val target = File(root, targetName)
            if (!source.renameTo(target)) return null
        }
        writeAtomic(File(root, targetName), rewritten)
        rewriteInboundLinks(
            oldKeys = setOf(NoteKeys.normalize(note.title), NoteKeys.fileKey(fileName)),
            newTitle = cleanTitle,
            exceptFile = targetName
        )
        return read(targetName)
    }

    fun uniqueFileName(title: String, excluding: String? = null): String {
        val stem = sanitizeFileStem(title)
        var candidate = "$stem.md"
        var counter = 2
        while (candidate != excluding && File(root, candidate).exists()) {
            candidate = "$stem-$counter.md"
            counter++
        }
        return candidate
    }

    // ------------------------------------------------------------------ search

    /** Notes containing every whitespace-separated term of [query], case-insensitively. */
    fun search(query: String): List<Note> {
        val terms = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return listNotes()
        return listNotes().filter { note ->
            val haystack = (note.title + "\n" + note.content).lowercase()
            terms.all { haystack.contains(it) }
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun readFile(file: File): Note? = try {
        val content = file.readText(Charsets.UTF_8)
        Note(
            fileName = file.name,
            title = deriveTitle(content, file.name),
            content = content,
            modifiedAt = file.lastModified(),
            sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong()
        )
    } catch (_: Exception) {
        null
    }

    private fun writeAtomic(target: File, text: String) {
        val temp = File(target.parentFile ?: root, ".${target.name}.tmp")
        temp.writeText(text, Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            target.writeText(text, Charsets.UTF_8)
            temp.delete()
        }
    }

    private fun fileFor(fileName: String): File? {
        val simple = File(fileName).name
        if (simple != fileName) return null
        if (!simple.endsWith(".md", ignoreCase = true)) return null
        if (simple.startsWith(".")) return null
        return File(root, simple)
    }

    private fun rewriteInboundLinks(oldKeys: Set<String>, newTitle: String, exceptFile: String) {
        if (oldKeys.isEmpty()) return
        val link = Regex("""\[\[([^\[\]\n|]{1,160})(\|[^\[\]\n]{1,160})?]]""")
        mdFiles().forEach { file ->
            if (file.name == exceptFile) return@forEach
            val text = try {
                file.readText(Charsets.UTF_8)
            } catch (_: Exception) {
                return@forEach
            }
            var changed = false
            val updated = link.replace(text) { match ->
                val target = match.groupValues[1].trim()
                val key = NoteKeys.normalize(target)
                val slashKey = key.replace('-', ' ').replace('_', ' ')
                val matches = oldKeys.contains(key) || oldKeys.contains(slashKey)
                if (matches) {
                    changed = true
                    val alias = match.groupValues[2]
                    "[[$newTitle$alias]]"
                } else {
                    match.value
                }
            }
            if (changed) writeAtomic(file, updated)
        }
    }

    companion object {
        fun deriveTitle(content: String, fileName: String): String {
            var inFence = false
            for (line in content.lineSequence().take(60)) {
                val trimmed = line.trimStart()
                if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                    inFence = !inFence
                    continue
                }
                if (inFence) continue
                if (trimmed.startsWith("# ")) {
                    val title = trimmed.removePrefix("# ").trim().trimEnd('#').trim()
                    if (title.isNotEmpty()) return title
                }
            }
            return fileName.removeSuffix(".md").replace('-', ' ').replace('_', ' ').trim().ifBlank { "Untitled" }
        }

        fun sanitizeFileStem(title: String): String {
            val cleaned = title.trim()
                .replace(Regex("""[\\/:*?"<>|]"""), "-")
                .replace(Regex("""[\u0000-\u001F\u007F]"""), "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .trim('.', '-', ' ')
                .take(60)
                .trim()
                .ifBlank { "Untitled" }
            return cleaned
        }
    }
}

private fun replaceTitleHeading(content: String, title: String): String {
    val lines = content.split('\n').toMutableList()
    var inFence = false
    for (index in lines.indices) {
        val trimmed = lines[index].trimStart()
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            inFence = !inFence
            continue
        }
        if (inFence) continue
        if (trimmed.startsWith("# ")) {
            lines[index] = "# $title"
            return lines.joinToString("\n")
        }
    }
    return "# $title\n\n" + content
}
