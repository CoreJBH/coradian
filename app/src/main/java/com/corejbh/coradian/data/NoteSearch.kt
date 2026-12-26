package com.corejbh.coradian.data

import kotlin.math.ln

/** A note and the score that put it where it is in a search result. */
data class NoteHit(val note: Note, val score: Double)

/**
 * The vault's search, tuned for how Korean is actually typed.
 *
 * A phone user asks `"음속측정기 사용법좀"` or `"회사 비밀번호좀"`, not
 * `"음속측정기"`: the spaces move, a particle or a filler word rides on the end
 * of the word that matters, and nothing is capitalised. A plain
 * `contains()` over the raw text finds none of that, which is why the model
 * used to answer from thin air instead of the note that was right there.
 *
 * Three routes, strongest first, and a note keeps the best one:
 *
 *  1. **Exact** — the squashed query equals the note's title, file name or
 *     path (`"음속측정기사용법"` == `"음속측정기 사용법"` with spaces gone).
 *  2. **Substring** — the squashed query appears in the title, then the path,
 *     then the body.
 *  3. **Bigram** — at least 60 % of the query's character 2-grams appear in the
 *     note, which survives reordering (`"사용법 음속측정기"`).
 *
 * Across all three, the query's terms are scored by length: a note that covers
 * the long, specific words of a chatty question (`"오늘 회사에서 음속측정기
 * 사용법 물어봤는데"`) still ranks first even though the conversational words are
 * not in it. Terms are matched through the words' particle-stripped variants
 * (`비밀번호좀` → `비밀번호`, `비밀번호는` → `비밀번호`), so a suffix cannot hide
 * the word the note is filed under.
 *
 * Everything is pure Kotlin over [Note]s, so the ranking is covered by JVM unit
 * tests and behaves the same for the `search_notes` tool and for the context
 * the engine injects before an answer.
 */
object NoteSearch {

    /** A word of the query and the forms of it that may appear in a note. */
    data class Term(val variants: List<String>) {
        val weight: Int get() = variants.minOf { it.length }.coerceIn(1, 8)
    }

    /** A query, split once and reused for every note. */
    class Parsed(
        val terms: List<Term>,
        val phrases: List<String>
    ) {
        val isEmpty: Boolean get() = terms.isEmpty()
    }

    /**
     * Words that carry no subject matter. Dropped whole, and also stripped from
     * the end of a word (`사용법좀`).
     */
    private val FILLERS = setOf(
        "좀", "요", "줄", "제발", "혹시", "그냥", "이거", "저거", "그거", "이것", "저것",
        "알려줘", "알려줘요", "알려줄래", "알려줄래요", "가르쳐줘", "가르쳐", "보여줘",
        "찾아줘", "검색해줘", "해줘", "줄래", "뭐야", "뭐지", "뭔데", "뭐임", "뭐냐",
        "무엇", "어떻게", "어떡해", "어떤", "얘기", "이야기", "관련", "대해", "대해서"
    )

    /**
     * Words that ask instead of naming: `언제였지`, `얼마야`. No note is filed under them, so
     * they are left out of the question's weight, whatever ending they carry. A search for
     * nothing but `언제` still looks for it.
     */
    private val ASKING = listOf("언제", "얼마", "어디", "누구", "무슨", "왜")

    /**
     * Words about notes and about writing them: `지난주에 적은 내용 뭐였지`. They say that a
     * note is meant and not which one, so like [ASKING] they do not count.
     */
    private val ABOUT_NOTES = listOf(
        "내용", "노트", "메모", "적은", "적었", "적어둔", "써둔", "썼", "뭐였", "뭐라고", "뭐가", "뭐더라", "뭐라",
        "정리해", "요약해", "말해", "설명해", "있었", "있어", "있나", "했었"
    )

    /** Greetings and thanks. There is nothing in them to look up. */
    private val SMALL_TALK = listOf(
        "안녕", "반가", "고마", "감사", "땡큐", "굿모닝", "굿나잇", "ㅎㅇ", "ㅇㅋ", "ㅋ", "ㅎ", "ㅠ", "심심해",
        "こんにちは", "おはよう", "こんばんは", "ありがとう", "おやすみ"
    )

    /** The same, for words too short to know by their beginning: `하이` is not `하이킹`. */
    private val SMALL_TALK_WHOLE = setOf(
        "하이", "잘자", "잘가", "수고", "수고해", "미안", "미안해", "오키", "알겠어", "그래", "응", "네", "넵", "좋아", "좋아요",
        "hi", "hello", "hey", "thanks", "thank", "you", "bye", "ok", "okay", "はい", "うん"
    )

