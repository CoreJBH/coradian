package com.corejbh.coradian.graph

import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteKeys
import com.corejbh.coradian.markdown.WikiLinks

data class LinkEdge(val from: String, val to: String)

/**
 * The link graph of a vault: which note points at which, who points back, and
 * which `[[links]]` have no note yet.
 *
 * Ids are file stems (`Note.id`). A link resolves by note title first and by
 * file name second (see [NoteKeys]); duplicate titles resolve to the first note
 * in vault order, so the index is stable between refreshes.
 */
class LinkIndex(
    val edges: List<LinkEdge> = emptyList(),
    val backlinks: Map<String, List<String>> = emptyMap(),
    val outgoing: Map<String, List<String>> = emptyMap(),
    val dangling: Map<String, List<String>> = emptyMap()
) {
    fun backlinkCount(id: String): Int = backlinks[id]?.size ?: 0
    fun outgoingCount(id: String): Int = outgoing[id]?.size ?: 0

    companion object {
        val EMPTY = LinkIndex()

        fun build(notes: List<Note>): LinkIndex {
            if (notes.isEmpty()) return EMPTY

            val byTitle = LinkedHashMap<String, String>()
            val byPath = LinkedHashMap<String, String>()
            val byFile = LinkedHashMap<String, String>()
            notes.forEach { note ->
                byTitle.putIfAbsent(NoteKeys.normalize(note.title), note.id)
                byPath.putIfAbsent(NoteKeys.pathKey(note.path), note.id)
                byFile.putIfAbsent(NoteKeys.fileKey(note.fileName), note.id)
            }

            val edges = LinkedHashSet<LinkEdge>()
            val outgoing = LinkedHashMap<String, MutableList<String>>()
            val backlinks = LinkedHashMap<String, MutableList<String>>()
            val dangling = LinkedHashMap<String, MutableList<String>>()

            notes.forEach { note ->
                val targets = LinkedHashMap<String, String?>() // display target -> resolved id
                WikiLinks.targetsIn(note.content).forEach { target ->
                    val key = NoteKeys.normalize(target)
                    val resolved = byPath[NoteKeys.pathKey(target)]
                        ?: byTitle[key]
                        ?: byFile[key.replace('-', ' ').replace('_', ' ')]
                    targets[target] = resolved
                }

                val resolvedIds = LinkedHashSet<String>()
                val missing = ArrayList<String>()
                targets.forEach { (target, id) ->
                    when {
                        id == null -> missing += target
                        id == note.id -> Unit // a self-link is not an edge and not a backlink
                        else -> resolvedIds += id
                    }
                }

                if (resolvedIds.isNotEmpty()) {
                    outgoing[note.id] = resolvedIds.toMutableList()
                    resolvedIds.forEach { target ->
                        edges += LinkEdge(note.id, target)
                        backlinks.getOrPut(target) { mutableListOf() }.add(note.id)
                    }
                }
                if (missing.isNotEmpty()) dangling[note.id] = missing
            }

            return LinkIndex(
                edges = edges.toList(),
                backlinks = backlinks.mapValues { it.value.distinct() },
                outgoing = outgoing.mapValues { it.value.distinct() },
                dangling = dangling
            )
        }
    }
}
