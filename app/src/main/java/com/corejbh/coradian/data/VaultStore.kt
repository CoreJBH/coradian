package com.corejbh.coradian.data

import java.io.File

/**
 * The vault as a directory tree of real `.md` files.
 *
 * Every operation is a plain file operation on [root]; there is no database and
 * no cached index that could disagree with what is on disk. A path handed to
 * this class is always vault-relative and `/`-separated (`메모/주간회의.md`);
 * anything that would escape the root (`..`, absolute paths, drive letters,
 * control characters) is rejected rather than normalised, so a corrupt ZIP or a
 * model-generated path cannot write outside the vault.
 *
 * The class holds no Android types, so its behaviour — including folder moves
 * and the link rewrite on rename — is covered by JVM unit tests.
 */
class VaultStore(val root: File) {

    init {
        if (!root.exists()) root.mkdirs()
    }

    // ------------------------------------------------------------------ reading

    /** Every note in the vault, newest first. */
    fun listNotes(): List<Note> =
        mdFiles()
            .mapNotNull { readFile(it) }
            .sortedWith(compareByDescending<Note> { it.modifiedAt }.thenBy { it.title.lowercase() })

    fun read(path: String): Note? {
        val file = fileFor(path) ?: return null
        if (!file.isFile) return null
        return readFile(file)
    }

    fun findByTitle(title: String): Note? {
        val key = NoteKeys.normalize(title)
        if (key.isEmpty()) return null
        val notes = listNotes()
        return notes.firstOrNull { NoteKeys.pathKey(it.path) == key }
            ?: notes.firstOrNull { NoteKeys.normalize(it.title) == key }
            ?: notes.firstOrNull { NoteKeys.fileKey(it.fileName) == key }
    }

    fun existsTitle(title: String): Boolean = findByTitle(title) != null

    fun mdFiles(): List<File> = walk(root).sortedBy { it.pathTo(root).lowercase() }

    /** Every folder in the vault as a vault-relative path, parents first. */
    fun folders(): List<String> {
        val found = ArrayList<String>()
        fun visit(dir: File, prefix: String, depth: Int) {
            if (depth > MAX_DEPTH) return
            dir.listFiles()?.sortedBy { it.name.lowercase() }?.forEach { entry ->
                if (!entry.isDirectory) return@forEach
                if (entry.name.startsWith(".")) return@forEach
                val path = if (prefix.isEmpty()) entry.name else "$prefix/${entry.name}"
                found += path
                visit(entry, path, depth + 1)
            }
        }
        visit(root, "", 0)
        return found
    }

    fun totalBytes(): Long = mdFiles().sumOf { it.length() }

    // ------------------------------------------------------------------ writing

    fun create(title: String, folder: String? = null): Note {
        val cleanTitle = title.trim().ifBlank { "Untitled" }
        val targetFolder = normalizedFolder(folder)
        if (targetFolder == null) error("Invalid folder: $folder")
        val fileName = uniqueFileName(cleanTitle, targetFolder)
        val path = if (targetFolder.isEmpty()) fileName else "$targetFolder/$fileName"
        val body = "# $cleanTitle\n"
        writeAtomic(File(root, path), body)
        return read(path) ?: error("Note was written but cannot be read: $path")
    }

    fun save(path: String, content: String): Note? {
        val file = fileFor(path) ?: return null
        if (!file.isFile) return null
        val body = if (content.endsWith("\n")) content else content + "\n"
        writeAtomic(file, body)
        return readFile(file)
    }

    fun delete(path: String): Boolean {
        val file = fileFor(path) ?: return false
        return file.isFile && file.delete()
    }

    /**
     * Renames a note: the heading is updated to [newTitle], the file is renamed
     * to match inside the same folder, and every `[[old title]]` in the vault is
     * rewritten to the new title so the graph does not lose an edge to a rename.
     */
    fun rename(path: String, newTitle: String): Note? {
        val note = read(path) ?: return null
        val cleanTitle = newTitle.trim()
        if (cleanTitle.isEmpty()) return null

        val folder = note.folder
        val targetName = uniqueFileName(cleanTitle, folder, excluding = path)
        val targetPath = if (folder.isEmpty()) targetName else "$folder/$targetName"
        val rewritten = replaceTitleHeading(note.content, cleanTitle)
        if (targetPath != path) {
            val source = File(root, path)
            val target = File(root, targetPath)
            target.parentFile?.mkdirs()
            if (!source.renameTo(target)) return null
        }
        writeAtomic(File(root, targetPath), rewritten)
        rewriteInboundLinks(
            oldKeys = inboundKeys(note),
            newTitle = cleanTitle,
            exceptPath = targetPath
        )
        return read(targetPath)
    }

