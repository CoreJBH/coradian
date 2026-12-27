package com.corejbh.coradian.data

/**
 * Notes that say nearly the same.
 *
 * This is counting, not judging, so no model is asked: two notes are twins when most runs of
 * [SHINGLE] letters of the one also stand in the other. It takes a moment for the whole vault
 * and never invents a likeness.
 */
object Twins {

    /**
     * Groups of two or more near-identical notes, each newest first.
     *
     * Notes that already link to one another are left out: someone has seen that they belong
     * together. Only the newest [MAX_NOTES] are compared.
     */
    fun find(notes: List<Note>): List<List<Note>> {
        val candidates = notes.take(MAX_NOTES).mapNotNull { note ->
            shingles(note).takeIf { it.size >= MIN_SHINGLES }?.let { note to it }
        }
        val names = NoteNames.of(notes)
        val at = notes.withIndex().associate { (index, note) -> note.path to index }
        val linked = notes.map { note -> names.linksIn(note.content) }
        // Each note points to the one it was found alike with; the root names the group.
        val root = IntArray(candidates.size) { it }
        fun rootOf(index: Int): Int {
            var here = index
            while (root[here] != here) here = root[here]
            return here
        }
        for (a in candidates.indices) {
            for (b in a + 1 until candidates.size) {
                val (one, ofOne) = candidates[a]
                val (other, ofOther) = candidates[b]
                if (!alike(ofOne, ofOther)) continue
                val first = at.getValue(one.path)
                val second = at.getValue(other.path)
                if (second in linked[first] && first in linked[second]) continue
                val from = rootOf(a)
                val to = rootOf(b)
                if (from != to) root[maxOf(from, to)] = minOf(from, to)
            }
        }
        return candidates.indices.groupBy(::rootOf).values
            .filter { it.size > 1 }
            .map { group -> group.map { candidates[it].first }.take(MAX_GROUP) }
    }

    private fun alike(one: Set<Int>, other: Set<Int>): Boolean {
        val small = if (one.size <= other.size) one else other
        val large = if (small === one) other else one
        // Even if all of the shorter one were in the longer, it would not be enough.
        if (small.size < large.size * MIN_ALIKE) return false
        val shared = small.count { it in large }
        return shared >= (small.size + large.size - shared) * MIN_ALIKE
    }

    private fun shingles(note: Note): Set<Int> {
        val lines = note.content.lineSequence()
        val text = NoteSearch.squash(lines.filterNot { it.trimStart().startsWith("# ") }.joinToString("\n").take(MAX_CHARS))
        if (text.length < SHINGLE) return emptySet()
        return (0..text.length - SHINGLE).mapTo(HashSet()) { text.substring(it, it + SHINGLE).hashCode() }
    }

    const val SHINGLE = 4
    const val MIN_SHINGLES = 25
    const val MIN_ALIKE = 0.7
    const val MAX_CHARS = 4000
    const val MAX_NOTES = 1000
    const val MAX_GROUP = 5
}
