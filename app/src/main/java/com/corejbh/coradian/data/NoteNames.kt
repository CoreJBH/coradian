package com.corejbh.coradian.data

import com.corejbh.coradian.markdown.WikiLinks

/**
 * Which note a `[[link]]` means, for a vault as it is or as it would be.
 *
 * The rule is the one [LinkIndex][com.corejbh.coradian.graph.LinkIndex] draws the graph by:
 * the full path, then the title, then the file name, and the first note wins. Notes are known
 * by their place in the list, so the same note can be followed from one state of the vault to
 * another in which it has a new name and a new folder.
 */
class NoteNames(private val named: List<Named>) {

    data class Named(val path: String, val title: String)

    private val byPath = HashMap<String, Int>()
    private val byTitle = HashMap<String, Int>()
    private val byFile = HashMap<String, Int>()

    init {
        named.forEachIndexed { index, note ->
            byPath.putIfAbsent(NoteKeys.pathKey(note.path), index)
            byTitle.putIfAbsent(NoteKeys.normalize(note.title), index)
            byFile.putIfAbsent(NoteKeys.fileKey(note.path.substringAfterLast('/')), index)
        }
    }

    /** The place of the note [target] means, or null when there is none. */
    fun of(target: String): Int? {
        val key = NoteKeys.normalize(target)
        return byPath[NoteKeys.pathKey(target)] ?: byTitle[key] ?: byFile[key.replace('-', ' ').replace('_', ' ')]
    }

    fun linksIn(content: String): Set<Int> = WikiLinks.targetsIn(content).mapNotNullTo(HashSet()) { of(it) }

    /**
     * What to write between the brackets to mean the note at [index]: its title where that
     * is enough, its path where another note has the same title, or null where neither works.
     */
    fun linkTo(index: Int): String? = named[index].let { listOf(it.title, it.path.removeSuffix(".md")) }
        .firstOrNull { name -> name.none { it in "[]|\n" } && of(name) == index }

    companion object {
        fun of(notes: List<Note>) = NoteNames(notes.map { Named(it.path, it.title) })

        private val LINK = Regex("""\[\[([^\[\]\n|]{1,160})(\|[^\[\]\n]{1,160})?]]""")

        /** What stands in each link of [content], in order, the same one as often as it is there. */
        fun targets(content: String): List<String> = LINK.findAll(content).map { it.groupValues[1].trim() }.toList()

        /**
         * [content] with every link that would mean another note, or none, written anew.
         *
         * [meant] says which note a link stands for, asked once for each link in order, and [now] is the vault it will stand in.
         * A link that still arrives is not touched, so a text changes only where it has to.
         */
        fun relink(content: String, now: NoteNames, meant: (String) -> Int?): String =
            LINK.replace(content) { match ->
                val target = match.groupValues[1].trim()
                val note = meant(target)
                if (note == null || now.of(target) == note) return@replace match.value
                now.linkTo(note)?.let { "[[$it${match.groupValues[2]}]]" } ?: match.value
            }
    }
}