    /** Moves a note into [folder] ("" for the vault root), keeping its title. */
    fun move(path: String, folder: String?): Note? {
        val note = read(path) ?: return null
        val targetFolder = normalizedFolder(folder) ?: return null
        if (targetFolder == note.folder) return note
        val targetName = uniqueFileName(note.title, targetFolder, excluding = path)
        val targetPath = if (targetFolder.isEmpty()) targetName else "$targetFolder/$targetName"
        val target = File(root, targetPath)
        target.parentFile?.mkdirs()
        if (!File(root, path).renameTo(target)) return null
        return read(targetPath)
    }

    /**
     * Puts [content] at [to] in place of the note at [from], and keeps [modifiedAt], so that
     * a note which was only filed elsewhere does not jump to the top of the list.
     *
     * Never writes over another note: it fails when [to] is taken.
     */
    fun replace(from: String, to: String, content: String, modifiedAt: Long): Boolean {
        val source = fileFor(from)?.takeIf { it.isFile } ?: return false
        val target = fileFor(to) ?: return false
        if (from != to && target.exists()) return false
        return try {
            // The text first: if there is no room for it, the note is as it was.
            if (readFile(source)?.content != content) writeAtomic(source, content)
            if (from != to) {
                target.parentFile?.mkdirs()
                if (!source.renameTo(target)) return false
            }
            target.setLastModified(modifiedAt)
            true
        } catch (_: java.io.IOException) {
            false
        }
    }

    fun createFolder(path: String): Boolean {
        val clean = normalizedFolder(path) ?: return false
        if (clean.isEmpty()) return false
        val dir = File(root, clean)
        return dir.isDirectory || dir.mkdirs()
    }

    /**
     * Renames a folder and returns its new path, or null when the name is not
     * usable. Every note below the folder keeps its own name.
     */
    fun renameFolder(path: String, newName: String): String? {
        val clean = normalizedFolder(path) ?: return null
        if (clean.isEmpty()) return null
        val stem = sanitizeFileStem(newName)
        if (stem.isBlank()) return null
        val parent = clean.substringBeforeLast('/', "")
        val target = if (parent.isEmpty()) stem else "$parent/$stem"
        if (target == clean) return clean
        if (File(root, target).exists()) return null
        val source = File(root, clean)
        if (!source.isDirectory) return null
        val moved = source.renameTo(File(root, target))
        return if (moved) target else null
    }

    /** Deletes a folder only when it holds nothing; a lossy delete is explicit. */
    fun deleteFolder(path: String, recursive: Boolean = false): Boolean {
        val clean = normalizedFolder(path) ?: return false
        if (clean.isEmpty()) return false
        val dir = File(root, clean)
        if (!dir.isDirectory) return false
        return if (recursive) dir.deleteRecursively() else dir.delete()
    }

    fun uniqueFileName(title: String, folder: String = "", excluding: String? = null): String {
        val stem = sanitizeFileStem(title)
        val dir = if (folder.isEmpty()) root else File(root, folder)
        var candidate = "$stem.md"
        var counter = 2
        while (true) {
            val candidatePath = if (folder.isEmpty()) candidate else "$folder/$candidate"
            val taken = File(dir, candidate).exists()
            // The note being renamed or moved is not "taken": its own file is
            // the one about to be replaced at the same path.
            if (!taken || candidatePath == excluding) return candidate
            candidate = "$stem-$counter.md"
            counter++
        }
    }

    // ------------------------------------------------------------------ search

    /**
     * Notes matching [query], best first.
     *
     * The matching itself is [NoteSearch]: whitespace-insensitive, tolerant of
     * the Korean particle or filler a user types on the end of a word, and
     * ranked so an exact title beats a word found somewhere in a body. This is
     * the one search both the `search_notes` tool and the engine's proactive
     * context go through, so a query that finds a note in one finds it in the
     * other.
     */
    fun search(query: String): List<Note> = rankedSearch(query).map { it.note }

    /** [search], keeping the scores that ordered the result. */
    fun rankedSearch(query: String, limit: Int = Int.MAX_VALUE): List<NoteHit> =
        NoteSearch.rank(listNotes(), query, limit)

    // ------------------------------------------------------------------ helpers

