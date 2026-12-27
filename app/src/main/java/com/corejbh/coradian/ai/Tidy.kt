package com.corejbh.coradian.ai

import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteKeys
import com.corejbh.coradian.data.NoteSearch
import com.corejbh.coradian.data.VaultStore
import com.corejbh.coradian.markdown.WikiLinks
import java.time.Instant
import java.time.ZoneId

/**
 * What the model is asked about one note, and how much of its answer is believed.
 *
 * A 2B model names a note well enough and is poor at saying that a name is fine as it is. So
 * the app decides what is missing, and the model is asked for that alone: a title for a note
 * that is called `Untitled`, a folder for one that lies in none, tags for one that has none. A
 * note that has all three is never read, which also saves the phone the work.
 *
 * Its answer is only ever a suggestion. Nothing here can change a note; see
 * [TidyPlan][com.corejbh.coradian.data.TidyPlan] for what happens to the ones a person picks.
 */
object Tidy {

    enum class Part(val label: String) { TITLE("title"), FOLDER("folder"), TAGS("tags") }

    /** What the model said about a note, as far as it is usable. */
    data class Answer(val title: String? = null, val folder: String? = null, val tags: List<String> = emptyList()) {
        val isEmpty: Boolean get() = title == null && folder == null && tags.isEmpty()
    }

    /** One question: [prefill] is the start of the answer, already written for the model. */
    data class Ask(val system: String, val user: String, val prefill: String, val lines: Int)

    // ------------------------------------------------------------------ what is missing

    fun needs(note: Note): Set<Part> {
        if (NoteSearch.squash(body(note)).length < MIN_BODY) return emptySet()
        return buildSet {
            if (needsTitle(note.title)) add(Part.TITLE)
            if (note.folder.isEmpty()) add(Part.FOLDER)
            if (note.tags.isEmpty()) add(Part.TAGS)
        }
    }

    /** True for a name that says nothing (`Untitled 2`, a bare date) and for a whole sentence. */
    fun needsTitle(title: String): Boolean {
        if (title.trim().length > LONG_TITLE) return true
        var left = title.lowercase().filter { it.isLetter() }
        EMPTY_WORDS.forEach { left = left.replace(it, "") }
        return left.isEmpty()
    }

    // ------------------------------------------------------------------ the question

    /**
     * The same for every note of a run, so that the engine reads it once. [folders] and
     * [tags] are the ones there are.
     */
    fun system(folders: List<String>, tags: List<String>): String = buildString {
        appendLine("You file notes in a notes app. Read the note and fill in the form after it. Write nothing else.")
        appendLine("Write in the language of the note.")
        appendLine("title: what the note is about, in two to six words.")
        appendLine("folder: the folder from the list that fits. If none fits, a new folder name of one word. If unsure, none.")
        appendLine("tags: one to three single words for the subject, separated by commas. Use tags from the list where they fit.")
        appendLine("Folders: " + folders.take(MAX_FOLDERS).joinToString(", ").ifEmpty { "none yet" })
        append("Tags: " + tags.take(MAX_TAGS_SHOWN).joinToString(", ").ifEmpty { "none yet" })
    }

    /** [proposed] are folders that do not exist yet and were named for earlier notes. */
    fun ask(note: Note, needs: Set<Part>, system: String, proposed: List<String>): Ask {
        val parts = Part.entries.filter { it in needs }
        val user = buildString {
            // An empty name would only be copied.
            if (Part.TITLE !in needs) appendLine("Note: ${note.title}") else appendLine("Note:")
            val text = body(note)
            appendLine(if (text.length <= MAX_NOTE_CHARS) text else text.take(MAX_NOTE_CHARS).trimEnd() + "…")
            appendLine()
            if (Part.FOLDER in needs && proposed.isNotEmpty()) {
                appendLine("New folders so far: " + proposed.take(MAX_FOLDERS).joinToString(", "))
            }
            append("Fill in: " + parts.joinToString(", ") { it.label })
        }
        return Ask(system, user, parts.first().label + ":", parts.size)
    }

    /** The note without the heading that is its title. */
    private fun body(note: Note): String {
        val text = note.content.trim()
        val first = text.substringBefore('\n').trim()
        return if (first.startsWith("# ")) text.substringAfter('\n', "").trim() else text
    }

    // ------------------------------------------------------------------ the answer

