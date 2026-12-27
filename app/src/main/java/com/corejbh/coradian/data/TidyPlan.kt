package com.corejbh.coradian.data

import com.corejbh.coradian.markdown.WikiLinks

/** What a person picked for one note. */
data class TidyEdit(
    val path: String,
    val title: String? = null,
    val folder: String? = null,
    val tags: List<String> = emptyList()
)

/** One file, before and after. A note that is only moved has the same text in both. */
data class TidyChange(
    val from: String,
    val to: String,
    val before: String,
    val after: String,
    val modifiedAt: Long
)

/**
 * Everything the picked suggestions do to the vault, worked out before a file is touched.
 *
 * The plan is what makes one undo possible: it holds each changed file as it was. There is no
 * way to say "delete" in it, so tidying cannot lose a note, whatever a model suggested.
 *
 * A link follows its note. When a note gets another title or folder, the `[[links]]` in other
 * notes that would no longer arrive are rewritten, and those files are in the plan too.
 */
object TidyPlan {

    /**
     * @param twins groups of near-identical notes to link to one another, as paths
     * @param seeAlso the word before those links, in the app's language
     */
    fun make(
        notes: List<Note>,
        edits: List<TidyEdit>,
        twins: List<List<String>> = emptyList(),
        seeAlso: String = "See also"
    ): List<TidyChange> {
        val edit = edits.associateBy { it.path }
        // Every name in use now stays taken, so that no step can land on another's file.
        val taken = notes.mapTo(HashSet()) { it.path.lowercase() }
        val named = notes.map { note ->
            val wanted = edit[note.path]
            val title = wanted?.title?.trim()?.takeIf { it.isNotEmpty() && it != note.title }
            val folder = wanted?.folder?.let(VaultStore::normalizedFolder)?.takeIf { it != note.folder }
            NoteNames.Named(
                path = if (title == null && folder == null) note.path
                else free(title?.let(VaultStore::sanitizeFileStem) ?: note.fileName.dropLast(EXTENSION), folder ?: note.folder, note.path, taken),
                title = title ?: note.title
            )
        }
        val now = NoteNames(named)
        val was = NoteNames.of(notes)
        val at = notes.withIndex().associate { (index, note) -> note.path to index }
        val groups = twins.map { group -> group.mapNotNull(at::get).distinct() }.filter { it.size > 1 }

        return notes.mapIndexedNotNull { index, note ->
            var text = note.content
            if (named[index].title != note.title) text = replaceTitleHeading(text, named[index].title)
            text = NoteNames.relink(text, now) { was.of(it) }
            val links = groups.filter { index in it }.flatten().distinct()
                .filter { it != index && it !in now.linksIn(text) }
                .mapNotNull { now.linkTo(it) }
            if (links.isNotEmpty()) text = under(text, "$seeAlso: " + links.joinToString(" · ") { "[[$it]]" })
            text = tagged(text, edit[note.path]?.tags.orEmpty())
            if (text == note.content && named[index].path == note.path) null
            else TidyChange(note.path, named[index].path, note.content, text, note.modifiedAt)
        }
    }

    private fun free(stem: String, folder: String, own: String, taken: HashSet<String>): String {
        var counter = 1
        while (true) {
            val name = if (counter == 1) "$stem.md" else "$stem-$counter.md"
            val path = if (folder.isEmpty()) name else "$folder/$name"
            if (path == own || taken.add(path.lowercase())) return path
            counter++
        }
    }

    /** [text] with [tags] at its end; unchanged where they would not count as tags there. */
    private fun tagged(text: String, tags: List<String>): String {
        val there = WikiLinks.tagsIn(text)
        val new = tags.filter { it !in there }
        if (new.isEmpty()) return text
        val result = under(text, new.joinToString(" ") { "#$it" })
        // An open code block swallows whatever comes after it.
        return if (WikiLinks.tagsIn(result).containsAll(new)) result else text
    }

    private fun under(text: String, line: String): String = text.trimEnd() + "\n\n" + line + "\n"

    private const val EXTENSION = 3
}
