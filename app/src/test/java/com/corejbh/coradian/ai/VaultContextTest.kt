package com.corejbh.coradian.ai

import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultContextTest {

    private fun note(path: String, title: String, body: String = "", modified: Long = 0L) =
        Note(path, title, "# $title\n\n$body", modified, body.length.toLong())

    private val speed = note(
        "업무/음속측정기 사용법.md",
        "음속측정기 사용법",
        "전원 버튼을 3초 누르면 켜진다. 벽에서 1미터 떨어져 측정한다."
    )
    private val password = note("회사/회사 비밀번호.md", "회사 비밀번호", "사내 포털은 4821-7730.")
    private val shopping = note("메모/장보기.md", "장보기", "우유, 달걀")
    private val other = note("메모/회의록.md", "회의록", "월요일 회의")

    private val notes = listOf(speed, password, shopping, other)

    private fun build(
        query: String,
        hits: List<NoteHit>,
        vault: List<Note> = notes,
        budget: Int = VaultContext.DEFAULT_BUDGET
    ) = VaultContext.build(query, hits, vault, budget)

    private fun found(context: VaultContext): String = (context as VaultContext.Found).notes

    @Test
    fun `the matched note arrives with its path and its text`() {
        val text = found(build("음속측정기 사용법", listOf(NoteHit(speed, 1000.0))))
        assertTrue(text.contains("### 업무/음속측정기 사용법.md"))
        assertTrue(text.contains("전원 버튼을 3초"))
        // The names of the other notes only cost reading time here.
        assertFalse(text.contains("메모/장보기.md"))
    }

    @Test
    fun `a weak hit is not evidence`() {
        val context = build("측정 메모 있어?", listOf(NoteHit(speed, VaultContext.MIN_SCORE - 1)))
        assertTrue((context as VaultContext.NoMatch).names.contains("메모/장보기.md"))
    }

    @Test
    fun `no hits is a no match and not an empty search result`() {
        // Only a question about notes is told their names. Any other one waits for nothing.
        assertEquals(VaultContext.Nothing, build("비트코인이 뭐야", emptyList()))
        val context = build("비트코인 메모 있어?", emptyList())
        assertTrue((context as VaultContext.NoMatch).names.contains("업무/음속측정기 사용법.md"))
    }

    @Test
    fun `an empty vault says so`() {
        assertEquals(VaultContext.EmptyVault, build("장보기", emptyList(), vault = emptyList()))
    }

    @Test
    fun `without room for text a match is still a match`() {
        val text = found(build("음속측정기", listOf(NoteHit(speed, 1000.0)), budget = 0))
        assertTrue(text.contains("업무/음속측정기 사용법.md"))
        assertTrue(text.contains("read_note"))
        assertFalse(text.contains("전원 버튼을 3초"))
    }

    @Test
    fun `at most three notes are shown`() {
        val text = found(build("메모", notes.map { NoteHit(it, 900.0) }))
        assertEquals(3, Regex("^### ", RegexOption.MULTILINE).findAll(text).count())
    }

    @Test
    fun `every budget is kept`() {
        val long = (1..4).map { note("메모/긴 노트 $it.md", "긴 노트 $it", "예산은 백만원이다. ".repeat(400)) }
        listOf(300, 600, 1200, 2400).forEach { budget ->
            val text = found(build("예산", long.map { NoteHit(it, 900.0) }, vault = long, budget = budget))
            assertTrue("budget $budget produced ${text.length} chars", text.length <= budget)
            assertTrue("budget $budget lost the best note", text.contains("메모/긴 노트 1.md"))
        }
    }

    @Test
    fun `what a short note leaves over goes to the next one`() {
        val long = note("메모/긴 노트.md", "긴 노트", "예산은 백만원이다. ".repeat(400))
        val alone = found(build("예산", listOf(NoteHit(shopping, 900.0), NoteHit(long, 800.0)), budget = 1200))
        assertTrue("only ${alone.length} of 1200 used", alone.length > 900)
    }

    @Test
    fun `an answer at the end of long minutes is shown`() {
        val minutes = note(
            "업무/주간회의.md", "주간회의",
            (1..40).joinToString("\n\n") { "$it 번 안건은 담당자가 진행 상황을 공유하고 다음 주에 다시 보기로 했다." } +
                "\n\n## 결정\n\n마케팅 예산은 320만원으로 확정했다."
        )
        val text = found(build("마케팅 예산 얼마로 확정했어?", listOf(NoteHit(minutes, 500.0)), vault = listOf(minutes), budget = 600))
        assertTrue(text, text.contains("320만원"))
        assertTrue(text, text.contains("## 결정"))
    }

    @Test
    fun `the listing is capped`() {
        val many = (1..80).map { note("메모/노트 $it.md", "노트 $it") }
        val names = (build("없는 노트", emptyList(), vault = many) as VaultContext.NoMatch).names
        assertTrue(names.length <= VaultContext.MAX_TITLE_CHARS + 40)
        assertTrue(names.contains("more)"))
    }

    @Test
    fun `the newest notes come first and say when they were written`() {
        val dated = listOf(note("a.md", "a", modified = 1), note("b.md", "b", modified = 3), note("c.md", "c", modified = 2))
        val names = (VaultContext.build("어제 뭐 적었지", emptyList(), dated) { "day ${it.modifiedAt}" } as VaultContext.NoMatch).names
        assertEquals("b.md (day 3), c.md (day 2), a.md (day 1)", names)
    }
}
