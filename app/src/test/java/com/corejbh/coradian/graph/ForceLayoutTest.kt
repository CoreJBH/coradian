package com.corejbh.coradian.graph

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForceLayoutTest {

    private val ids = listOf("a", "b", "c", "d", "e", "f")
    private val edges = listOf("a" to "b", "b" to "c", "c" to "a", "d" to "a", "e" to "f")

    @Test
    fun `empty input produces an empty layout`() {
        assertTrue(ForceLayout.compute(emptyList(), emptyList(), 100f, 100f).isEmpty())
    }

    @Test
    fun `a single node sits in the centre`() {
        val layout = ForceLayout.compute(listOf("only"), emptyList(), 300f, 200f)
        assertEquals(Vec2(150f, 100f), layout.getValue("only"))
    }

    @Test
    fun `every node is placed with finite coordinates inside the canvas`() {
        val layout = ForceLayout.compute(ids, edges, 320f, 480f)
        assertEquals(ids.toSet(), layout.keys)
        layout.values.forEach { point ->
            assertTrue(point.x.isFinite() && point.y.isFinite())
            assertTrue("x=${point.x}", point.x in 0f..320f)
            assertTrue("y=${point.y}", point.y in 0f..480f)
        }
    }

    @Test
    fun `the same input settles into the same layout`() {
        val first = ForceLayout.compute(ids, edges, 320f, 480f)
        val second = ForceLayout.compute(ids, edges, 320f, 480f)
        ids.forEach { id -> assertEquals(first.getValue(id), second.getValue(id)) }
    }

    @Test
    fun `nodes do not collapse onto one point`() {
        val layout = ForceLayout.compute(ids, edges, 320f, 480f)
        val positions = ids.map { layout.getValue(it) }
        for (i in positions.indices) {
            for (j in i + 1 until positions.size) {
                val dx = positions[i].x - positions[j].x
                val dy = positions[i].y - positions[j].y
                val distance = kotlin.math.sqrt(dx * dx + dy * dy)
                assertFalse("nodes $i and $j overlap", distance < 1f)
            }
        }
    }

    @Test
    fun `edges that are not in the node list are ignored`() {
        val layout = ForceLayout.compute(listOf("a", "b"), listOf("a" to "ghost", "a" to "b"), 200f, 200f)
        assertEquals(setOf("a", "b"), layout.keys)
    }
}
