package com.corejbh.coradian.ai

import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteHit
import com.corejbh.coradian.data.NoteSearch

/**
 * What the vault knows about the question, looked up before the model writes a word.
 *
 * A 2B model on a phone does not reliably decide to search, so the search runs first and
 * its result travels with the question. The result is one of three things, and the model
 * has to be told which: until v1.1.13 it was told "these notes were found for this
 * question" also when none was, and then refused to say what a bitcoin is because the
 * vault did not have it.
 *
 * The budgets are in characters and small on purpose: each character is read by the phone
 * before the answer starts.
 */
sealed interface VaultContext {

    /** Notes that share words with the question, each cut to the part that does. */
    data class Found(val notes: String) : VaultContext

    /** Nothing matched. Asked about the notes themselves, the names say what a word search cannot. */
    data class NoMatch(val names: String) : VaultContext

    /** Nothing matched, and the question does not ask for notes: there is nothing to say. */
    data object Nothing : VaultContext

    /** There are no notes at all. */
    data object EmptyVault : VaultContext

    companion object {

        /**
         * Characters of note text offered for one question. A phone reads about forty of them
         * in a second (measured: 33 tokens, with Qwen3.5 2B), and the person can open the note
         * itself long before that. The model can still read all of it with `read_note`.
         */
        const val DEFAULT_BUDGET = 600

        /** Notes whose text is shown. */
        const val MAX_NOTES = 3

        /** Names listed when nothing matched. */
        const val MAX_TITLES = 10

        /**
         * Below this score a hit is not evidence. It keeps a single shared word
         * from dragging an unrelated note into the answer.
         */
        const val MIN_SCORE = 250.0

        /** One note's share of the budget never exceeds this. */
        const val MAX_NOTE_CHARS = 1600

        /** Less than this of a note is not worth showing; fewer notes are shown instead. */
        const val MIN_NOTE_CHARS = 200

        /** Stands under the names when there was no room for the text. */
        const val NAMES_ONLY = "(Too long to show here. Call read_note with one of these paths.)"

        /** Names listed as a hint, at most this many characters of them. */
        const val MAX_TITLE_CHARS = 250

        /**
         * [query] is what [hits] were looked up with; it also decides which part is shown.
         * [written] says when a note was last changed, for "what did I write yesterday".
         */
        fun build(
            query: String,
            hits: List<NoteHit>,
            notes: List<Note>,
            budgetChars: Int = DEFAULT_BUDGET,
            written: (Note) -> String = { "" }
        ): VaultContext {
            if (notes.isEmpty()) return EmptyVault
            val matched = evidence(hits)
            if (matched.isEmpty()) {
                // Names help a question about notes, and only make every other one wait.
                return if (NoteSearch.aboutNotes(query)) NoMatch(names(notes, MAX_TITLE_CHARS, written)) else Nothing
            }
            if (budgetChars < MIN_NOTE_CHARS) {
                // No room for text, but they did match: say which, and how to see them.
                return Found(matched.take(MAX_NOTES).joinToString("\n") { "### ${it.note.path}" } + "\n" + NAMES_ONLY)
            }
            // The best notes, as many as can be shown in a useful length. What a short
            // note leaves over goes to the ones after it.
            val shown = matched.take(minOf(MAX_NOTES, maxOf(1, budgetChars / MIN_NOTE_CHARS)))
            var left = budgetChars
            val blocks = shown.mapIndexed { index, hit ->
                val title = "### ${hit.note.path}\n"
                val room = left / (shown.size - index) - title.length - 2
                val block = title + NotePassage.pick(hit.note.content, query, minOf(MAX_NOTE_CHARS, room))
                left -= block.length + 2
                block
            }
            return Found(blocks.joinToString("\n\n"))
        }

        /** The hits strong enough to show, best first. */
        fun evidence(hits: List<NoteHit>): List<NoteHit> =
            hits.filter { it.score >= MIN_SCORE }.distinctBy { it.note.path }

        /** The newest notes by path and by when they were [written], as many as [cap] characters hold. */
        private fun names(notes: List<Note>, cap: Int, written: (Note) -> String): String {
            val listed = ArrayList<String>()
            var used = 0
            for (note in notes.sortedByDescending { it.modifiedAt }) {
                val name = note.path + written(note).let { if (it.isEmpty()) "" else " ($it)" }
                if (listed.size >= MAX_TITLES || used + name.length + 2 > cap) break
                listed += name
                used += name.length + 2
            }
            if (listed.isEmpty()) return ""
            val more = notes.size - listed.size
            return listed.joinToString(", ") + if (more > 0) " (and $more more)" else ""
        }
    }
}
