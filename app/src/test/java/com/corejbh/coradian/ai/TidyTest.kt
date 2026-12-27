package com.corejbh.coradian.ai

import com.corejbh.coradian.ai.Tidy.Part
import com.corejbh.coradian.data.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class TidyTest {

    private fun note(path: String, title: String, body: String, at: Long = 0L) =
        Note(path, title, "# $title\n\n$body\n", at, 0)

    private val shopping = note("Untitled.md", "Untitled", "우유, 계란, 두부 사기. 마트는 9시에 닫음. 장보기는 토요일에.")

    @Test
    fun `only what is missing is asked for`() {
        assertEquals(setOf(Part.TITLE, Part.FOLDER, Part.TAGS), Tidy.needs(shopping))
        assertEquals(setOf(Part.TAGS), Tidy.needs(note("업무/주간 회의.md", "주간 회의", "다음 주 일정과 예산을 정했다")))
        assertEquals(emptySet<Part>(), Tidy.needs(note("업무/주간 회의.md", "주간 회의", "다음 주 일정과 예산을 정했다 #회의")))
        assertEquals("an empty note says nothing", emptySet<Part>(), Tidy.needs(note("Untitled.md", "Untitled", "음")))
    }

    @Test
    fun `a name that says nothing is told from one that does`() {
        listOf("Untitled", "Untitled 2", "새 노트", "메모 3", "2026-12-27", "2026년 12월 27일", "Voice memo 2026-12-25 15:00", "無題", "a".repeat(46))
            .forEach { assertTrue(it, Tidy.needsTitle(it)) }
        listOf("장보기", "메모리 정리", "Notebook prices", "월간 보고", "Newton", "노트북 견적")
            .forEach { assertFalse(it, Tidy.needsTitle(it)) }
    }

    @Test
    fun `the instructions are the same for every note, and the form begins the answer`() {
        val system = Tidy.system(listOf("업무", "집/요리"), listOf("회의"))
        assertTrue(system.contains("Folders: 업무, 집/요리"))
        assertTrue(system.contains("Tags: 회의"))
        val ask = Tidy.ask(shopping, setOf(Part.FOLDER, Part.TAGS), system, listOf("생활"))
        assertEquals(system, ask.system)
        assertEquals("folder:", ask.prefill)
        assertEquals(2, ask.lines)
        assertTrue(ask.user.contains("New folders so far: 생활"))
        val untitled = Tidy.ask(shopping, setOf(Part.TITLE), system, emptyList())
        assertFalse("the empty name would only be copied", untitled.user.contains("Untitled"))
    }

    @Test
    fun `a long note is cut`() {
        val ask = Tidy.ask(note("a.md", "긴 글", "가나다라 ".repeat(1000)), setOf(Part.TAGS), "", emptyList())
        assertTrue(ask.user.length < Tidy.MAX_NOTE_CHARS + 120)
    }

    private fun read(
        text: String,
        note: Note = shopping,
        folders: List<String> = listOf("업무", "집/요리"),
        proposed: List<String> = emptyList(),
        titles: Set<String> = emptySet()
    ) = Tidy.read(text, note, Tidy.needs(note), folders, proposed, titles, ZoneOffset.UTC)

    @Test
    fun `a filled form is read`() {
        val answer = read("title: \"토요일 장보기\"\nfolder: 요리\ntags: 장보기, #마트, Weekend plan")
        assertEquals("토요일 장보기", answer.title)
        assertEquals("the last part of a path is enough", "집/요리", answer.folder)
        assertEquals(listOf("장보기", "마트", "weekend-plan"), answer.tags)
    }

    @Test
    fun `lines out of order and marks around them do not matter`() {
        val answer = read("- **Tags:** 장보기\n**Title**: 토요일 장보기\nI hope this helps")
        assertEquals("토요일 장보기", answer.title)
        assertEquals(listOf("장보기"), answer.tags)
        assertNull(answer.folder)
    }

    @Test
    fun `what was not asked for is not taken`() {
        val filed = note("업무/주간 회의.md", "주간 회의", "다음 주 일정과 예산을 정했다")
        val answer = read("title: 예산 일정\nfolder: 집/요리\ntags: 회의", filed)
        assertEquals(Tidy.Answer(tags = listOf("회의")), answer)
    }

    @Test
    fun `a title the note does not bear out is dropped`() {
        assertNull(read("title: 양자역학 강의 계획").title)
        assertNull("no better than before", read("title: 새 노트").title)
        assertNull(read("title: none").title)
    }

    @Test
    fun `a title that is taken gets the day of the note`() {
        assertEquals("토요일 장보기 (1970-01-01)", read("title: 토요일 장보기", titles = setOf("토요일 장보기")).title)
        assertNull(read("title: 토요일 장보기", titles = setOf("토요일 장보기", "토요일 장보기 (1970-01-01)")).title)
    }

    @Test
    fun `a new folder is a short plain name`() {
        assertEquals("생활", read("folder: 생활").folder)
        assertEquals("a name from before is taken up", "생활", read("folder: 생활", proposed = listOf("생활")).folder)
        listOf("none", "없음", "../밖", "a/b/c", "우유와 계란과 두부를 사는 토요일 이야기", "2026", "/", "C:")
            .forEach { assertNull(it, read("folder: $it").folder) }
    }

    @Test
    fun `stray chinese characters are refused, but not in a note that has them`() {
        assertEquals(Tidy.Answer(), read("title: 购物清单\nfolder: 生活\ntags: 购物"))
        val japanese = note("無題.md", "無題", "土曜日に牛乳と卵を買う。買い物リスト。")
        assertEquals("買い物リスト", read("title: 買い物リスト", japanese).title)
    }

    @Test
    fun `tags are words, few, and no numbers`() {
        assertEquals(listOf("가나", "다라", "마바"), read("tags: 가나, 다라, 2026, 마바, 사아").tags)
        assertEquals(emptyList<String>(), read("tags: none").tags)
        assertEquals(emptyList<String>(), read("tags: ").tags)
    }

    @Test
    fun `a request to tidy the notes is known from a question about one`() {
        listOf("노트 정리해줘", "노트정리 해줘", "내 노트들 좀 정리해줘", "메모 전부 정리해 줘!", "노트 싹 정리해", "노트 정리", "Organize my notes", "tidy up my notes, please", "ノートを整理して")
            .forEach { assertTrue(it, Tidy.asked(it)) }
        listOf("이 회의 노트 정리해줘", "노트", "정리해줘", "노트 정리 방법 알려줘", "회의 내용 정리해줘", "how do I organize my notes?", "장보기 노트 정리해줘")
            .forEach { assertFalse(it, Tidy.asked(it)) }
    }
}