    /** True when [message] is only a greeting, a thank-you or a nod. */
    fun smallTalk(message: String): Boolean {
        val words = message.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        return words.size <= 3 && words.isNotEmpty() && words.all { word ->
            word in SMALL_TALK_WHOLE || SMALL_TALK.any { word.startsWith(it) }
        }
    }

    /** Words that mean the notes themselves: `어제 쓴 메모 뭐 있어`. */
    private val NOTE_WORDS = listOf(
        "노트", "메모", "적은", "적어", "적었", "썼", "써둔", "써놓", "보관함", "폴더", "일기", "기록", "저장",
        "note", "memo", "vault", "folder", "wrote", "written", "ノート", "メモ", "フォルダ", "書いた"
    )

    /** True when [question] asks for or about notes, not only for something one may hold. */
    fun aboutNotes(question: String): Boolean = NOTE_WORDS.any { question.contains(it, ignoreCase = true) }

    /**
     * True when [message] has nothing in it that a note could be found by: a greeting, a
     * nod, or a single letter. `마` stands inside a word of nearly every note.
     */
    fun nothingToFind(message: String): Boolean = smallTalk(message) || squash(message).length < 2

    private fun asks(word: String): Boolean =
        (ASKING + ABOUT_NOTES).any { if (it.length == 1) word == it else word.startsWith(it) }

    /**
     * Words of a question that goes on from the one before: "그럼 그건 언제야?". Such a
     * question may name nothing to search for.
     */
    private val GOING_ON = listOf(
        "그럼", "그러면", "그건", "그거", "그게", "그걸", "그때", "거기", "그중", "그리고", "이건", "이거", "또",
        "그래서", "더", "자세히", "계속", "이어서", "방금", "아까", "다시", "나머지",
        "then", "that", "it", "those", "more", "again", "continue", "これ", "それ", "じゃあ", "その"
    )

    /** True when [question] leans on the question before it. */
    fun goesOn(question: String): Boolean {
        val words = question.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (words.isEmpty() || words.size > MAX_GOING_ON_WORDS) return false
        val pointing = words.map { word ->
            GOING_ON.any { word == it || (it.length >= 2 && it[0] > '\u007f' && word.startsWith(it)) }
        }
        // "언제야?" on its own points at nothing and still needs the question before it.
        return pointing.any { it } || words.all { asks(it) || it in FILLERS }
    }

    /**
     * Korean particles a word can end with, longest first so `에서` is taken
     * before `에`. A particle is only stripped when a stem of at least two
     * characters is left, so `회의` keeps its `의` instead of becoming `회`.
     */
    private val PARTICLES = listOf(
        "에서는", "으로는", "에게서", "에서", "으로", "에게", "한테", "까지", "부터",
        "보다", "처럼", "하고", "이랑", "에는", "에도", "이라", "라고", "라는",
        "은", "는", "이", "가", "을", "를", "의", "에", "와", "과", "도", "만", "로", "랑", "요"
    )

    /** Splits [query] into terms and phrase candidates. */
    fun parse(query: String): Parsed {
        val words = query.lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }
            .filter { it !in FILLERS }
        val raw = words.filterNot { asks(it) }.ifEmpty { words }
        if (raw.isEmpty()) return Parsed(emptyList(), emptyList())

