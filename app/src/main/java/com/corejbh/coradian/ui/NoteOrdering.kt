package com.corejbh.coradian.ui

import com.corejbh.coradian.data.Note

/**
 * The order notes are shown in inside one folder.
 *
 * By default a folder lists its notes alphabetically, which is predictable but
 * forgets the arrangement the user made by hand. A folder with a saved order
 * lists its notes in that order instead; anything the saved order does not
 * mention (a note created after the last drag) falls in after it, alphabetically
 * — so a note can never disappear because it is missing from the saved list.
 *
 * Pure list functions, so the drawer's drag maths and the tree's sorting are
 * both pinned by unit tests instead of by hand.
 */
object NoteOrdering {

    /**
     * Applies [saved] (file names, in the user's order) to [notes], which all
     * belong to the same folder.
     */
    fun apply(notes: List<Note>, saved: List<String>): List<Note> {
        val byName = notes.associateBy { it.fileName }
        val alphabetical = notes.sortedBy { it.title.lowercase() }
        if (saved.isEmpty()) return alphabetical
        val rank = rankOf(saved)
        return alphabetical.sortedWith(
            compareBy<Note> { rank[it.fileName] ?: Int.MAX_VALUE }
                .thenBy { it.title.lowercase() }
        )
    }

    /**
     * The same rule for a list of names: the saved ones first, in their saved
     * order, then everything the saved order does not mention, alphabetically.
     * Used for folders, where the name is the row itself.
     */
    fun arrange(names: List<String>, saved: List<String>): List<String> {
        val alphabetical = names.sortedBy { it.lowercase() }
        if (saved.isEmpty()) return alphabetical
        val rank = rankOf(saved)
        return alphabetical.sortedWith(
            compareBy<String> { rank[it] ?: Int.MAX_VALUE }
                .thenBy { it.lowercase() }
        )
    }

    private fun rankOf(saved: List<String>): Map<String, Int> {
        val rank = HashMap<String, Int>(saved.size)
        saved.forEachIndexed { index, name -> rank.putIfAbsent(name, index) }
        return rank
    }

    /**
     * The order after moving the item at [from] to [to]; out-of-range positions
     * are clamped rather than dropped, so a drag past either end still lands on
     * the nearest note.
     */
    fun move(order: List<String>, from: Int, to: Int): List<String> {
        if (order.isEmpty()) return order
        val start = from.coerceIn(0, order.lastIndex)
        val target = to.coerceIn(0, order.lastIndex)
        if (start == target) return order
        val working = order.toMutableList()
        val moved = working.removeAt(start)
        working.add(target, moved)
        return working
    }

    /** [order] with [name] added at the end if it is not already in it. */
    fun append(order: List<String>, name: String): List<String> =
        if (name.isBlank() || name in order) order else order + name
}
