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

    @Test
    fun `the matched note arrives with its path and its text`() {
        val context = VaultContext.build(listOf(NoteHit(speed, 1000.0)), notes)
        assertTrue(context.contains("업무/음속측정기 사용법.md"))
        assertTrue(context.contains("전원 버튼을 3초"))
        assertTrue(context.contains("A search of the vault already ran"))
        // The rest of the vault is still listed, minus the one shown above.
        assertTrue(context.contains("메모/장보기.md"))
        assertFalse(context.contains("### 메모/장보기.md"))
    }

    @Test
    fun `a weak hit is not evidence`() {
        val context = VaultContext.build(listOf(NoteHit(speed, VaultContext.MIN_SCORE - 1)), notes)
        assertFalse(context.contains("전원 버튼을 3초"))
        assertTrue(context.contains("메모/장보기.md"))
    }

    @Test
    fun `no hits in a full vault lists the notes only`() {
        val context = VaultContext.build(emptyList(), notes)
        assertTrue(context.isNotEmpty())
        assertTrue(context.contains("메모/장보기.md"))
        assertFalse(context.contains("already ran"))
    }

    @Test
    fun `an empty vault has nothing to say`() {
        assertEquals("", VaultContext.build(emptyList(), emptyList()))
    }

    @Test
    fun `a zero budget injects nothing`() {
        assertEquals("", VaultContext.build(listOf(NoteHit(speed, 1000.0)), notes, budgetChars = 0))
    }

    @Test
    fun `at most three notes are shown`() {
        val hits = notes.map { NoteHit(it, 900.0) }
        val context = VaultContext.build(hits, notes)
        assertEquals(3, Regex("^### ", RegexOption.MULTILINE).findAll(context).count())
    }

    @Test
    fun `a small budget still fits`() {
        listOf(300, 800, 1600).forEach { budget ->
            val context = VaultContext.build(listOf(NoteHit(speed, 1000.0), NoteHit(password, 900.0)), notes, budget)
            assertTrue("budget $budget produced ${context.length} chars", context.length <= budget)
            assertTrue("budget $budget lost the path", context.contains("업무/음속측정기 사용법.md"))
        }
    }

    @Test
    fun `a long note is truncated with a marker`() {
        val long = note("메모/긴 노트.md", "긴 노트", "가".repeat(5000))
        val context = VaultContext.build(listOf(NoteHit(long, 1000.0)), listOf(long), budgetChars = 1000)
        assertTrue(context.contains("truncated"))
        assertTrue(context.length <= 1000)
    }

    @Test
    fun `the listing is capped`() {
        val many = (1..80).map { note("메모/노트 $it.md", "노트 $it") }
        val context = VaultContext.build(emptyList(), many)
        assertTrue(context.length <= VaultContext.MAX_TITLE_CHARS + 40)
        assertTrue(context.contains("and"))
    }
}
