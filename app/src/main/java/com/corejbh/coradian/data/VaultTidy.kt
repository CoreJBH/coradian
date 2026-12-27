package com.corejbh.coradian.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Carries a [TidyPlan] out, and takes it back.
 *
 * What was there before is written down first, in a file outside the vault. Only then are the
 * notes touched, so even an app that is ended halfway through can be undone. The last tidying
 * can be taken back until the next one, also after a restart.
 */
class VaultTidy(private val store: VaultStore, private val journal: File) {

    /** What [undo] did: notes put back, and notes that were edited since and left as they are. */
    data class Undone(val restored: Int, val kept: Int)

    /** How many notes the last tidying changed, or 0 when there is nothing to take back. */
    fun undoable(): Int = read()?.changes?.size ?: 0

    /** @return how many notes were changed; 0 also when what was there could not be kept. */
    fun apply(plan: List<TidyChange>): Int {
        // A note that was written to in the meantime is not what the person looked at.
        val sound = plan.filter { store.read(it.from)?.content == it.before }
        if (sound.isEmpty()) return 0
        val folders = store.folders().toSet()
        val made = sound.flatMap { ancestors(it.to) }.distinct().filter { it !in folders }
        if (!write(Journal(sound, made))) return 0
        return sound.count { store.replace(it.from, it.to, it.after, it.modifiedAt) }
    }

    /**
     * Puts every note back that is still as the tidying left it.
     *
     * One that was edited since keeps its text and its place: what a person wrote is worth
     * more than an old name. Links between the two kinds are mended either way.
     */
    fun undo(): Undone {
        val last = read() ?: return Undone(0, 0)
        val notes = store.listNotes()
        val byPath = notes.associateBy { it.path }
        val back = HashMap<String, TidyChange>()
        var kept = 0
        last.changes.forEach { change ->
            // Still under its old name when the tidying did not get that far.
            val note = byPath[change.to] ?: byPath[change.from] ?: return@forEach
            val untouched = note.content == change.after || note.content == change.before
            if (untouched && (change.from == note.path || change.from !in byPath)) back[note.path] = change
            else kept++
        }

        val was = NoteNames.of(notes)
        val now = NoteNames(notes.map { note ->
            back[note.path]?.let { NoteNames.Named(it.from, VaultStore.deriveTitle(it.before, it.from.substringAfterLast('/'))) }
                ?: NoteNames.Named(note.path, note.title)
        })
        var restored = 0
        notes.forEach { note ->
            val change = back[note.path]
            if (change != null) {
                // The links stand in the same order in both texts, and the newer one says which
                // note each means today. That note may be one that keeps its new name.
                val today = NoteNames.targets(change.after).iterator()
                val text = NoteNames.relink(change.before, now) { if (today.hasNext()) was.of(today.next()) else null }
                if (store.replace(note.path, change.from, text, change.modifiedAt)) restored++
            } else {
                val text = NoteNames.relink(note.content, now) { was.of(it) }
                if (text != note.content) store.replace(note.path, note.path, text, note.modifiedAt)
            }
        }
        // Folders made for it go again, unless something else lies in them by now.
        last.folders.sortedByDescending { it.length }.forEach { store.deleteFolder(it) }
        // Something could not be written, for want of room: it can be tried once more.
        if (restored == back.size) journal.delete()
        return Undone(restored, kept)
    }

    private fun ancestors(path: String): List<String> {
        val parts = path.split('/').dropLast(1)
        return parts.indices.map { parts.take(it + 1).joinToString("/") }
    }

    private class Journal(val changes: List<TidyChange>, val folders: List<String>)

    private fun write(entry: Journal): Boolean = try {
        val changes = JSONArray()
        entry.changes.forEach {
            changes.put(
                JSONObject().put("from", it.from).put("to", it.to).put("before", it.before)
                    .put("after", it.after).put("modified", it.modifiedAt)
            )
        }
        writeWhole(journal, JSONObject().put("folders", JSONArray(entry.folders)).put("changes", changes).toString())
        true
    } catch (_: Exception) {
        false
    }

    private fun read(): Journal? = try {
        if (!journal.isFile) null else {
            val root = JSONObject(journal.readText())
            val changes = root.getJSONArray("changes")
            val folders = root.getJSONArray("folders")
            Journal(
                (0 until changes.length()).map { index ->
                    changes.getJSONObject(index).let {
                        TidyChange(
                            it.getString("from"), it.getString("to"), it.getString("before"),
                            it.getString("after"), it.getLong("modified")
                        )
                    }
                },
                (0 until folders.length()).map(folders::getString)
            )
        }
    } catch (_: Exception) {
        null
    }
}

/** Writes [file] so that it is either the old one or the new one, never half of it. */
internal fun writeWhole(file: File, text: String) {
    file.parentFile?.mkdirs()
    val temp = File(file.parentFile, file.name + ".tmp")
    temp.writeText(text)
    if (!temp.renameTo(file)) {
        temp.delete()
        throw java.io.IOException("cannot write ${file.name}")
    }
}