    /**
     * [text] as the model wrote it, [Ask.prefill] included, reduced to what may be suggested.
     *
     * @param folders the folders there are, and [proposed] the ones named so far
     * @param titles every title in use, normalised: two notes of one name are no order
     */
    fun read(
        text: String,
        note: Note,
        needs: Set<Part>,
        folders: List<String>,
        proposed: List<String> = emptyList(),
        titles: Set<String> = emptySet(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Answer {
        val said = HashMap<Part, String>()
        text.lineSequence().forEach { line ->
            val clean = line.trim().trimStart('-', '*', ' ')
            val part = Part.entries.firstOrNull { clean.startsWith(it.label, ignoreCase = true) } ?: return@forEach
            val rest = clean.drop(part.label.length).trimStart('*', ' ')
            if (rest.startsWith(":")) said.putIfAbsent(part, unwrap(rest.drop(1)))
        }
        fun usable(part: Part): String? = said[part]
            ?.takeIf { part in needs && it.isNotEmpty() && it.lowercase() !in NOTHING && !strayHan(it, note.content) }
        val title = usable(Part.TITLE)?.let { title(it, note, titles, zone) }
        return Answer(
            title = title,
            folder = usable(Part.FOLDER)?.let { folder(it, note, folders, proposed) },
            tags = usable(Part.TAGS)?.let(::tags).orEmpty()
        )
    }

    private fun title(said: String, note: Note, titles: Set<String>, zone: ZoneId): String? {
        val clean = said.replace(NOT_IN_TITLES, " ").replace(Regex("\\s+"), " ").trim().trimEnd('.', '。', ',')
        if (clean.length !in 2..LONG_TITLE || needsTitle(clean)) return null
        // A title made of words the note does not have was made up.
        val words = NoteSearch.squash(clean)
        if (NoteSearch.bigramRatio(words, NoteSearch.squash(body(note))) < MIN_GROUNDED) return null
        val dated = "$clean (${Instant.ofEpochMilli(note.modifiedAt).atZone(zone).toLocalDate()})"
        return listOf(clean, dated).firstOrNull { NoteKeys.normalize(it) !in titles }
    }

    private fun folder(said: String, note: Note, folders: List<String>, proposed: List<String>): String? {
        val key = NoteKeys.normalize(said.trim('/'))
        val known = folders + proposed
        val found = known.firstOrNull { NoteKeys.normalize(it) == key }
            ?: known.filter { NoteKeys.normalize(it.substringAfterLast('/')) == key }.singleOrNull()
        if (found != null) return found.takeIf { it != note.folder }
        // A new one. Short, because the name of a note is no name for a folder.
        val name = VaultStore.sanitizeFileStem(said)
        val fits = said.none { it == '/' || it == ',' || it == ':' } && name.length in 2..MAX_FOLDER_NAME &&
            name.count { it == ' ' } <= 1 && name.any { it.isLetter() } && !needsTitle(name) &&
            VaultStore.normalizedFolder(name) == name && NoteKeys.normalize(name) != NoteKeys.normalize(note.title)
        return name.takeIf { fits }
    }

    private fun tags(said: String): List<String> = said.split(',', '、', '#', '·')
        .map { it.trim().trim('.', '"', '\'').lowercase().replace(Regex("\\s+"), "-") }
        .filter { tag -> tag.length in 2..MAX_TAG && tag !in NOTHING && WikiLinks.tagsIn("#$tag") == listOf(tag) }
        .distinct()
        .take(MAX_TAGS)

    private fun unwrap(text: String): String = text.trim().trim('*', '"', '\'', '`', '“', '”', '[', ']', '<', '>').trim()

    /** Small models fall into Chinese characters; a note without any has no use for them. */
    private fun strayHan(said: String, content: String): Boolean = HAN.containsMatchIn(said) && !HAN.containsMatchIn(content)

    // ------------------------------------------------------------------ asked in the chat

    /**
     * True when a message asks for the notes to be tidied, and for nothing more.
     *
     * "이 회의 노트 정리해줘" asks for a summary of one note and stays a question. Only a
     * request about the notes as such, with no word for which, opens the suggestions.
     */
    fun asked(message: String): Boolean = ASKED.any { it.matches(NoteSearch.squash(message)) }

    private val ASKED = listOf(
        Regex("(내|제|전체|모든|전부|싹다)?(노트|메모|폴더)(들)?(전체|전부|모두|다|싹다)?(을|를|도)?(전체|전부|모두|다|싹다|싹|좀|한번)*정리(좀)?(해|해줘|해줘요|해주세요|해줄래|해줄래요|해봐|하자|하기|부탁해|ㄱㄱ)?"),
        Regex("(please)?(tidy|tidyup|organize|organise|cleanup|sort)(up)?(all)?(of)?(my|the)?notes(please)?"),
        Regex("(全部の|すべての)?(ノート|メモ)(を)?(全部|すべて)?整理(して|してください|してくれる|しよう)?")
    )

    /** Fewer letters than this say nothing about where a note belongs. */
    const val MIN_BODY = 8
    const val LONG_TITLE = 45

    /** Enough to know the subject; each hundred characters more cost seconds. */
    const val MAX_NOTE_CHARS = 500
    const val MAX_FOLDERS = 30
    const val MAX_TAGS_SHOWN = 20
    const val MAX_TAGS = 3
    const val MAX_TAG = 20
    const val MAX_FOLDER_NAME = 16
    const val MIN_GROUNDED = 0.4

    /** Three short lines. */
    const val MAX_NEW_TOKENS = 90

    private val NOTHING = setOf("none", "없음", "なし", "n/a", "-", "unsure", "null", "none yet")
    private val NOT_IN_TITLES = Regex("[\\[\\]|#`*_]")
    private val HAN = Regex("[\\u4E00-\\u9FFF]")

    /** Longest first, so that `notes` goes before `note`. */
    private val EMPTY_WORDS = listOf(
        "untitled", "imported", "document", "voice", "notes", "note", "memo", "new", "copy",
        "제목", "없음", "없는", "무제", "음성", "노트", "메모", "문서", "오전", "오후", "새", "년", "월", "일",
        "無題", "新規", "新しい", "ノート", "メモ", "年", "月", "日"
    ).sortedByDescending { it.length }
}
