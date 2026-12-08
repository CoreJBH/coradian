package com.corejbh.coradian.ai

import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteHit

/**
 * What the vault knows about the question, written into the prompt before the
 * model writes a word.
 *
 * v1.1.2 told the model only how many notes there were, so a 2B model answered
 * "회사 비밀번호좀" from its imagination — it never called `search_notes` and had
 * nothing to ground a sentence in. Here the search runs first, on the phone,
 * and its result travels with the question: the top few notes by path and
 * content, and the rest of the vault as a list of names the model can ask for
 * with `read_note`.
 *
 * The budget is in characters and small on purpose. `n_ctx` is 4096 and
 * [AiEngine.MAX_NEW_TOKENS] holds 1024 of it, so a page of notes plus the
 * chat template has to leave room for the answer. [AiEngine] measures the
 * prompt with the model's own tokenizer and shrinks [budgetChars] when it does
 * not fit, so these numbers are a starting point, not a promise.
 */
object VaultContext {

    /** Characters of note text offered for one question when the context allows. */
    const val DEFAULT_BUDGET = 3000

    /** Notes whose text is shown; the rest are only listed by path. */
    const val MAX_NOTES = 3

    /** Paths listed as "also in the vault". */
    const val MAX_TITLES = 30

    /**
     * Below this score a hit is not evidence. It keeps a single shared word
     * from dragging an unrelated note into the answer.
     */
    const val MIN_SCORE = 250.0

    /** One note's share of the budget never exceeds this. */
    const val MAX_NOTE_CHARS = 1600

    /** A stub shorter than this is not worth showing at all. */
    const val MIN_NOTE_CHARS = 160

    /** Paths listed as a hint, at most this many characters of them. */
    const val MAX_TITLE_CHARS = 900

    /**
     * The block to append to [Prompt.system], or "" when there is nothing to
     * say (an empty vault, or a query that matched nothing).
     */
    fun build(
        hits: List<NoteHit>,
        notes: List<Note>,
        budgetChars: Int = DEFAULT_BUDGET
    ): String {
        if (budgetChars <= 0) return ""
        val matched = hits
            .filter { it.score >= MIN_SCORE }
            .distinctBy { it.note.path }
            .take(MAX_NOTES)

        val shownPaths = matched.map { it.note.path }.toSet()
        // The listing may not eat the budget the excerpts need: at most half of
        // it, and never more than the cap that keeps a big vault compact.
        val cap = minOf(MAX_TITLE_CHARS, budgetChars / 2)
        val listing = pathList(notes.filter { it.path !in shownPaths }, cap)

        val header = "A search of the vault already ran for this question. " +
            "These notes matched; their paths and contents follow.\n"
        val excerptBudget = budgetChars - header.length - listing.length - 64
        val perNote = if (matched.isEmpty()) 0 else minOf(MAX_NOTE_CHARS, excerptBudget / matched.size)

        // A budget too small for a note's text is better spent on names: the
        // model can then read one with `read_note` instead of being told that
        // something matched and shown nothing.
        if (matched.isEmpty() || perNote < MIN_NOTE_CHARS) {
            return pathList(notes, cap)
        }

        val body = buildString {
            matched.forEach { hit ->
                append("### ").append(hit.note.path).append('\n')
                append(trim(hit.note.content, perNote)).append("\n\n")
            }
        }.trimEnd()

        val parts = listOfNotNull(
            header.trimEnd().takeIf { it.isNotEmpty() },
            body.takeIf { it.isNotEmpty() },
            listing.takeIf { it.isNotEmpty() }
        )
        return parts.joinToString("\n\n")
    }

    /**
     * The rest of the vault as paths, in the order the repository lists them
     * (newest first), capped so a large vault still leaves room for content.
     */
    private fun pathList(notes: List<Note>, cap: Int): String {
        if (notes.isEmpty() || cap <= 0) return ""
        val listed = ArrayList<String>()
        var used = 0
        for (note in notes) {
            if (listed.size >= MAX_TITLES) break
            if (used + note.path.length + 2 > cap) break
            listed += note.path
            used += note.path.length + 2
        }
        if (listed.isEmpty()) return ""
        val more = notes.size - listed.size
        val tail = if (more > 0) " (and $more more)" else ""
        return "Also in the vault$tail: " + listed.joinToString(", ")
    }

    /** [text] cut to [limit] characters on a line boundary, marked with an ellipsis. */
    private fun trim(text: String, limit: Int): String {
        if (limit <= 0) return ""
        if (text.length <= limit) return text.trimEnd()
        val cut = text.take(limit)
        val boundary = cut.lastIndexOf('\n')
        val kept = if (boundary >= limit / 2) cut.substring(0, boundary) else cut
        return kept.trimEnd() + "\n… (truncated)"
    }
}
