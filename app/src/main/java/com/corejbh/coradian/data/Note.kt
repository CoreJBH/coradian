package com.corejbh.coradian.data

import com.corejbh.coradian.markdown.WikiLinks

/**
 * One note, as it exists on disk.
 *
 * The file name is the identity: a note is renamed by renaming its file, and
 * nothing else in the app (no database, no id counter) can point at a note that
 * is not there. [title] is what the first Markdown heading of the file says, or
 * the file name when the note has no heading.
 */
data class Note(
    val fileName: String,
    val title: String,
    val content: String,
    val modifiedAt: Long,
    val sizeBytes: Long
) {
    /** File name without the `.md` suffix; the key links resolve against. */
    val id: String get() = fileName.removeSuffix(".md")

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
 * changes only the heading does not strand every inbound link.
 */
object NoteKeys {
    fun normalize(raw: String): String = raw.trim().lowercase().replace(Regex("\\s+"), " ")

    fun fileKey(fileName: String): String =
        normalize(fileName.removeSuffix(".md").replace('-', ' ').replace('_', ' '))
}
