package com.corejbh.coradian.data

import com.corejbh.coradian.ai.AgentTools
import com.corejbh.coradian.ai.ToolCall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The Korean matcher end to end: real `.md` files on disk, the store's search,
 * and the `search_notes` tool the model calls. The vault that failed on the
 * device was exactly this — `업무/음속측정기 사용법.md` — reached with the words
 * the user actually typed.
 */
class VaultSearchTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private fun store(): VaultStore = VaultStore(File(temporary.root, "vault"))

    private fun seeded(): VaultStore {
        val store = store()
        store.create("음속측정기 사용법", "업무")
        store.save(
            "업무/음속측정기 사용법.md",
            "# 음속측정기 사용법\n\n전원 버튼을 3초 누르면 켜진다. 벽에서 1미터 떨어져 측정한다.\n"
        )
        store.create("회사 비밀번호", "회사")
        store.save("회사/회사 비밀번호.md", "# 회사 비밀번호\n\n사내 포털은 4821-7730.\n")
        store.create("장보기", "메모")
        return store
    }

    @Test
    fun `finds the note the chat question was about`() {
        val store = seeded()
        assertEquals(
            listOf("업무/음속측정기 사용법.md"),
            store.search("음속측정기 사용법좀").map { it.path }
        )
        assertEquals(
            listOf("업무/음속측정기 사용법.md"),
            store.search("음속측정기사용법").map { it.path }
        )
        assertEquals(
            listOf("회사/회사 비밀번호.md"),
            store.search("회사 비밀번호좀").map { it.path }
        )
    }

    @Test
    fun `the best hit is the exact title and carries a score`() {
        val hits = seeded().rankedSearch("음속측정기 사용법좀")
        assertEquals("업무/음속측정기 사용법.md", hits.first().note.path)
        assertTrue(hits.first().score >= 1000.0)
    }

    @Test
    fun `search_notes uses the same matcher as the proactive context`() {
        val store = seeded()
        val vault = object : NoteVault {
            override fun search(query: String) = store.search(query)
            override fun note(path: String) = store.read(path)
            override fun create(title: String, folder: String?) = store.create(title, folder)
            override fun save(path: String, content: String) = store.save(path, content)
        }
        val tools = AgentTools(vault, webEnabled = { true }, webSearch = { emptyList() })

        val found = tools.execute(ToolCall("search_notes", mapOf("query" to "음속측정기 사용법좀")))
        assertTrue(found.ok)
        assertTrue(found.text.contains("업무/음속측정기 사용법.md"))

        val read = tools.execute(
            ToolCall("read_note", mapOf("path" to "업무/음속측정기 사용법.md"))
        )
        assertTrue(read.ok)
        assertTrue(read.text.contains("전원 버튼을 3초"))
        assertEquals("업무/음속측정기 사용법.md", read.openedNote)
    }

    @Test
    fun `a word inside the body is still reachable`() {
        val store = seeded()
        assertEquals(listOf("업무/음속측정기 사용법.md"), store.search("벽에서 1미터").map { it.path })
        assertEquals(listOf("회사/회사 비밀번호.md"), store.search("4821").map { it.path })
    }

    @Test
    fun `an unmatched question returns nothing`() {
        assertTrue(seeded().search("오늘 점심 뭐 먹지").isEmpty())
    }
}
