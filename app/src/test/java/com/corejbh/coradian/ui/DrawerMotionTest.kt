package com.corejbh.coradian.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The drawer's position and the arithmetic a finger applies to it. v1.1.4 added
 * the drag where it should have subtracted it, so a closed drawer could not be
 * pulled open; these tests pin the direction down.
 */
class DrawerMotionTest {

    private val width = 800f

    @Test
    fun `a closed drawer starts at one and an open one at zero`() {
        assertEquals(1f, DrawerMotion.progressFor(open = false), 0f)
        assertEquals(0f, DrawerMotion.progressFor(open = true), 0f)
    }

    @Test
    fun `a rightward drag pulls a closed drawer open`() {
        val after = DrawerMotion.afterDrag(DrawerMotion.CLOSED, 200f, width)
        assertEquals(0.75f, after, 0.0001f)
    }

    @Test
    fun `a leftward drag pushes an open drawer closed`() {
        val after = DrawerMotion.afterDrag(DrawerMotion.OPEN, -200f, width)
        assertEquals(0.25f, after, 0.0001f)
    }

    @Test
    fun `dragging right on a closed drawer cannot go past open`() {
        val after = DrawerMotion.afterDrag(DrawerMotion.CLOSED, 4000f, width)
        assertEquals(DrawerMotion.OPEN, after, 0f)
    }

    @Test
    fun `dragging left on an open drawer cannot go past closed`() {
        val after = DrawerMotion.afterDrag(DrawerMotion.OPEN, -4000f, width)
        assertEquals(DrawerMotion.CLOSED, after, 0f)
    }

    @Test
    fun `a drag of one width crosses the whole drawer`() {
        assertEquals(0f, DrawerMotion.afterDrag(1f, width, width), 0.0001f)
        assertEquals(1f, DrawerMotion.afterDrag(0f, -width, width), 0.0001f)
    }

    @Test
    fun `a width of zero leaves the drawer where it was`() {
        assertEquals(0.5f, DrawerMotion.afterDrag(0.5f, 120f, 0f), 0f)
    }

    @Test
    fun `a release past halfway opens and before it closes`() {
        assertTrue(DrawerMotion.opensOnRelease(0.49f))
        assertFalse(DrawerMotion.opensOnRelease(0.5f))
        assertFalse(DrawerMotion.opensOnRelease(0.9f))
    }

    @Test
    fun `a fully closed drawer is not on screen`() {
        assertTrue(DrawerMotion.onScreen(DrawerMotion.OPEN))
        assertTrue(DrawerMotion.onScreen(0.5f))
        assertFalse(DrawerMotion.onScreen(0.999f))
        assertFalse(DrawerMotion.onScreen(DrawerMotion.CLOSED))
    }

    @Test
    fun `a swipe from closed and back leaves it closed`() {
        // Right by 300 px, then left by 300 px: the drawer returns to its end.
        val out = DrawerMotion.afterDrag(DrawerMotion.CLOSED, 300f, width)
        val back = DrawerMotion.afterDrag(out, -300f, width)
        assertEquals(DrawerMotion.CLOSED, back, 0.0001f)
        assertFalse(DrawerMotion.opensOnRelease(back))
    }
}
