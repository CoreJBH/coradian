package com.corejbh.coradian.ui

import com.corejbh.coradian.data.Note

/**
 * One line in the sidebar: a folder or a note, with the depth it is drawn at.
 */
data class SidebarRow(
    val path: String,
    val name: String,
    val isFolder: Boolean,
    val depth: Int,
    val expanded: Boolean = false,
    val hasChildren: Boolean = false,
    val note: Note? = null
)

/**
 * Flattens the vault tree into the rows the drawer draws.
 *
 * A drawer is not a `LazyColumn` of nested composables — it is one list whose
 * rows know how far to indent — so the tree has to be walked here. Folders come
 * before notes at every level, both alphabetically, a collapsed folder hides its
 * whole subtree, and a folder whose child list is empty is still shown so a
 * freshly created empty folder is visible.
 *
 * Pure data in, pure data out: the ordering and the collapse behaviour are
 * covered by unit tests.
 */
object VaultTree {

    fun rows(
        notes: List<Note>,
        folders: List<String>,
        expanded: Set<String>,
        order: Map<String, List<String>> = emptyMap(),
        folderOrder: Map<String, List<String>> = emptyMap()
    ): List<SidebarRow> {
        val allFolders = LinkedHashSet<String>()
        folders.filter { it.isNotBlank() }.forEach { folder ->
            // Every ancestor must exist as a folder row, even if the caller only
            // passed the leaf.
            val segments = folder.split('/').filter { it.isNotEmpty() }
            var prefix = ""
            segments.forEach { segment ->
                prefix = if (prefix.isEmpty()) segment else "$prefix/$segment"
                allFolders += prefix
            }
        }
        notes.forEach { note ->
            val folder = note.folder
            if (folder.isEmpty()) return@forEach
            val segments = folder.split('/').filter { it.isNotEmpty() }
            var prefix = ""
            segments.forEach { segment ->
                prefix = if (prefix.isEmpty()) segment else "$prefix/$segment"
                allFolders += prefix
            }
        }

        val childFolders = HashMap<String, MutableList<String>>()
        val childNotes = HashMap<String, MutableList<Note>>()
        allFolders.forEach { folder ->
            val parent = folder.substringBeforeLast('/', "")
            val name = folder.substringAfterLast('/')
            childFolders.getOrPut(parent) { ArrayList() }.add(name)
        }
        notes.forEach { note ->
            childNotes.getOrPut(note.folder) { ArrayList() }.add(note)
        }

        val out = ArrayList<SidebarRow>()

        fun visit(folderPath: String, depth: Int) {
            val folderNames = NoteOrdering.arrange(
                childFolders[folderPath].orEmpty(),
                folderOrder[folderPath].orEmpty()
            )
            folderNames.forEach { name ->
                val path = if (folderPath.isEmpty()) name else "$folderPath/$name"
                val hasChildren = !childFolders[path].isNullOrEmpty() || !childNotes[path].isNullOrEmpty()
                val isExpanded = path in expanded
                out += SidebarRow(
                    path = path,
                    name = name,
                    isFolder = true,
                    depth = depth,
                    expanded = isExpanded,
                    hasChildren = hasChildren
                )
                if (isExpanded) visit(path, depth + 1)
            }
            NoteOrdering.apply(childNotes[folderPath].orEmpty(), order[folderPath].orEmpty())
                .forEach { note ->
                    out += SidebarRow(
                        path = note.path,
                        name = note.fileName,
                        isFolder = false,
                        depth = depth,
                        note = note
                    )
                }
        }

        visit("", 0)
        return out
    }

    /** All ancestor paths of [path], for expanding the tree to a note. */
    fun ancestors(path: String): List<String> {
        val folder = path.substringBeforeLast('/', "")
        if (folder.isEmpty()) return emptyList()
        val segments = folder.split('/').filter { it.isNotEmpty() }
        val out = ArrayList<String>(segments.size)
        var prefix = ""
        segments.forEach { segment ->
            prefix = if (prefix.isEmpty()) segment else "$prefix/$segment"
            out += prefix
        }
        return out
    }
}
