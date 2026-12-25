package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotePassageTest {

    private val trip = buildString {
        append("# 제주 여행\n\n## 항공\n\n")
        repeat(12) { append("갈 때는 아침 비행기, 올 때는 저녁 비행기로 예약해 두었다. 좌석은 창가로 골랐다.\n") }
        append("\n## 숙소\n\n서귀포 바다 앞 펜션이고 체크인은 오후 3시다. 전화는 도착 한 시간 전에 한다.\n")
        append("\n## 준비물\n\n")
        repeat(12) { append("수영복과 우산과 충전기를 챙기고 약도 넣어 둔다. 신발은 두 켤레 가져간다.\n") }
    }

    @Test
    fun `a note that fits is left alone`() {
        assertEquals("우유, 달걀", NotePassage.pick("우유, 달걀\n", "장보기", 100))
    }

    @Test
    fun `the part about the question is shown under its heading`() {
        val text = NotePassage.pick(trip, "숙소 체크인 언제야?", 400)
        assertTrue(text, text.contains("## 숙소"))
        assertTrue(text, text.contains("오후 3시"))
        assertTrue(text, text.startsWith(NotePassage.GAP))
    }

    @Test
    fun `a word that is everywhere does not decide`() {
        val log = (1..30).joinToString("\n\n") { "회의 $it 회차. 회의에서 일정만 확인하고 회의를 마쳤다. 다음 회의도 같은 시간이다." } +
            "\n\n회의실 비밀번호는 문 옆 메모에 있다."
        val text = NotePassage.pick(log, "회의 비밀번호", 400)
        assertTrue(text, text.contains("비밀번호는 문 옆"))
    }

    @Test
    fun `another ending of the same verb is found`() {
        val text = NotePassage.pick("날씨가 맑았다.\n\n".repeat(60) + "계약은 금요일에 취소했다.", "언제 취소했어?", 300)
        assertTrue(text, text.contains("금요일"))
    }

    @Test
    fun `without a match the start is shown`() {
        val text = NotePassage.pick(trip, "비트코인", 300)
        assertTrue(text.startsWith("# 제주 여행"))
        assertTrue(text.endsWith(NotePassage.GAP))
    }

    @Test
    fun `one endless line is taken apart`() {
        val line = "이 문장은 그냥 길이를 채우려고 있다. ".repeat(80) + "금고 번호는 서랍 안에 있다. " + "뒤에도 말이 더 있다. ".repeat(80)
        val text = NotePassage.pick(line, "금고 번호", 400)
        assertTrue(text, text.contains("서랍 안"))
    }

    @Test
    fun `no limit is passed`() {
        for (limit in 0..900 step 7) {
            listOf("숙소 체크인", "준비물", "비트코인", "").forEach { query ->
                val text = NotePassage.pick(trip, query, limit)
                assertTrue("$limit gave ${text.length} for '$query'", text.length <= limit)
            }
        }
    }

    @Test
    fun `the parts keep the order of the note`() {
        val text = NotePassage.pick(trip, "준비물 숙소 항공", 900)
        val order = listOf("## 항공", "## 숙소", "## 준비물").map { text.indexOf(it) }.filter { it >= 0 }
        assertTrue(order.size >= 2)
        assertEquals(order.sorted(), order)
        assertFalse(text.contains("\n\n\n"))
    }
}