        val terms = raw.map { word ->
            val stem = stripSuffix(word)
            Term(listOf(stem, word).distinct())
        }
        // Two spellings of the same question: every word as typed, and every
        // word without its particle. Taking the better of the two keeps
        // `고양이` whole while still matching `비밀번호좀` → `비밀번호`.
        val phrases = listOf(
            raw.joinToString(""),
            raw.joinToString("") { stripSuffix(it) }
        ).map { squash(it) }.filter { it.isNotEmpty() }.distinct()
        return Parsed(terms, phrases)
    }

    /** [text] with spaces, punctuation and case removed: `"음속 측정기"` → `"음속측정기"`. */
    fun squash(text: String): String =
        text.lowercase().filter { it.isLetterOrDigit() }

    /**
     * [query]'s score against [note]: 0 when the note does not match.
     * Higher is a better match; see the class comment for the three routes.
     */
    fun score(note: Note, parsed: Parsed): Double = score(note, parsed, emptyMap())

    /**
     * How much one term says about where to look, from how many of [notes] have it.
     *
     * A name that stands in one note says everything. `오늘` stands in many and says little.
     * A word that no note has, like most of a chatty question, is not held against the
     * notes that have the rest: it counts for a quarter.
     */
    private fun rarity(notes: List<String>, parsed: Parsed): Map<Term, Double> = parsed.terms.associateWith { term ->
        val holding = notes.count { text -> term.variants.any { text.contains(it) } || stemIn(term, text) }
        val most = ln(1.0 + notes.size)
        if (holding == 0) most / 4 else ln(1.0 + notes.size.toDouble() / holding)
    }

    /** `통화한` and `통화했다` part after the stem: its first two syllables, for a longer word. */
    private fun stemIn(term: Term, text: String): Boolean {
        val stem = term.variants.minByOrNull { it.length }.orEmpty()
        return stem.length >= 3 && stem[0] > '\u007f' && text.contains(stem.take(2))
    }

    private fun squashed(note: Note): String =
        squash(note.title) + squash(note.path.removeSuffix(".md").removeSuffix(".MD")) + squash(note.content)

    private fun score(note: Note, parsed: Parsed, rarity: Map<Term, Double>): Double {
        if (parsed.isEmpty) return 0.0
        val title = squash(note.title)
        val fileName = squash(note.fileName.removeSuffix(".md").removeSuffix(".MD"))
        val path = squash(note.path.removeSuffix(".md").removeSuffix(".MD"))
        val body = squash(note.content)
        val haystack = title + path + body

        var best = 0.0
        parsed.phrases.forEach { phrase ->
            best = maxOf(
                best,
                when {
                    phrase == title || phrase == fileName -> 1000.0
                    phrase == path -> 950.0
                    title.startsWith(phrase) || fileName.startsWith(phrase) -> 850.0
                    title.contains(phrase) -> 800.0
                    path.contains(phrase) -> 700.0
                    body.contains(phrase) -> 600.0
                    else -> 0.0
                }
            )
        }

        // Term coverage, weighted by length: the long, specific words decide,
        // the conversational ones are along for the ride.
        var total = 0.0
        var covered = 0.0
        parsed.terms.forEach { term ->
            val weight = term.weight * (rarity[term] ?: 1.0)
            total += weight
            covered += when {
                term.variants.any { haystack.contains(it) } -> weight
                stemIn(term, haystack) -> weight / 2
                else -> 0.0
            }
        }
        val coverage = if (total > 0.0) covered / total else 0.0
        if (coverage >= MIN_COVERAGE) best = maxOf(best, 160.0 + 340.0 * coverage)

        parsed.phrases.forEach { phrase ->
            val ratio = bigramRatio(phrase, haystack)
            if (ratio >= MIN_BIGRAM_RATIO) best = maxOf(best, 140.0 + 200.0 * ratio)
        }
        return best
    }

    /**
     * Notes matching [query], best first. An empty query means every note, in
     * the order it was given, which is what an empty search box shows.
     */
    fun rank(notes: List<Note>, query: String, limit: Int = Int.MAX_VALUE): List<NoteHit> {
        val parsed = parse(query)
        if (parsed.isEmpty) return notes.take(limit).map { NoteHit(it, 0.0) }
        val rarity = rarity(notes.map { squashed(it) }, parsed)
        return notes
            .mapNotNull { note ->
                val score = score(note, parsed, rarity)
                if (score > 0.0) NoteHit(note, score) else null
            }
            .sortedWith(
                compareByDescending<NoteHit> { it.score }
                    .thenByDescending { it.note.modifiedAt }
                    .thenBy { it.note.path }
            )
            .take(limit)
    }

    /** The fraction of [phrase]'s character 2-grams that appear in [text]. */
    fun bigramRatio(phrase: String, text: String): Double {
        if (phrase.length < 2) return if (text.contains(phrase)) 1.0 else 0.0
        val grams = HashSet<String>()
        for (index in 0 until phrase.length - 1) grams += phrase.substring(index, index + 2)
        if (grams.isEmpty()) return 0.0
        var found = 0
        grams.forEach { gram -> if (text.contains(gram)) found++ }
        return found.toDouble() / grams.size
    }

    /** [word] without one Korean particle or filler on its end, when one fits. */
    fun stripSuffix(word: String): String {
        if (word.length <= 2) return word
        for (suffix in SUFFIXES) {
            if (word.length <= suffix.length) continue
            if (!word.endsWith(suffix)) continue
            val stem = word.dropLast(suffix.length)
            if (stem.length >= 2) return stem
        }
        return word
    }

    /** Parts of a word, longest first, so `에서는` is tried before `에`. */
    private val SUFFIXES: List<String> = (PARTICLES + FILLERS).sortedByDescending { it.length }

    /**
     * At least this much of the query's weighted terms must be in the note.
     *
     * 0.4 rather than 1.0 because people ask in sentences: "오늘 회사에서
     * 음속측정기 사용법을 물어봤는데" has two words the note never contains, and
     * the specific ones (`음속측정기`, `사용법`) are what matter. Short queries are
     * unaffected — `회사 비밀번호` gives one covered word of six 0.33, no match.
     */
    const val MIN_COVERAGE = 0.4

    /** A longer question than this says itself what it is about. */
    const val MAX_GOING_ON_WORDS = 6

    /** At least this much of the query's bigrams must be in the note. */
    const val MIN_BIGRAM_RATIO = 0.6
}
