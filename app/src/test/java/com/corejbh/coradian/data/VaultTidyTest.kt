package com.corejbh.coradian.data

import com.corejbh.coradian.graph.LinkIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VaultTidyTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private val store by lazy { VaultStore(File(temporary.root, "vault")) }
    private val journal by lazy { File(temporary.root, "tidy/undo.json") }
    private val tidy by lazy { VaultTidy(store, journal) }

    private fun write(path: String, content: String, at: Long): String {
        val file = File(store.root, path)
        file.parentFile!!.mkdirs()
        file.writeText(content)
        file.setLastModified(at)
        return path
    }

    /** Every file with its text and time, and every folder. */
    private fun everything() = store.listNotes().map { Triple(it.path, it.content, it.modifiedAt) }.sortedBy { it.first } to store.folders()

    private fun plan(vararg edits: TidyEdit, twins: List<List<String>> = emptyList()) =
        TidyPlan.make(store.listNotes(), edits.toList(), twins)

    private fun vault() {
        write("Untitled.md", "# Untitled\n\n우유와 계란\n", 5_000)
        write("Untitled-2.md", "# Untitled\n\n김치찌개 [[계획]]\n", 4_000)
        write("업무/계획.md", "# 계획\n\n[[Untitled]] 과 [[Untitled-2|찌개]] 와 [[업무/회의]]\n", 3_000)
        write("업무/회의.md", "# 회의\n\n[[업무/계획#일정]] [[없는 글]]\n", 2_000)
    }

    private fun edges() = LinkIndex.build(store.listNotes()).let { index -> index.edges.size to index.dangling.values.flatten().sorted() }

    @Test
    fun `only what was picked changes, and links follow`() {
        vault()
        val before = edges()
        val changed = tidy.apply(
            plan(
                TidyEdit("Untitled.md", title = "장보기", folder = "생활", tags = listOf("마트")),
                TidyEdit("업무/회의.md", folder = "")
            )
        )
        assertEquals("the two notes and the one that links to them", 3, changed)
        assertEquals("# 장보기\n\n우유와 계란\n\n#마트\n", store.read("생활/장보기.md")!!.content)
        assertEquals("not picked", "# Untitled\n\n김치찌개 [[계획]]\n", store.read("Untitled-2.md")!!.content)
        assertEquals("# 계획\n\n[[장보기]] 과 [[Untitled-2|찌개]] 와 [[회의]]\n", store.read("업무/계획.md")!!.content)
        assertEquals(before, edges())
        assertEquals("the order by time stays", listOf(5_000L, 4_000L, 3_000L, 2_000L), store.listNotes().map { it.modifiedAt })
    }

    @Test
    fun `undo puts back every byte, name, time and folder`() {
        vault()
        val before = everything()
        tidy.apply(
            plan(
                TidyEdit("Untitled.md", title = "장보기", folder = "생활/집", tags = listOf("마트")),
                TidyEdit("Untitled-2.md", title = "김치찌개", folder = "생활"),
                twins = listOf(listOf("Untitled.md", "업무/회의.md"))
            )
        )
        assertTrue(store.folders().contains("생활/집"))
        // A new object, as after a restart.
        val undone = VaultTidy(store, journal).undo()
        assertEquals(before, everything())
        assertEquals(0, undone.kept)
        assertEquals(0, tidy.undoable())
        assertEquals("there is only one step", VaultTidy.Undone(0, 0), tidy.undo())
    }

    @Test
    fun `what was written after the tidying survives the undo`() {
        vault()
        tidy.apply(plan(TidyEdit("Untitled.md", title = "장보기"), TidyEdit("Untitled-2.md", title = "김치찌개")))
        store.save("장보기.md", store.read("장보기.md")!!.content + "두부도\n")
        store.create("새 글").let { store.save(it.path, "# 새 글\n\n[[김치찌개]] [[장보기]]\n") }
        val undone = tidy.undo()
        assertEquals(1, undone.kept)
        assertTrue(store.read("장보기.md")!!.content.contains("두부도"))
        assertEquals("the kept note keeps its new name, and links to it do too", "# 계획\n\n[[장보기]] 과 [[Untitled-2|찌개]] 와 [[업무/회의]]\n", store.read("업무/계획.md")!!.content)
        val fresh = store.read("새 글.md")!!.content
        assertTrue(fresh, fresh.contains("[[장보기]]") && !fresh.contains("[[김치찌개]]"))
        assertEquals(setOf("업무/계획#일정", "없는 글"), edges().second.toSet())
    }

    @Test
    fun `a note deleted after the tidying stays deleted`() {
        vault()
        tidy.apply(plan(TidyEdit("Untitled.md", title = "장보기")))
        store.delete("장보기.md")
        tidy.undo()
        assertEquals(3, store.listNotes().size)
    }

    @Test
    fun `a tidying that was cut off halfway can be taken back`() {
        vault()
        val before = everything()
        val plan = plan(TidyEdit("Untitled.md", title = "장보기", tags = listOf("마트")), TidyEdit("업무/회의.md", folder = "생활"))
        tidy.apply(plan)
        // As if the app had ended after the first rename and before anything else.
        plan.forEach { store.replace(it.to, it.from, it.before, it.modifiedAt) }
        val first = plan.first { it.from == "Untitled.md" }
        store.replace(first.from, first.to, first.before, first.modifiedAt)
        tidy.undo()
        assertEquals(before, everything())
    }

    @Test
    fun `no note ever lands on another`() {
        vault()
        write("장보기.md", "# 장보기\n\n옛것\n", 1_000)
        val before = store.listNotes().size
        tidy.apply(plan(TidyEdit("Untitled.md", title = "장보기"), TidyEdit("Untitled-2.md", title = "장보기"), TidyEdit("업무/계획.md", title = "Untitled", folder = "")))
        assertEquals(before, store.listNotes().size)
        assertTrue(store.read("장보기.md")!!.content.contains("옛것"))
        tidy.undo()
        assertEquals(before, store.listNotes().size)
        assertTrue(store.read("Untitled.md")!!.content.contains("우유"))
    }

    @Test
    fun `a note edited since the plan was made is left alone`() {
        vault()
        val plan = plan(TidyEdit("Untitled.md", title = "장보기"))
        store.save("Untitled.md", "# Untitled\n\n다른 글\n")
        tidy.apply(plan)
        assertEquals("# Untitled\n\n다른 글\n", store.read("Untitled.md")!!.content)
    }

    @Test
    fun `nothing changes when it could not be taken back`() {
        vault()
        val before = everything()
        journal.parentFile!!.parentFile!!.mkdirs()
        journal.parentFile!!.writeText("a file where the folder should be")
        assertEquals(0, tidy.apply(plan(TidyEdit("Untitled.md", title = "장보기"))))
        assertEquals(before, everything())
    }

    @Test
    fun `a folder outside the vault is no folder`() {
        vault()
        assertEquals(emptyList<TidyChange>(), plan(TidyEdit("Untitled.md", folder = "../밖")))
    }

    @Test
    fun `twins are linked both ways and both texts stay`() {
        val text = "회의에서 정한 것은 다음과 같다. 예산은 다음 달에 다시 본다. 담당자는 김과 이. 장소는 삼층 회의실로 정했다."
        write("회의.md", "# 회의\n\n$text\n", 3_000)
        write("업무/회의.md", "# 회의\n\n$text 끝.\n", 2_000)
        write("다른.md", "# 다른\n\n전혀 다른 이야기로, 여행 가방에 넣을 것들을 적어 둔다. 칫솔과 수건, 그리고 책 한 권을 넣는다.\n", 1_000)
        val twins = Twins.find(store.listNotes())
        assertEquals(listOf(listOf("회의.md", "업무/회의.md")), twins.map { group -> group.map { it.path } })
        tidy.apply(plan(twins = twins.map { group -> group.map { it.path } }))
        assertTrue(store.read("회의.md")!!.content.endsWith("\n\nSee also: [[업무/회의]]\n"))
        assertTrue(store.read("업무/회의.md")!!.content.contains(text))
        assertEquals("once linked they are no news", emptyList<Any>(), Twins.find(store.listNotes()))
    }

    @Test
    fun `short notes and notes that share a line are no twins`() {
        write("a.md", "# a\n\n우유\n", 1)
        write("b.md", "# b\n\n우유\n", 2)
        val shared = "매주 월요일 아침에 모인다."
        write("c.md", "# c\n\n$shared 이번에는 예산을 이야기했고 다음에는 채용을 이야기하기로 했다.\n", 3)
        write("d.md", "# d\n\n$shared 여행 계획을 세웠고 숙소는 바닷가로 골랐으며 차는 빌리기로 했다.\n", 4)
        assertEquals(emptyList<Any>(), Twins.find(store.listNotes()))
    }

    @Test
    fun `a tag that an open code block would swallow is not written`() {
        write("code.md", "# code\n\n```\nval a = 1\n", 1)
        assertEquals(emptyList<TidyChange>(), plan(TidyEdit("code.md", tags = listOf("kotlin"))))
    }

    @Test
    fun `what was not picked stays on the shelf under the new name, and undo brings all back`() {
        vault()
        val shelf = TidyShelf(File(temporary.root, "tidy/ideas.json"))
        val note = store.read("Untitled.md")!!
        shelf.put(note.path, TidyIdea(TidyShelf.stateOf(note), title = "장보기", folder = "업무", tags = listOf("마트")))
        val items = shelf.items(store.listNotes(), store.folders(), emptyList())
        assertEquals(listOf("장보기", "업무", "#마트"), items.map { it.to })

        val picked = items.take(1)
        val changes = TidyPlan.make(store.listNotes(), shelf.edits(picked, store.listNotes()))
        tidy.apply(changes)
        shelf.follow(changes, picked, store.listNotes())
        val left = shelf.items(store.listNotes(), store.folders(), emptyList())
        assertEquals(listOf("장보기.md", "장보기.md"), left.map { it.paths.single() })
        assertEquals(listOf("업무", "#마트"), left.map { it.to })

        tidy.undo()
        TidyShelf(File(temporary.root, "tidy/ideas.json")).run {
            back()
            assertEquals(items, items(store.listNotes(), store.folders(), emptyList()))
            decline(items, store.listNotes())
            assertEquals(emptyList<TidyItem>(), items(store.listNotes(), store.folders(), emptyList()))
            assertFalse("declined is looked at", unseen(store.listNotes()).any { it.path == "Untitled.md" })
        }
        assertNotNull(store.read("Untitled.md"))
    }
}
