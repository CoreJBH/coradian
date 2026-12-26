package com.corejbh.coradian.ai

import com.corejbh.coradian.data.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolFormatTest {

    private fun call(body: String) = "<tool_call>\n$body\n</tool_call>"

    @Test
    fun `Qwen3,5 is asked in its own form and other models in the app's`() {
        assertEquals(ToolFormat.QWEN, ToolFormat.forModel("qwen35"))
        listOf(null, "qwen2", "qwen3", "gemma3").forEach { assertEquals(ToolFormat.TAG, ToolFormat.forModel(it)) }
    }

    @Test
    fun `both forms name every tool`() {
        ToolFormat.entries.forEach { format ->
            val offered = format.instructions() + format.web(true)
            ToolCallParser.TOOL_NAMES.forEach { assertTrue(it, offered.contains(it)) }
        }
        assertEquals(ToolCallParser.TOOL_NAMES, ToolFormat.TOOLS.map { it.name })
    }

    @Test
    fun `without the web it is neither offered nor allowed by the grammar`() {
        ToolFormat.entries.forEach { assertFalse(it.instructions().contains("web_search")) }
        assertTrue(ToolFormat.QWEN.web(false).contains("web is off"))
        assertTrue(ToolFormat.QWEN.web(true).contains("\"web_search\""))
        assertFalse(ToolFormat.QWEN.grammar(false).contains("web-search"))
        assertTrue(ToolFormat.QWEN.grammar(true).contains("web-search"))
        assertEquals("", ToolFormat.TAG.grammar(true))
    }

    @Test
    fun `a Qwen call is read with quotes and lines in its text`() {
        val read = ToolCallParser.parse(
            "찾아볼게요.\n" + call(
                "<function=create_note>\n<parameter=title>\n장보기\n</parameter>\n" +
                    "<parameter=content>\n- \"우유\" 1개\n- a < b {json}\n</parameter>\n</function>"
            )
        )!!
        assertEquals("create_note", read.name)
        assertEquals("장보기", read.argument("title"))
        assertEquals("- \"우유\" 1개\n- a < b {json}", read.argument("content"))
        assertNull(read.argument("folder"))
    }

    @Test
    fun `an unknown function and an unfinished call are no call`() {
        assertNull(ToolCallParser.parse(call("<function=delete_all>\n</function>")))
        assertNull(ToolCallParser.parse("<tool_call>\n<function=read_note>\n<parameter=path>\na.md"))
    }

    @Test
    fun `the JSON a Qwen3 model writes in the same tag is read too`() {
        val read = ToolCallParser.parse(call("{\"name\": \"read_note\", \"arguments\": {\"path\": \"a.md\"}}"))!!
        assertEquals("a.md", read.argument("path"))
    }

    @Test
    fun `the call stays out of what the user sees`() {
        val text = "잠시만요. " + call("<function=search_notes>\n<parameter=query>\n월세\n</parameter>\n</function>")
        assertEquals("잠시만요.", ToolCallParser.textBeforeTool(text))
        assertEquals("잠시만요.", ToolCallParser.stripCalls(text))
        val gate = TagStreamFilter(ToolFormat.QWEN.open, ToolFormat.QWEN.close)
        val seen = text.map { gate.push(it.toString()) }.joinToString("")
        assertEquals("잠시만요. ", seen)
        assertTrue(gate.complete)
    }

    @Test
    fun `a result goes back the way the model learned it`() {
        assertEquals(AiMessage("tool", "x"), ToolFormat.TAG.result("x"))
        assertEquals(AiMessage("user", "<tool_response>\nx\n</tool_response>"), ToolFormat.QWEN.result("x"))
    }

    @Test
    fun `the rules of the prompt hold in both forms`() {
        ToolFormat.entries.forEach { format ->
            val prompt = Prompt.system(AppLanguage.KO, webEnabled = false, tools = format)
            assertTrue(prompt.contains("한국어로만"))
            assertTrue(prompt.contains(format.open))
        }
    }
}
