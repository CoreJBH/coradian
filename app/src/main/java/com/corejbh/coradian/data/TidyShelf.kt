package com.corejbh.coradian.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** What was suggested for one note; [state] is the note it was suggested for ([TidyShelf.stateOf]). */
data class TidyIdea(
    val state: String,
    val title: String? = null,
    val folder: String? = null,
    val tags: List<String> = emptyList()
)

/** One line on the screen: one thing that would change, and nothing else with it. */
data class TidyItem(
    val kind: Kind,
    /** The notes it is about: one, or a group for [Kind.TWINS]. */
    val paths: List<String>,
    val titles: List<String>,
    /** What it would become: a title, a folder or tags. Empty for [Kind.TWINS]. */
    val to: String = ""
) {
    enum class Kind { TITLE, FOLDER, TAGS, TWINS }

    val id: String get() = "$kind ${paths.joinToString("|")}"
}

/**
 * The suggestions that wait for a person, and the notes that were looked at already.
 *
 * Kept in one file outside the vault, because the notes are looked at while the phone charges
 * and read about in the morning. An idea belongs to the exact text it was made for: once the
 * note is edited, renamed or moved it no longer counts, and the note may be looked at again.
 */
class TidyShelf(private val file: File) {

    private var ideas: MutableMap<String, TidyIdea>? = null
    private var declined: MutableSet<String> = HashSet()

    /** The ideas as they were before the last tidying, for when it is taken back. */
    private var before: Map<String, TidyIdea>? = null

    /** The notes in [notes] that nobody has looked at as they are now. */
    @Synchronized
    fun unseen(notes: List<Note>): List<Note> = ideas().let { ideas -> notes.filter { ideas[it.path]?.state != stateOf(it) } }

