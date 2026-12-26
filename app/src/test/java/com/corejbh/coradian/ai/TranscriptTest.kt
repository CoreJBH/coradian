package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptTest {

    private fun user(text: String) = AiMessage("user", text)
    private fun ai(text: String) = AiMessage("assistant", text)
    private fun written(text: String) = "[]$text"

    private val first = listOf(user("Notes: a\n\nQuestion:\n집세?"), ai("[]50만원이에요."))
    private val shown = listOf(user("집세?"), ai("50만원이에요."))

    @Test
    fun `what was sent stands in place of what is shown`() {
        val transcript = Transcript()
        assertEquals(emptyList<AiMessage>(), transcript.messages(emptyList(), ::written))
        transcript.add(emptyList(), "집세?", "50만원이에요.", first)
        assertEquals(first, transcript.messages(shown, ::written))
        // The next one goes on from it, tool call and all.
        val second = listOf(user("언제까지?"), ai("[]<tool_call>x</tool_call>"), user("<tool_response>5일</tool_response>"), ai("[]5일까지예요."))
        transcript.add(shown, "언제까지?", "5일까지예요.", second)
        assertEquals(first + second, transcript.messages(shown + user("언제까지?") + ai("5일까지예요."), ::written))
    }

    @Test
    fun `another chat in the same place is told as it is shown`() {
        val transcript = Transcript()
        transcript.add(emptyList(), "집세?", "50만원이에요.", first)
        val other = listOf(user("안녕"), ai("반가워요"))
        assertEquals(listOf(user("안녕"), ai("[]반가워요")), transcript.messages(other, ::written))
        // A new chat forgets the old one.
        transcript.messages(emptyList())
        assertEquals(listOf(user("집세?"), ai("[]50만원이에요.")), transcript.messages(shown, ::written))
    }

    @Test
    fun `an answer that failed or was stopped is not remembered`() {
        val transcript = Transcript()
        transcript.add(emptyList(), "집세?", "", first)
        transcript.add(emptyList(), "집세?", "50", listOf(user("집세?"), user("<tool_response>")))
        assertEquals(listOf(user("집세?"), ai("[]50만원이에요.")), transcript.messages(shown, ::written))
        // Two questions in a row, the first without an answer.
        assertEquals(listOf(user("하나"), user("둘")), transcript.messages(listOf(user("하나"), user("둘"))))
    }

    @Test
    fun `a long chat is cut once and then stays the same`() {
        val transcript = Transcript()
        val chat = (1..8).flatMap { listOf(user("q$it"), ai("a$it")) }
        transcript.cut(chat)
        val cut = transcript.messages(chat, ::written)
        assertEquals(user("q6"), cut.first())
        assertEquals(Transcript.KEPT, cut.size)
        // What follows is added behind it, so nothing before has to be read again.
        transcript.add(chat, "q9", "a9", listOf(user("Notes\nq9"), ai("[]a9")))
        val longer = transcript.messages(chat + user("q9") + ai("a9"), ::written)
        assertEquals(cut, longer.take(cut.size))
        assertEquals(user("Notes\nq9"), longer[cut.size])
    }

    @Test
    fun `a cut chat begins with a question`() {
        val transcript = Transcript()
        val chat = listOf(user("q1"), ai("a1"), user("q2"), user("q3"), ai("a3"), user("q4"), ai("a4"), user("q5"), ai("a5"))
        transcript.cut(chat)
        assertTrue(transcript.messages(chat).first().role == "user")
    }
}
