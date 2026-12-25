package com.corejbh.coradian.ai

import com.corejbh.coradian.data.NoteSearch
import kotlin.math.ln

/**
 * The part of a note that is about the question.
 *
 * Until v1.1.13 the model was shown the first few hundred characters of a note. A decision
 * at the end of long minutes was found by the search and then cut off before the model saw
 * it, and the model, told to say so when the notes do not have it, said so.
 *
 * Here the note is taken apart into short pieces, each under its heading, and the pieces
 * that share the most telling words with the question are shown, in the order they stand
 * in the note. That is both a better answer and less to read.
 */
object NotePassage {

    /** About this many characters are kept together: a few sentences or list items. */
    const val PIECE_CHARS = 280

    /** Stands where a part of the note was left out. */
    const val GAP = "…"

    private data class Piece(val index: Int, val heading: String, val text: String)

    /** [content] when it fits [limit] characters, otherwise its parts closest to [query]. */
    fun pick(content: String, query: String, limit: Int): String {
        val text = content.trim()
        if (limit <= 0) return ""
        if (text.length <= limit) return text
        val pieces = pieces(text)
        val scores = score(pieces, NoteSearch.parse(query))
        val ranked = pieces.indices
            .filter { scores[it] > 0.0 }
            .sortedWith(compareByDescending<Int> { scores[it] }.thenBy { it })
        if (ranked.isEmpty()) return head(text, limit)

        // A piece of any size may be asked for, so one that is too long is cut, not skipped.
        val chosen = sortedSetOf<Int>()
        for (index in ranked) {
            val attempt = chosen + index
            if (render(pieces, attempt.sorted()).length <= limit) chosen += index
            if (chosen.isEmpty()) return head(render(pieces, listOf(index)), limit)
        }
        // Room left over goes to what follows the best piece: an answer often runs on.
        for (index in chosen.toList()) {
            val next = index + 1
            if (next < pieces.size && render(pieces, (chosen + next).sorted()).length <= limit) chosen += next
        }
        return render(pieces, chosen.toList())
    }

    private fun pieces(text: String): List<Piece> {
        val out = ArrayList<Piece>()
        var heading = ""
        val open = StringBuilder()
        fun close() {
            val body = open.toString().trim()
            if (body.isNotEmpty()) out += Piece(out.size, heading, body)
            open.setLength(0)
        }
        text.lineSequence().flatMap { split(it) }.forEach { line ->
            if (HEADING.containsMatchIn(line)) {
                close()
                heading = line.trim()
            } else {
                // A blank line ends a piece only once there is something in it worth ending.
                if (open.length + line.length > PIECE_CHARS || (line.isBlank() && open.length > PIECE_CHARS / 2)) close()
                open.append(line).append('\n')
            }
        }
        close()
        return out
    }

    /** A line too long for one piece, at the ends of its sentences. */
    private fun split(line: String): List<String> {
        if (line.length <= PIECE_CHARS) return listOf(line)
        val out = ArrayList<String>()
        var rest = line
        while (rest.length > PIECE_CHARS) {
            val window = rest.take(PIECE_CHARS)
            val end = maxOf(window.lastIndexOf(". "), window.lastIndexOf("? "), window.lastIndexOf("! "))
            val space = window.lastIndexOf(' ')
            val cut = when {
                end > PIECE_CHARS / 3 -> end + 1
                space > PIECE_CHARS / 3 -> space
                else -> PIECE_CHARS
            }
            out += rest.take(cut)
            rest = rest.drop(cut).trimStart()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }

    /**
     * How much each piece shares with the question. A word that is everywhere in the note,
     * like the name of the meeting in its own minutes, says little about where to look;
     * one that stands in a single piece says nearly everything.
     */
    private fun score(pieces: List<Piece>, query: NoteSearch.Parsed): DoubleArray {
        val squashed = pieces.map { NoteSearch.squash(it.heading + it.text) }
        val total = DoubleArray(pieces.size)
        query.terms.forEach { term ->
            // `확정했어` and `확정했다` part after the stem; its first syllables find both.
            val stem = term.variants.minByOrNull { it.length }.orEmpty().take(STEM_CHARS)
            val whole = squashed.map { piece -> term.variants.any { piece.contains(it) } }
            val part = squashed.map { piece -> stem.length == STEM_CHARS && piece.contains(stem) }
            val count = part.indices.count { whole[it] || part[it] }
            if (count == 0) return@forEach
            val rarity = ln(1.0 + pieces.size.toDouble() / count)
            pieces.indices.forEach { index ->
                total[index] += rarity * term.weight * when {
                    whole[index] -> 1.0
                    part[index] -> 0.5
                    else -> 0.0
                }
            }
        }
        return total
    }

    private fun render(pieces: List<Piece>, chosen: List<Int>): String = buildString {
        var last = -1
        var heading = ""
        chosen.forEach { index ->
            val piece = pieces[index]
            if (index != last + 1) append(GAP).append('\n')
            if (piece.heading.isNotEmpty() && piece.heading != heading) append(piece.heading).append('\n')
            append(piece.text).append('\n')
            heading = piece.heading
            last = index
        }
        if (last != pieces.lastIndex) append(GAP)
    }.trimEnd()

    private fun head(text: String, limit: Int): String {
        if (text.length <= limit) return text
        val room = limit - GAP.length - 1
        if (room <= 0) return ""
        val cut = text.take(room)
        val line = cut.lastIndexOf('\n')
        return (if (line >= room / 2) cut.substring(0, line) else cut).trimEnd() + "\n" + GAP
    }

    private const val STEM_CHARS = 2
    private val HEADING = Regex("^#{1,6} ")
}