    /** Folders that were suggested and do not exist, the most wanted first. */
    @Synchronized
    fun newFolders(notes: List<Note>, folders: List<String>): List<String> =
        current(notes).values.mapNotNull { it.folder }.filter { it !in folders }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }

    /** Titles that were suggested, so that no two notes are given the same one. */
    @Synchronized
    fun titles(notes: List<Note>): List<String> = current(notes).values.mapNotNull { it.title }

    @Synchronized
    fun put(path: String, idea: TidyIdea) {
        ideas()[path] = idea
        save()
    }

    /** Marks [notes] as looked at, with nothing to suggest. */
    @Synchronized
    fun settle(notes: List<Note>) {
        notes.forEach { ideas()[it.path] = TidyIdea(stateOf(it)) }
        save()
    }

    /** Drops [items] for good, or until their notes are edited. */
    @Synchronized
    fun decline(items: List<TidyItem>, notes: List<Note>) {
        items.forEach { item ->
            if (item.kind == TidyItem.Kind.TWINS) {
                ideas()
                declined += groupKey(item.paths, notes)
            } else {
                ideas().computeIfPresent(item.paths.single()) { _, idea -> idea.without(item.kind) }
            }
        }
        save()
    }

    /**
     * After [changes] were made for the [picked] items: what was not picked stays on the
     * shelf, under the note's new name. [notes] is the vault as it is now.
     */
    @Synchronized
    fun follow(changes: List<TidyChange>, picked: List<TidyItem>, notes: List<Note>) {
        val old = HashMap(ideas())
        val now = notes.associateBy { it.path }
        changes.forEach { ideas().remove(it.from) }
        changes.forEach { change ->
            val note = now[change.to] ?: return@forEach
            // Looked at before only if it was looked at in the state the change began from.
            val idea = old[change.from]?.takeIf { it.state == stateOf(change.from, change.before) } ?: return@forEach
            ideas()[change.to] = picked.filter { it.paths == listOf(change.from) }
                .fold(idea) { left, item -> left.without(item.kind) }
                .copy(state = stateOf(note))
        }
        before = old
        save()
    }

    /** The tidying was taken back, and so are the ideas. */
    @Synchronized
    fun back() {
        ideas()
        ideas = HashMap(before ?: return)
        before = null
        save()
    }

    private fun TidyIdea.without(kind: TidyItem.Kind): TidyIdea = when (kind) {
        TidyItem.Kind.TITLE -> copy(title = null)
        TidyItem.Kind.FOLDER -> copy(folder = null)
        TidyItem.Kind.TAGS -> copy(tags = emptyList())
        TidyItem.Kind.TWINS -> this
    }

    /** Forgets everything, so that every note is looked at once more. */
    @Synchronized
    fun clear() {
        ideas = HashMap()
        declined = HashSet()
        before = null
        save()
    }

    /** Drops what is about notes that are gone. */
    @Synchronized
    fun prune(notes: List<Note>) {
        val paths = notes.mapTo(HashSet()) { it.path }
        if (ideas().keys.retainAll(paths)) save()
    }

    /**
     * What to show for the vault as it is.
     *
     * A new folder is shown only when two notes would go into it: one for a single note
     * tidies nothing, and small models are quick to name one.
     */
    @Synchronized
    fun items(notes: List<Note>, folders: List<String>, twins: List<List<Note>>): List<TidyItem> {
        val current = current(notes)
        val wanted = current.values.mapNotNull { it.folder }.groupingBy { it }.eachCount()
        val out = ArrayList<TidyItem>()
        TidyItem.Kind.entries.forEach { kind ->
            if (kind == TidyItem.Kind.TWINS) {
                twins.filter { group -> groupKey(group.map { it.path }, notes) !in declined }
                    .mapTo(out) { group -> TidyItem(kind, group.map { it.path }, group.map { it.title }) }
                return@forEach
            }
            notes.forEach { note ->
                val idea = current[note.path] ?: return@forEach
                val to = when (kind) {
                    TidyItem.Kind.TITLE -> idea.title
                    TidyItem.Kind.FOLDER -> idea.folder?.takeIf { it in folders || (wanted[it] ?: 0) >= MIN_FOR_NEW_FOLDER }
                    else -> idea.tags.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" }
                }
                if (to != null) out += TidyItem(kind, listOf(note.path), listOf(note.title), to)
            }
        }
        return out
    }

    /** The picked [items] as edits, one for each note. */
    @Synchronized
    fun edits(items: List<TidyItem>, notes: List<Note>): List<TidyEdit> {
        val current = current(notes)
        return items.filter { it.kind != TidyItem.Kind.TWINS }.groupBy { it.paths.single() }.mapNotNull { (path, picked) ->
            val idea = current[path] ?: return@mapNotNull null
            val kinds = picked.map { it.kind }
            TidyEdit(
                path = path,
                title = idea.title.takeIf { TidyItem.Kind.TITLE in kinds },
                folder = idea.folder.takeIf { TidyItem.Kind.FOLDER in kinds },
                tags = if (TidyItem.Kind.TAGS in kinds) idea.tags else emptyList()
            )
        }
    }

    private fun current(notes: List<Note>): Map<String, TidyIdea> = ideas().let { ideas ->
        notes.mapNotNull { note -> ideas[note.path]?.takeIf { it.state == stateOf(note) }?.let { note.path to it } }.toMap()
    }

    private fun groupKey(paths: List<String>, notes: List<Note>): String {
        val wanted = paths.toSet()
        return notes.filter { it.path in wanted }.map(::stateOf).sorted().joinToString("+")
    }

    private fun ideas(): MutableMap<String, TidyIdea> = ideas ?: load().also { ideas = it }

    private fun load(): MutableMap<String, TidyIdea> = try {
        val root = if (file.isFile) JSONObject(file.readText()) else JSONObject()
        declined = strings(root.optJSONArray("declined")).toHashSet()
        before = root.optJSONObject("before")?.let(::read)
        read(root.optJSONObject("notes") ?: JSONObject())
    } catch (_: Exception) {
        // A damaged file costs looking again, nothing more.
        HashMap()
    }

    private fun read(notes: JSONObject): HashMap<String, TidyIdea> =
        notes.keys().asSequence().associateWithTo(HashMap()) { path ->
            val idea = notes.getJSONObject(path)
            TidyIdea(
                state = idea.getString("state"),
                title = idea.optString("title").ifEmpty { null },
                folder = idea.optString("folder").ifEmpty { null },
                tags = strings(idea.optJSONArray("tags"))
            )
        }

    private fun written(ideas: Map<String, TidyIdea>): JSONObject {
        val notes = JSONObject()
        ideas.forEach { (path, idea) ->
            val entry = JSONObject().put("state", idea.state)
            idea.title?.let { entry.put("title", it) }
            idea.folder?.let { entry.put("folder", it) }
            if (idea.tags.isNotEmpty()) entry.put("tags", JSONArray(idea.tags))
            notes.put(path, entry)
        }
        return notes
    }

    private fun strings(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).map(array::getString)

    private fun save() {
        val root = JSONObject().put("notes", written(ideas())).put("declined", JSONArray(declined.toList()))
        before?.let { root.put("before", written(it)) }
        try {
            writeWhole(file, root.toString())
        } catch (_: Exception) {
            // Full storage: the ideas last until the app is closed.
        }
    }

    companion object {
        const val MIN_FOR_NEW_FOLDER = 2

        /** Another text, name or folder gives another state. The time does not matter. */
        fun stateOf(note: Note): String = stateOf(note.path, note.content)

        private fun stateOf(path: String, content: String): String = MessageDigest.getInstance("SHA-256")
            .digest("$path\u0000$content".toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
    }
}
