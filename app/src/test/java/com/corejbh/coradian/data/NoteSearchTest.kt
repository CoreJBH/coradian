package com.corejbh.coradian.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class NoteSearchTest {

    private fun note(path: String, title: String, body: String = "", modified: Long = 0L) =
        Note(path, title, "# $title\n\n$body", modified, body.length.toLong())

    private val speed = note(
        "업무/음속측정기 사용법.md",
        "음속측정기 사용법",
        "전원 버튼을 3초 누르면 켜지고, 측정은 벽에서 1미터 떨어져서 한다."
    )
    private val password = note(
        "회사/회사 비밀번호.md",
        "회사 비밀번호",
        "사내 포털 비밀번호는 4821-7730 이다. 분기마다 바뀐다."
    )
    private val cat = note("메모/고양이.md", "고양이", "밥을 잘 먹는다. 사료는 하루 두 번.")
    private val wallet = note("Notes/Wallet.md", "Wallet", "backup checklist for the seed phrase")

    private val vault = listOf(speed, password, cat, wallet)

    private fun titles(query: String) = NoteSearch.rank(vault, query).map { it.note.title }

    @Test
    fun `matches a title when a filler word rides on the end`() {
        assertEquals("음속측정기 사용법", titles("음속측정기 사용법좀").first())
    }

    @Test
    fun `matches when the space moves or disappears`() {
        assertEquals("음속측정기 사용법", titles("음속측정기사용법").first())
        assertEquals("음속측정기 사용법", titles("음속 측정기 사용법").first())
    }

    @Test
    fun `matches a password note through a particle`() {
        assertEquals("회사 비밀번호", titles("회사 비밀번호좀").first())
        assertEquals("회사 비밀번호", titles("회사 비밀번호는?").first())
        assertEquals("회사 비밀번호", titles("비밀번호가 뭐야").first())
    }

    @Test
    fun `ignores the chatter around the question`() {
        assertEquals("음속측정기 사용법", titles("오늘 회사에서 음속측정기 사용법을 물어봤는데 알려줘").first())
    }

    @Test
    fun `survives a reordered question`() {
        val hits = NoteSearch.rank(vault, "사용법 음속측정기")
        assertEquals("음속측정기 사용법", hits.first().note.title)
        assertTrue(hits.first().score > 0.0)
    }

    @Test
    fun `keeps a word that merely ends in a particle whole`() {
        // 고양이 → 고양 would be wrong; the unmodified spelling has to still win.
        assertEquals("고양", NoteSearch.stripSuffix("고양이"))
        assertEquals("고양이", titles("고양이 밥").first())
        assertEquals("고양이", titles("고양이는").first())
    }

    @Test
    fun `a particle is not taken from a two character word`() {
        assertEquals("회의", NoteSearch.stripSuffix("회의"))
        assertEquals("비밀번호", NoteSearch.stripSuffix("비밀번호좀"))
        assertEquals("사용법", NoteSearch.stripSuffix("사용법은"))
        assertEquals("음속측정기", NoteSearch.stripSuffix("음속측정기"))
    }

    @Test
    fun `an exact title outranks a word in a body`() {
        val bodyOnly = note("메모/장비.md", "장비", "음속측정기 사용법은 따로 적어 두었다.")
        val hits = NoteSearch.rank(listOf(bodyOnly, speed), "음속측정기 사용법")
        assertEquals("음속측정기 사용법", hits.first().note.title)
        assertTrue(hits.first().score > hits[1].score)
    }

    @Test
    fun `an unrelated question matches nothing`() {
        assertEquals(emptyList<String>(), titles("오늘 날씨 어때"))
        assertEquals(emptyList<String>(), titles("nothing here"))
    }

    @Test
    fun `english matching is unchanged`() {
        assertEquals("Wallet", titles("wallet").first())
        assertEquals("Wallet", titles("backup checklist").first())
    }

    @Test
    fun `an empty query lists the vault as it was given`() {
        val hits = NoteSearch.rank(vault, "   ")
        assertEquals(vault.map { it.path }, hits.map { it.note.path })
        assertTrue(hits.all { it.score == 0.0 })
    }

    @Test
    fun `bigram ratio measures shared character pairs`() {
        assertEquals(1.0, NoteSearch.bigramRatio("음속측정기", "음속측정기"), 0.001)
        assertEquals(0.0, NoteSearch.bigramRatio("가나다라", "xyz"), 0.001)
        assertTrue(NoteSearch.bigramRatio("사용법음속", "음속측정기사용법") > 0.6)
    }

    @Test
    fun `squashing drops spaces, case and punctuation`() {
        assertEquals("음속측정기사용법", NoteSearch.squash("음속 측정기, 사용법!"))
        assertEquals("walletbackup", NoteSearch.squash("Wallet Backup"))
    }

    @Test
    fun `a longer question can still find the note it is about`() {
        // Two conversational words the note does not contain; the weighted
        // coverage of the specific ones has to carry it.
        val hits = NoteSearch.rank(vault, "혹시 그 음속측정기 사용법 알려줄래")
        assertEquals("음속측정기 사용법", hits.first().note.title)
    }

    @Test
    fun `a question that points back is told from one that stands alone`() {
        listOf("그럼 그건 언제야?", "그거 얼마야", "언제야?", "그럼 장소는?", "when is that?", "더 자세히 알려줘", "그래서?").forEach {
            assertTrue(it, NoteSearch.goesOn(it))
        }
        listOf("회사 비밀번호좀", "제주 여행 언제야?", "비트코인이 뭐야", "왜곡 보정 방법", "", "milk and eggs").forEach {
            assertFalse(it, NoteSearch.goesOn(it))
        }
    }

    @Test
    fun `the asking word does not count against the note`() {
        assertEquals(1, NoteSearch.parse("치과 언제였지").terms.size)
        // A search for that word alone still looks for it, and a word that only starts alike stays.
        assertEquals(1, NoteSearch.parse("언제").terms.size)
        assertEquals(1, NoteSearch.parse("왜곡").terms.size)
    }

    private fun vault(vararg bodies: Pair<String, String>, others: Int = 40): List<Note> =
        bodies.map { (path, body) -> Note(path, path.removeSuffix(".md"), body, 0L, body.length.toLong()) } +
            (1..others).map { Note("일기/$it.md", "$it", "오늘 회사에서 회의하고 저녁에 운동했다. 날씨는 맑았다.", 0L, 40L) }

    private fun best(notes: List<Note>, question: String): NoteHit? = NoteSearch.rank(notes, question, 3).firstOrNull()

    @Test
    fun `one telling word is enough in a chatty question`() {
        val notes = vault("전화.md" to "엄마랑 통화했다. 김장은 11월 셋째 주에 하기로 함.", "차.md" to "엔진오일 교체 6만 2천 km")
        val hit = best(notes, "지난주에 엄마랑 통화한 내용 뭐였지?")!!
        assertEquals("전화.md", hit.note.path)
        assertTrue("${hit.score}", hit.score >= 250.0)
        assertEquals("차.md", best(notes, "나 엔진오일 언제 갈았더라")!!.note.path)
    }

    @Test
    fun `a word that is in every note is not evidence`() {
        val notes = vault("장보기.md" to "우유, 달걀")
        listOf("오늘 점심 뭐 먹을까", "오늘 서울 미세먼지 어때").forEach {
            assertTrue("$it: ${best(notes, it)}", (best(notes, it)?.score ?: 0.0) < 250.0)
        }
    }

    @Test
    fun `small talk is told from a question`() {
        listOf("안녕", "ㅎㅇ", "고마워!", "ㅋㅋㅋ", "네 감사합니다", "thank you").forEach { assertTrue(it, NoteSearch.smallTalk(it)) }
        listOf("하이킹 코스", "그래서?", "네이버 비밀번호", "안녕 회의록 보여줘", "", "응급실 번호").forEach {
            assertFalse(it, NoteSearch.smallTalk(it))
        }
    }

    @Test
    fun `a single letter finds nothing, a short word does`() {
        // "마" stands inside a word of nearly every note.
        listOf("마", "ㅋㅋ", "안녕", "?", "").forEach { assertTrue(it, NoteSearch.nothingToFind(it)) }
        listOf("집세", "마트", "AI").forEach { assertFalse(it, NoteSearch.nothingToFind(it)) }
    }

    @Test
    fun `a question about the notes is told from one they may answer`() {
        assertTrue(NoteSearch.aboutNotes("어제 쓴 메모 뭐 있어"))
        assertTrue(NoteSearch.aboutNotes("what did I wrote yesterday"))
        assertFalse(NoteSearch.aboutNotes("비트코인이 뭐야"))
    }
}