    /** Turns a vault-relative path into a file inside the vault, or null. */
    fun fileFor(path: String): File? {
        val clean = normalizeRelative(path) ?: return null
        if (clean.isEmpty()) return null
        return File(root, clean)
    }

    private fun readFile(file: File): Note? = try {
        val content = file.readText(Charsets.UTF_8)
        Note(
            path = file.pathTo(root),
            title = deriveTitle(content, file.name),
            content = content,
            modifiedAt = file.lastModified(),
            sizeBytes = content.toByteArray(Charsets.UTF_8).size.toLong()
        )
    } catch (_: Exception) {
        null
    }

    private fun writeAtomic(target: File, text: String) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile ?: root, ".${target.name}.tmp")
        temp.writeText(text, Charsets.UTF_8)
        if (!temp.renameTo(target)) {
            target.writeText(text, Charsets.UTF_8)
            temp.delete()
        }
    }

    /** Keys a `[[link]]` could use to mean this note before it was renamed. */
    private fun inboundKeys(note: Note): Set<String> = setOf(
        NoteKeys.pathKey(note.path),
        NoteKeys.normalize(note.title),
        NoteKeys.fileKey(note.fileName)
    ).filter { it.isNotEmpty() }.toSet()

    private fun rewriteInboundLinks(oldKeys: Set<String>, newTitle: String, exceptPath: String) {
        if (oldKeys.isEmpty()) return
        val link = Regex("""\[\[([^\[\]\n|]{1,160})(\|[^\[\]\n]{1,160})?]]""")
        mdFiles().forEach { file ->
            if (file.pathTo(root) == exceptPath) return@forEach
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
                val matches = oldKeys.contains(key) || oldKeys.contains(slashKey) ||
                    oldKeys.contains(NoteKeys.pathKey(target))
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

    private fun walk(dir: File, depth: Int = 0): List<File> {
        if (depth > MAX_DEPTH) return emptyList()
        val entries = dir.listFiles() ?: return emptyList()
        val out = ArrayList<File>()
        entries.sortedBy { it.name.lowercase() }.forEach { entry ->
            if (entry.name.startsWith(".")) return@forEach
            if (entry.isDirectory) {
                out += walk(entry, depth + 1)
            } else if (entry.name.endsWith(".md", ignoreCase = true)) {
                out += entry
            }
        }
        return out
    }

    companion object {
        const val MAX_DEPTH = 8
        const val MAX_PATH_CHARS = 240

        /** Vault-relative normalisation; null when the path is not safe to use. */
        fun normalizeRelative(path: String): String? {
            val slashed = path.replace('\\', '/').trim()
            if (slashed.isEmpty()) return ""
            if (slashed.length > MAX_PATH_CHARS) return null
            if (slashed.startsWith("/")) return null
            if (slashed.length > 1 && slashed[1] == ':') return null
            if (slashed.any { it.code in 0..31 || it.code == 127 }) return null
            val segments = slashed.split('/').filter { it.isNotEmpty() }
            if (segments.isEmpty()) return ""
            if (segments.size > MAX_DEPTH) return null
            if (segments.any { it == "." || it == ".." }) return null
            if (segments.any { seg -> seg.length > 80 || seg.any { it in ILLEGAL } }) return null
            return segments.joinToString("/")
        }

        /** A folder path, with "" meaning the vault root; null when invalid. */
        fun normalizedFolder(folder: String?): String? {
            if (folder == null) return ""
            val clean = normalizeRelative(folder) ?: return null
            return clean
        }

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
            return fileName.removeSuffix(".md").removeSuffix(".MD").replace('-', ' ').replace('_', ' ').trim().ifBlank { "Untitled" }
        }

        fun sanitizeFileStem(title: String): String {
            val cleaned = title.trim()
                .replace(Regex("""[\\/:*?"<>|]"""), "-")
                .replace(Regex("""[\u0000-\u001F\u007F]"""), "")
                .replace(Regex("\\.[.]+$"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
                .trim('.', '-', ' ')
                .take(60)
                .trim()
                .ifBlank { "Untitled" }
            return cleaned
        }

        private val ILLEGAL = charArrayOf(':', '*', '?', '"', '<', '>', '|')
    }
}

/** Vault-relative path of this file below [root], `/`-separated. */
fun File.pathTo(root: File): String {
    val rootPath = root.absolutePath.trimEnd('/')
    val self = absolutePath
    if (!self.startsWith(rootPath)) return name
    return self.removePrefix(rootPath).trimStart('/').replace(File.separatorChar, '/')
}

internal fun replaceTitleHeading(content: String, title: String): String {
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
