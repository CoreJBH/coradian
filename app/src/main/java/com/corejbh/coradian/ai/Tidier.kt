package com.corejbh.coradian.ai

import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteKeys
import com.corejbh.coradian.data.TagCount
import com.corejbh.coradian.data.TidyIdea
import com.corejbh.coradian.data.TidyShelf

/** What became of one question to the model about a note. */
sealed interface TidyReply {
    data class Said(val text: String) : TidyReply

    /** Someone else needs the model: a question in the chat, or the app was left. */
    data object Stopped : TidyReply

    /** The phone is too warm for work that can wait. */
    data object Warm : TidyReply

    /** Not now: no memory to spare, or a load ahead ended the app before. */
    data object NoRoom : TidyReply

    data class Failed(val reason: AiEvent.Reason) : TidyReply
}

/**
 * Looks at the notes one after the other and puts what the model suggests on the [shelf].
 *
 * One note at a time, because a phone reads slowly and forgets nothing this way: each note
 * that was looked at is written down at once, so a run that is stopped goes on where it was.
 */
class Tidier(
    private val shelf: TidyShelf,
    private val ask: suspend (Tidy.Ask) -> TidyReply
) {

    /** Why a run ended; [DONE] when no note is left. */
    enum class End { DONE, STOPPED, WARM, NO_ROOM, FAILED }

    data class Outcome(val end: End, val reason: AiEvent.Reason? = null)

    /**
     * @param onNote called before each note with how many are behind it and how many there are
     */
    suspend fun run(
        notes: List<Note>,
        folders: List<String>,
        tags: List<TagCount>,
        onNote: suspend (done: Int, total: Int, title: String) -> Unit = { _, _, _ -> }
    ): Outcome {
        val unseen = shelf.unseen(notes)
        val (missing, whole) = unseen.map { it to Tidy.needs(it) }.partition { it.second.isNotEmpty() }
        if (whole.isNotEmpty()) shelf.settle(whole.map { it.first })
        val system = Tidy.system(folders, tags.map { it.tag })
        missing.forEachIndexed { index, (note, needs) ->
            onNote(index, missing.size, note.title)
            val proposed = shelf.newFolders(notes, folders)
            val question = Tidy.ask(note, needs, system, proposed)
            when (val reply = ask(question)) {
                is TidyReply.Said -> {
                    val titles = (notes.map { it.title } + shelf.titles(notes)).mapTo(HashSet()) { NoteKeys.normalize(it) }
                    val answer = Tidy.read(question.prefill + reply.text, note, needs, folders, proposed, titles)
                    shelf.put(note.path, TidyIdea(TidyShelf.stateOf(note), answer.title, answer.folder, answer.tags))
                }
                TidyReply.Stopped -> return Outcome(End.STOPPED)
                TidyReply.Warm -> return Outcome(End.WARM)
                TidyReply.NoRoom -> return Outcome(End.NO_ROOM)
                is TidyReply.Failed -> return Outcome(End.FAILED, reply.reason)
            }
        }
        return Outcome(End.DONE)
    }
}
