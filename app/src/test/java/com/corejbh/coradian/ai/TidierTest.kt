package com.corejbh.coradian.ai

import com.corejbh.coradian.data.TagCount
import com.corejbh.coradian.data.TidyItem
import com.corejbh.coradian.data.TidyShelf
import com.corejbh.coradian.data.VaultStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class TidierTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private val store by lazy { VaultStore(File(temporary.root, "vault")) }
    private val shelfFile by lazy { File(temporary.root, "tidy/ideas.json") }

    private fun write(title: String, body: String, folder: String? = null) =
        store.create(title, folder).let { store.save(it.path, "# $title\n\n$body\n")!! }

    @Test
    fun `each note is asked about once and a stopped run goes on where it was`() = runBlocking {
        write("Untitled", "우유와 계란을 사러 마트에 간다")
        write("Untitled", "김치찌개는 돼지고기를 먼저 볶는다")
        write("회의", "예산을 다음 주까지 정한다 #업무", "업무")
        val asked = ArrayList<String>()
        val replies = ArrayDeque(listOf<TidyReply>(TidyReply.Said(" none\nfolder: 생활\ntags: 집"), TidyReply.Stopped))
        val shelf = TidyShelf(shelfFile)
        val first = Tidier(shelf) { asked += it.user; replies.removeFirst() }
        assertEquals(Tidier.End.STOPPED, first.run(store.listNotes(), store.folders(), emptyList()).end)
        assertEquals(2, asked.size)
        assertEquals(1, shelf.unseen(store.listNotes()).size)

        // Another process, later: only the note that is left is asked about, and it is told
        // which new folder the first one was given.
        val later = TidyShelf(shelfFile)
        asked.clear()
        val second = Tidier(later) { asked += it.user; TidyReply.Said(" none\nfolder: 생활\ntags: 요리") }
        assertEquals(Tidier.End.DONE, second.run(store.listNotes(), store.folders(), listOf(TagCount("업무", 1))).end)
        assertEquals(1, asked.size)
        assertTrue(asked.single().contains("New folders so far: 생활"))
        val folders = later.items(store.listNotes(), store.folders(), emptyList()).filter { it.kind == TidyItem.Kind.FOLDER }
        assertEquals(listOf("생활", "생활"), folders.map { it.to })
        assertEquals(emptyList<Any>(), later.unseen(store.listNotes()))
    }

    @Test
    fun `a new folder for a single note is not shown`() = runBlocking {
        write("장보기", "우유와 계란을 사러 마트에 간다")
        val shelf = TidyShelf(shelfFile)
        Tidier(shelf) { TidyReply.Said(" 생활\ntags: 마트") }.run(store.listNotes(), store.folders(), emptyList())
        assertEquals(listOf(TidyItem.Kind.TAGS), shelf.items(store.listNotes(), store.folders(), emptyList()).map { it.kind })
    }

    @Test
    fun `two notes are not given one title`() = runBlocking {
        write("Untitled", "마트 장보기 우유와 계란")
        write("Untitled", "마트 장보기 두부와 파")
        val shelf = TidyShelf(shelfFile)
        Tidier(shelf) { TidyReply.Said(" 마트 장보기\nfolder: none\ntags: none") }.run(store.listNotes(), store.folders(), emptyList())
        val titles = shelf.items(store.listNotes(), store.folders(), emptyList()).map { it.to }
        assertEquals(2, titles.size)
        assertEquals(2, titles.toSet().size)
    }

    @Test
    fun `an edited note is looked at again and its old idea is gone`() = runBlocking {
        val note = write("장보기", "우유와 계란을 사러 마트에 간다")
        val shelf = TidyShelf(shelfFile)
        Tidier(shelf) { TidyReply.Said(" none\ntags: 마트") }.run(store.listNotes(), store.folders(), emptyList())
        store.save(note.path, note.content + "두부도\n")
        assertEquals(emptyList<TidyItem>(), shelf.items(store.listNotes(), store.folders(), emptyList()))
        assertEquals(1, shelf.unseen(store.listNotes()).size)
    }

    @Test
    fun `a warm phone and a failure end the run and say so`() = runBlocking {
        write("장보기", "우유와 계란을 사러 마트에 간다")
        val shelf = TidyShelf(shelfFile)
        assertEquals(Tidier.End.WARM, Tidier(shelf) { TidyReply.Warm }.run(store.listNotes(), emptyList(), emptyList()).end)
        val failed = Tidier(shelf) { TidyReply.Failed(AiEvent.Reason.MODEL_MISSING) }.run(store.listNotes(), emptyList(), emptyList())
        assertEquals(AiEvent.Reason.MODEL_MISSING, failed.reason)
        assertEquals("nothing was written down as seen", 1, shelf.unseen(store.listNotes()).size)
    }

    @Test
    fun `a damaged shelf is an empty one`() {
        shelfFile.parentFile!!.mkdirs()
        shelfFile.writeText("{\"notes\":")
        write("장보기", "우유와 계란을 사러 마트에 간다")
        assertEquals(1, TidyShelf(shelfFile).unseen(store.listNotes()).size)
    }
}
