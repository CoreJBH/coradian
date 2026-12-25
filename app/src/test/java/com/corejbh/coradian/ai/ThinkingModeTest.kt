package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThinkingModeTest {

    private val assistantHeader = "<|im_start|>system\nYou are Coradian.<|im_end|>\n<|im_start|>user\n회사 비밀번호좀<|im_end|>\n<|im_start|>assistant\n"

    @Test
    fun `qwen3 architectures are recognised from the model header`() {
        assertTrue(ThinkingMode.reasons("qwen3", null))
        assertTrue(ThinkingMode.reasons("qwen35", null))
        assertTrue(ThinkingMode.reasons("qwen3next", null))
        assertTrue(ThinkingMode.reasons("QWEN3MOE", null))
    }

    @Test
    fun `other architectures answer directly`() {
        assertFalse(ThinkingMode.reasons("llama", null))
        assertFalse(ThinkingMode.reasons("gemma3", null))
        assertFalse(ThinkingMode.reasons("phi4", null))
    }

    @Test
    fun `a name is used when the header carries no architecture`() {
        assertTrue(ThinkingMode.reasons(null, "Qwen3.5-2B-Q4_K_M.gguf"))
        assertTrue(ThinkingMode.reasons("", "qwen3-4b-instruct.gguf"))
        assertFalse(ThinkingMode.reasons(null, "Llama-3.2-3B-Instruct.gguf"))
    }

    @Test
    fun `a reasoning model gets the block closed before its first token`() {
        val prepared = ThinkingMode.prepare(assistantHeader, reasoningModel = true)
        assertTrue(prepared.startsWith(assistantHeader.trimEnd()))
        assertTrue(prepared.trimEnd().endsWith(ThinkFilter.CLOSE))
        // The model sees one empty, finished block - the non-thinking case its
        // own chat template writes when `enable_thinking` is false.
        assertEquals(1, prepared.windowed(ThinkFilter.OPEN.length).count { it == ThinkFilter.OPEN })
        assertEquals(1, prepared.windowed(ThinkFilter.CLOSE.length).count { it == ThinkFilter.CLOSE })
    }

    @Test
    fun `a non-reasoning model prompt is untouched`() {
        assertEquals(assistantHeader, ThinkingMode.prepare(assistantHeader, reasoningModel = false))
    }

    @Test
    fun `an already closed prompt is not closed twice`() {
        val closed = ThinkingMode.prepare(assistantHeader, reasoningModel = true)
        assertEquals(closed, ThinkingMode.prepare(closed, reasoningModel = true))
    }

    @Test
    fun `a template that opened the block itself gets it closed`() {
        val opened = assistantHeader + ThinkFilter.OPEN + "\n"
        val prepared = ThinkingMode.prepare(opened, reasoningModel = true)
        assertTrue(prepared.trimEnd().endsWith(ThinkFilter.CLOSE))
        assertEquals(1, prepared.windowed(ThinkFilter.OPEN.length).count { it == ThinkFilter.OPEN })
    }

    @Test
    fun `a prompt that does not end on an assistant turn is left alone`() {
        val plain = "user: hello\nassistant: "
        assertEquals(plain, ThinkingMode.prepare(plain, reasoningModel = true))
    }

    @Test
    fun `the next round continues the text the engine already holds`() {
        // Not a detail: one different character and the phone reads the whole prompt again.
        val written = "<tool>{\"name\":\"read_note\",\"args\":{}}</tool>"
        val held = ThinkingMode.prepare(assistantHeader, reasoningModel = true) + written
        val next = "<|im_start|>assistant\n" + ThinkingMode.asWritten(written, reasoningModel = true) + "<|im_end|>\n"
        assertTrue(next.startsWith("<|im_start|>assistant\n"))
        assertTrue(held.endsWith(next.removeSuffix("<|im_end|>\n")))
        assertEquals(written, ThinkingMode.asWritten(written, reasoningModel = false))
    }

    @Test
    fun `the closed block is invisible if the model echoes it`() {
        assertEquals("", ThinkFilter.strip(ThinkingMode.CLOSED_BLOCK).trim())
        assertEquals("답변입니다.", ThinkFilter.strip(ThinkingMode.CLOSED_BLOCK + "답변입니다.").trim())
    }

    @Test
    fun `the prepared prompt would produce a clean answer`() {
        // What the device did before: 512 tokens of English reasoning, no answer.
        val thinkingTurn = ThinkFilter.OPEN + "\nThinking Process:\n1. The user asks for a password.\n" + ThinkFilter.CLOSE + "\n\n회사 비밀번호는 노트에 없습니다."
        assertEquals("회사 비밀번호는 노트에 없습니다.", ThinkFilter.strip(thinkingTurn).trim())
    }
}
