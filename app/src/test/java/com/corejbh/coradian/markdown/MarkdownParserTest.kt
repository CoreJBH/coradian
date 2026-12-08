package com.corejbh.coradian.markdown

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    private fun plain(blocks: List<MdBlock>): String = buildString {
        blocks.forEach { block ->
            val runs = when (block) {
                is MdBlock.Heading -> block.runs
                is MdBlock.Paragraph -> block.runs
                is MdBlock.Quote -> block.runs
                is MdBlock.ListItem -> block.runs
                else -> emptyList()
            }
            runs.forEach { append(it.text) }
        }
    }

    @Test
    fun `parses headings and strips closing hashes`() {
        val blocks = Markdown.parse("# One\n\n### Three ###\n")
        assertEquals(2, blocks.size)
        val first = blocks[0] as MdBlock.Heading
        assertEquals(1, first.level)
        assertEquals("One", first.runs.single().text)
        assertEquals(3, (blocks[1] as MdBlock.Heading).level)
        assertEquals("Three", (blocks[1] as MdBlock.Heading).runs.single().text)
    }

    @Test
    fun `keeps a single newline inside a paragraph as a line break`() {
        // The editor shows three lines; the preview must show three lines too.
        val source = "미리보기랑\n편집이랑\n다름"
        val blocks = Markdown.parse(source)
        assertEquals(1, blocks.size)
        val paragraph = blocks[0] as MdBlock.Paragraph
        assertEquals(source, paragraph.runs.joinToString("") { it.text })
        assertEquals(2, paragraph.runs.joinToString("") { it.text }.count { it == '\n' })
    }

    @Test
    fun `a blank line is still what separates two paragraphs`() {
        val blocks = Markdown.parse("one\ntwo\n\nthree")
        assertEquals(2, blocks.size)
        assertEquals("one\ntwo", (blocks[0] as MdBlock.Paragraph).runs.joinToString("") { it.text })
        assertEquals("three", (blocks[1] as MdBlock.Paragraph).runs.joinToString("") { it.text })
    }

    @Test
    fun `preview line breaks match the lines that were typed`() {
        val source = buildString {
            append("# 회의 메모\n")
            append("첫째 줄\n")
            append("둘째 줄\n")
            append("\n")
            append("- 항목 하나\n")
            append("- 항목 둘\n")
        }
        val blocks = Markdown.parse(source)
        val preview = blocks.joinToString("\n") { block ->
            when (block) {
                is MdBlock.Heading -> block.runs.joinToString("") { it.text }
                is MdBlock.Paragraph -> block.runs.joinToString("") { it.text }
                is MdBlock.ListItem -> block.runs.joinToString("") { it.text }
                else -> ""
            }
        }
        assertEquals(
            "회의 메모\n첫째 줄\n둘째 줄\n항목 하나\n항목 둘",
            preview
        )
        assertTrue((blocks[1] as MdBlock.Paragraph).runs.joinToString("") { it.text }.contains('\n'))
    }

    @Test
    fun `parses inline emphasis code strike and escapes`() {
        val runs = Markdown.parseInline("a **b** c *d* `e` ~~f~~ \\*literal\\*")
        assertEquals("a b c d e f *literal*", runs.joinToString("") { it.text })
        assertTrue(runs.any { it.text == "b" && it.bold })
        assertTrue(runs.any { it.text == "d" && it.italic })
        assertTrue(runs.any { it.text == "e" && it.code })
        assertTrue(runs.any { it.text == "f" && it.strike })
    }

    @Test
    fun `parses nested bold and italic`() {
        val runs = Markdown.parseInline("**bold *and italic* here**")
        val italic = runs.first { it.italic }
        assertTrue(italic.bold && italic.italic)
        assertEquals("and italic", italic.text)
    }

    @Test
    fun `parses wiki links with alias and missing-target marker data`() {
        val runs = Markdown.parseInline("go [[Target]] or [[Other|shown]]")
        val target = runs.first { it.wiki == "Target" }
        assertEquals("Target", target.text)
        val alias = runs.first { it.wiki == "Other" }
        assertEquals("shown", alias.text)
    }

    @Test
    fun `parses tags only at boundaries`() {
        val runs = Markdown.parseInline("a #tag and #00E5FF but not a#b")
        val tags = runs.filter { it.tag != null }
        assertEquals(1, tags.size)
        assertEquals("tag", tags[0].tag)
        assertEquals("#tag", tags[0].text)
    }

    @Test
    fun `parses markdown links and bare urls`() {
        val link = Markdown.parseInline("[site](https://example.org)").first { it.link != null }
        assertEquals("site", link.text)
        assertEquals("https://example.org", link.link)

        val bare = Markdown.parseInline("see https://example.org now").first { it.link != null }
        assertEquals("https://example.org", bare.link)
    }

    @Test
    fun `parses fenced code with language and keeps its body verbatim`() {
        val blocks = Markdown.parse("```kotlin\nval a = 1\n\nval b = 2\n```\n")
        val code = blocks.single() as MdBlock.Code
        assertEquals("kotlin", code.language)
        assertEquals("val a = 1\n\nval b = 2", code.text)
    }

    @Test
    fun `an unclosed fence runs to the end of the note`() {
        val blocks = Markdown.parse("intro\n\n```\n# not a heading\n")
        assertEquals(2, blocks.size)
        assertEquals("# not a heading", (blocks[1] as MdBlock.Code).text.trimEnd('\n'))
    }

    @Test
    fun `parses bullet ordered nested and task items`() {
        val blocks = Markdown.parse(
            """
            - one
            * two
              - nested
            1. first
            2. second
            - [x] done
            - [ ] todo
            """.trimIndent()
        )
        val items = blocks.map { it as MdBlock.ListItem }
        assertEquals(7, items.size)
        assertEquals(false, items[0].ordered)
        assertEquals(1, items[2].depth)
        assertEquals("nested", items[2].runs.single().text)
        assertEquals(true, items[3].ordered)
        assertEquals(2, items[4].number)
        assertEquals(true, items[5].checked)
        assertEquals(false, items[6].checked)
    }

    @Test
    fun `parses quotes and keeps their line breaks`() {
        val quote = Markdown.parse("> first\n> second\n\nbody").first() as MdBlock.Quote
        assertEquals("first\nsecond", quote.runs.joinToString("") { it.text })
    }

    @Test
    fun `parses horizontal rules but not a bullet list`() {
        val blocks = Markdown.parse("---\n\n- item")
        assertTrue(blocks[0] is MdBlock.Rule)
        assertTrue(blocks[1] is MdBlock.ListItem)
    }

    @Test
    fun `keeps a code block from swallowing a heading after it`() {
        val blocks = Markdown.parse("```\ncode\n```\n## After")
        assertEquals(2, blocks.size)
        assertEquals(2, (blocks[1] as MdBlock.Heading).level)
    }
}
