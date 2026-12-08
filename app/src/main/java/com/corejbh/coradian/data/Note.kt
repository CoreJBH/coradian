package com.corejbh.coradian.data

import com.corejbh.coradian.markdown.WikiLinks

/**
 * One note, as it exists on disk.
 *
 * [path] is the note's identity: a vault-relative, `/`-separated path like
 * `메모/주간회의.md`. A note is renamed by renaming its file, moved by moving it
 * between folders, and nothing else in the app (no database, no id counter) can
 * point at a note that is not there. [title] is what the first Markdown heading
 * of the file says, or the file name when the note has no heading.
 */
data class Note(
    val path: String,
    val title: String,
    val content: String,
    val modifiedAt: Long,
    val sizeBytes: Long
) {
    /** File name without the `.md` suffix; the key links resolve against. */
    val id: String get() = path.removeSuffix(".md").removeSuffix(".MD")

    /** Vault-relative folder holding this note, or "" for the vault root. */
    val folder: String get() = path.substringBeforeLast('/', "")

    /** File name with its extension. */
    val fileName: String get() = path.substringAfterLast('/')

    val tags: List<String> get() = WikiLinks.tagsIn(content)

    /** Word count for the editor footer; runs of whitespace do not count. */
    val wordCount: Int get() = content.trim().takeIf { it.isNotEmpty() }?.split(Regex("\\s+"))?.size ?: 0
}

/**
 * How a note is found by a `[[WikiLink]]`.
 *
 * Two keys are derived for every note, both lowercase with collapsed spaces:
 * the title (what the heading says) and the file stem (with `-`/`_` read as
 * spaces). A link resolves when it matches either, so `[[Markdown Syntax]]`
 * reaches both `Markdown Syntax.md` and `Markdown-Syntax.md`, and a rename that
 * changes only the heading does not strand every inbound link. A link may also
 * name a folder (`[[Projects/Alpha]]`) and is then matched on the full path
 * first, so two notes with the same title stay distinguishable.
 */
object NoteKeys {
    fun normalize(raw: String): String = raw.trim().lowercase().replace(Regex("\\s+"), " ")

    fun fileKey(path: String): String {
        val stem = path.removeSuffix(".md").removeSuffix(".MD")
        return normalize(stem.replace('-', ' ').replace('_', ' '))
    }

    /** Full relative path without its extension, normalised. */
    fun pathKey(path: String): String = normalize(path.removeSuffix(".md").removeSuffix(".MD"))
}
