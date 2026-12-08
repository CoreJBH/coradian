package com.corejbh.coradian.data

import android.content.Context

/**
 * Where a folder's hand-made note order is kept.
 *
 * One preference file, one entry per folder, the folder path as the key and its
 * note file names newline-separated as the value. It is deliberately small and
 * outside the vault: the order is a view of the vault, not part of a note, so it
 * must not end up in an exported `.zip` or show up as a file in the tree.
 */
class NoteOrderStore(context: Context) {

    private val prefs = context.getSharedPreferences("coradian.note-order", Context.MODE_PRIVATE)

    /** Every saved note order, for the first state after launch. */
    fun allNotes(): Map<String, List<String>> = all("notes")

    /** Every saved folder order, keyed by parent folder path. */
    fun allFolders(): Map<String, List<String>> = all("folders")

    fun notes(folder: String): List<String> = read("notes", folder)

    fun folders(parent: String): List<String> = read("folders", parent)

    fun saveNotes(folder: String, order: List<String>) = write("notes", folder, order)

    fun saveFolders(parent: String, order: List<String>) = write("folders", parent, order)

    private fun all(space: String): Map<String, List<String>> {
        val prefix = "$space:"
        return prefs.all.mapNotNull { (key, value) ->
            if (!key.startsWith(prefix)) return@mapNotNull null
            val names = (value as? String)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
            if (names.isEmpty()) null else key.removePrefix(prefix) to names
        }.toMap()
    }

    private fun read(space: String, scope: String): List<String> =
        prefs.getString(key(space, scope), null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()

    private fun write(space: String, scope: String, order: List<String>) {
        val key = key(space, scope)
        prefs.edit().apply {
            if (order.isEmpty()) remove(key) else putString(key, order.joinToString("\n"))
        }.apply()
    }

    // The vault root is "" and an empty preference key is not allowed: the
    // space prefix plus the scope makes every key non-empty, and "notes:" and
    // "folders:" can never collide for the same folder path.
    private fun key(space: String, scope: String): String = "$space:$scope"
}
