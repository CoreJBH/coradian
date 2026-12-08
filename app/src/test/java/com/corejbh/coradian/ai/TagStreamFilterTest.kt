package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TagStreamFilterTest {

    @Test
    fun `passes ordinary text straight through`() {
        val filter = TagStreamFilter()
        assertEquals("Hello ", filter.push("Hello "))
        assertEquals("world", filter.push("world"))
        assertFalse(filter.hasTag)
        assertFalse(filter.complete)
    }

    @Test
    fun `holds back a partial opening tag`() {
        val filter = TagStreamFilter()
        assertEquals("Look", filter.push("Look<to"))
        assertEquals("", filter.push("ol>{\"name\""))
        assertTrue(filter.hasTag)
        assertFalse(filter.complete)
    }

    @Test
    fun `hides the whole call and reports completion`() {
        val filter = TagStreamFilter()
        filter.push("Answer. <tool>{\"name\":")
        assertEquals("", filter.push("\"search_notes\"}"))
        assertFalse(filter.complete)
        assertEquals("", filter.push("</tool>"))
        assertTrue(filter.complete)
    }

    @Test
    fun `flush releases text held back at the end`() {
        val filter = TagStreamFilter()
        assertEquals("abc", filter.push("abc<"))
        assertEquals("<", filter.flush())
    }

    @Test
    fun `never emits a tag even when it is split per character`() {
        val filter = TagStreamFilter()
        val visible = StringBuilder()
        "hi <tool>{\"name\":\"web_search\"}</tool> done".forEach { char ->
            visible.append(filter.push(char.toString()))
        }
        assertEquals("hi  done", visible.toString())
        assertTrue(filter.complete)
    }
}
