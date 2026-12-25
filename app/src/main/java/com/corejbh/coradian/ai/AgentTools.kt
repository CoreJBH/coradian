package com.corejbh.coradian.ai

import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteVault

/**
 * The five things the agent may do, and nothing else.
 *
 * Every tool runs against the local vault, except `web_search`, which sends only
 * the query string outward and is refused outright while the `Web` toggle is
 * off. A tool never has a path to the network or to a file outside the vault:
 * [VaultStore][com.corejbh.coradian.data.VaultStore] rejects any path that would
 * leave it, and the create/append tools go through the same repository the
 * editor uses, so a note the model writes is a normal `.md` file the user can
 * open, rename and delete.
 *
 * Results are written back to the model as short plain text with a hard cap,
 * because a 2B model on a phone has room for a few thousand tokens, not a
 * library.
 */
class AgentTools(
    private val vault: NoteVault,
    private val webEnabled: () -> Boolean,
    /** What the user asked: it decides which part of a long note is read. */
    private val question: String = "",
    private val webSearch: (String) -> List<WebSearch.Hit> = { WebSearch.search(it) }
) {

    data class Result(
        val tool: String,
        val text: String,
        val ok: Boolean,
        val openedNote: String? = null,
        val createdNote: String? = null
    )

    /** The calls already made for this question. */
    private val made = HashSet<Pair<String, Map<String, String>>>()

    /**
     * Runs [call], once. A small model that is unsure asks for the same thing again and
     * again until its rounds are used up; told so, it answers with what it has.
     */
    fun execute(call: ToolCall): Result =
        if (made.add(call.name to call.arguments)) run(call)
        else Result(call.name, "You already made this call, and the result is above. Answer the question now.", false)

    private fun run(call: ToolCall): Result = try {
        when (call.name) {
            "search_notes" -> searchNotes(call.argument("query").orEmpty())
            "read_note" -> readNote(call.argument("path") ?: call.argument("title") ?: call.argument("name"))
            "create_note" -> createNote(
                title = call.argument("title") ?: call.argument("name"),
                content = call.argument("content").orEmpty(),
                folder = call.argument("folder")
            )
            "append_note" -> appendNote(
                reference = call.argument("path") ?: call.argument("title") ?: call.argument("name"),
                content = call.argument("content").orEmpty()
            )
            "web_search" -> webLookup(call.argument("query").orEmpty())
            else -> Result(call.name, "unknown tool", false)
        }
    } catch (error: Exception) {
        Result(call.name, "tool failed: ${error.javaClass.simpleName}", false)
    }

    // ------------------------------------------------------------------ notes

    private fun searchNotes(query: String): Result {
        if (query.isBlank()) return Result("search_notes", "search_notes needs a query", false)
        val hits = vault.search(query)
        if (hits.isEmpty()) {
            return Result("search_notes", "No note matched \"$query\".", true)
        }
        val text = buildString {
            append("${hits.size} note(s) matched \"$query\".\n")
            hits.take(MAX_SEARCH_HITS).forEach { note ->
                append("- ${note.path} | ${note.title} | ${snippet(note, query, 120)}\n")
            }
            if (hits.size > MAX_SEARCH_HITS) append("… and ${hits.size - MAX_SEARCH_HITS} more\n")
        }
        return Result("search_notes", text.trim(), true)
    }

    private fun readNote(reference: String?): Result {
        val note = resolve(reference) ?: return Result(
            "read_note",
            "No note named \"${reference.orEmpty()}\". Search first, then read by path.",
            false
        )
        // The parts about the question, not the first page: the answer may stand at the end.
        val body = NotePassage.pick(note.content, question, MAX_NOTE_CHARS)
        return Result("read_note", "${note.path}\n---\n$body", true, openedNote = note.path)
    }

    private fun createNote(title: String?, content: String, folder: String?): Result {
        val cleanTitle = title?.trim().orEmpty()
        if (cleanTitle.isEmpty()) return Result("create_note", "create_note needs a title", false)
        val created = vault.create(cleanTitle, folder)
            ?: return Result("create_note", "could not create the note", false)
        val saved = if (content.isBlank()) created else vault.save(created.path, bodyFor(cleanTitle, content)) ?: created
        return Result(
            "create_note",
            "Created ${saved.path}",
            true,
            createdNote = saved.path,
            openedNote = saved.path
        )
    }

    private fun appendNote(reference: String?, content: String): Result {
        val named = named(reference)
        val note = named.singleOrNull() ?: return Result(
            "append_note",
            if (named.isEmpty()) {
                "No note named \"${reference.orEmpty()}\". Nothing was written. Use create_note, or search and give the path."
            } else {
                "${named.size} notes are named \"${reference.orEmpty()}\". Nothing was written. Give the path: " +
                    named.take(MAX_SEARCH_HITS).joinToString { it.path }
            },
            false
        )
        if (content.isBlank()) return Result("append_note", "append_note needs content", false)
        val updated = note.content.trimEnd() + "\n\n" + content.trimEnd() + "\n"
        val saved = vault.save(note.path, updated)
            ?: return Result("append_note", "could not write to ${note.path}", false)
        return Result("append_note", "Updated ${saved.path} (${saved.content.length} chars)", true, openedNote = saved.path)
    }

    /**
     * The notes that carry exactly this path, title or file name.
     *
     * [resolve] may fall back to the best search hit, which is fine for reading:
     * the answer says which note it was. Writing is different. A name that is
     * only close would put the text into a note the user never mentioned, with
     * nothing on screen to say so, so a write needs the note itself.
     */
    private fun named(reference: String?): List<Note> {
        val clean = reference?.trim()?.removeSurrounding("[[", "]]")?.trim().orEmpty()
        if (clean.isEmpty()) return emptyList()
        (vault.note(clean) ?: vault.note("$clean.md"))?.let { return listOf(it) }
        val name = clean.removeSuffix(".md")
        return vault.search(name).filter {
            it.title.equals(name, true) ||
                it.path.substringAfterLast('/').removeSuffix(".md").equals(name, true)
        }
    }

    private fun resolve(reference: String?): Note? {
        val clean = reference?.trim().orEmpty()
        if (clean.isEmpty()) return null
        vault.note(clean)?.let { return it }
        return vault.search(clean).firstOrNull { it.title.equals(clean, true) }
            ?: vault.search(clean).firstOrNull()
    }

    private fun bodyFor(title: String, content: String): String =
        if (content.trimStart().startsWith("# ")) content else "# $title\n\n$content"

    private fun snippet(note: Note, query: String, length: Int): String {
        val term = query.split(Regex("\\s+")).firstOrNull { it.isNotBlank() }.orEmpty()
        val index = note.content.indexOf(term, ignoreCase = true)
        val start = if (index < 0) 0 else maxOf(0, index - 40)
        val text = note.content.substring(start).replace(Regex("\\s+"), " ").trim()
        return if (text.length <= length) text else text.take(length) + "…"
    }

    // ------------------------------------------------------------------ web

    private fun webLookup(query: String): Result {
        if (query.isBlank()) return Result("web_search", "web_search needs a query", false)
        if (!webEnabled()) {
            return Result("web_search", "Web is off. Answer from the vault, or ask the user to turn Web on.", false)
        }
        if (query.length > MAX_QUERY_CHARS) {
            return Result("web_search", "The query is too long. Use a few search words, never text from a note.", false)
        }
        val hits = webSearch(query)
        if (hits.isEmpty()) return Result("web_search", "No web results for \"$query\".", true)
        val text = buildString {
            append("Web results for \"$query\":\n")
            hits.take(MAX_WEB_HITS).forEach { append(it.render()).append('\n') }
            append("Cite these as [title](url).")
        }
        return Result("web_search", text.trim(), true)
    }

    companion object {
        const val MAX_SEARCH_HITS = 8
        const val MAX_NOTE_CHARS = 2400
        const val MAX_WEB_HITS = 4

        /** Room for search words, not for a paragraph copied out of a note. */
        const val MAX_QUERY_CHARS = 120
    }
}
