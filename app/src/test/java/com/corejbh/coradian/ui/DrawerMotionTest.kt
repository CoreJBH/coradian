package com.corejbh.coradian.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The drawer's position and the arithmetic a finger applies to it. v1.1.4 added
 * the drag where it should have subtracted it, so a closed drawer could not be
 * pulled open; these tests pin the direction down. v1.1.6 made the release
 * eager, so they also pin how far a pull has to go.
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
    fun `a quarter of the width opens a closed drawer`() {
        // 25% pulled: what a thumb does without aiming at the far side.
        assertTrue(DrawerMotion.opensOnRelease(0.75f, fromOpen = false, widthPx = width))
    }

    @Test
    fun `a tenth of the width leaves a closed drawer closed`() {
        assertFalse(DrawerMotion.opensOnRelease(0.90f, fromOpen = false, widthPx = width))
    }

    @Test
    fun `the open and closed thresholds sit the same distance from their own end`() {
        val share = DrawerMotion.SETTLE_SHARE
        // Closed: exactly the share pulled is enough, a hair less is not.
        assertTrue(DrawerMotion.opensOnRelease(1f - share - 0.001f, fromOpen = false, widthPx = width))
        assertFalse(DrawerMotion.opensOnRelease(1f - share, fromOpen = false, widthPx = width))
        // Open: exactly the share pushed still falls back open, a hair more closes.
        assertTrue(DrawerMotion.opensOnRelease(share, fromOpen = true, widthPx = width))
        assertFalse(DrawerMotion.opensOnRelease(share + 0.001f, fromOpen = true, widthPx = width))
    }

    @Test
    fun `a drawer that barely moved stays where it was`() {
        assertFalse(DrawerMotion.opensOnRelease(0.99f, fromOpen = false, widthPx = width))
        assertTrue(DrawerMotion.opensOnRelease(0.01f, fromOpen = true, widthPx = width))
    }

    @Test
    fun `a short pull with a flick opens a closed drawer`() {
        // 10% out, released at 1600 px/s: a flick decides it, not the distance.
        val after = DrawerMotion.afterDrag(DrawerMotion.CLOSED, 0.10f * width, width)
        assertTrue(
            DrawerMotion.opensOnRelease(after, fromOpen = false, flingVelocityPx = 1600f, widthPx = width)
        )
    }

    @Test
    fun `a short push with a flick closes an open drawer`() {
        val after = DrawerMotion.afterDrag(DrawerMotion.OPEN, -0.10f * width, width)
        assertFalse(
            DrawerMotion.opensOnRelease(after, fromOpen = true, flingVelocityPx = -1600f, widthPx = width)
        )
    }

    @Test
    fun `a slow drag is decided by distance and not by its direction`() {
        // A slow leftward drift on a drawer pulled out 30%: the distance wins.
        assertTrue(
            DrawerMotion.opensOnRelease(0.70f, fromOpen = false, flingVelocityPx = -120f, widthPx = width)
        )
        // A slow rightward drift on a drawer pushed in 30%: the distance wins.
        assertFalse(
            DrawerMotion.opensOnRelease(0.30f, fromOpen = true, flingVelocityPx = 120f, widthPx = width)
        )
    }

    @Test
    fun `a flick is measured in widths so a narrow drawer needs the same speed`() {
        // 600 px/s is 0.75 widths a second on an 800 px drawer: not a flick.
        assertFalse(
            DrawerMotion.opensOnRelease(0.95f, fromOpen = false, flingVelocityPx = 600f, widthPx = width)
        )
        // The same 600 px/s on a 500 px drawer is 1.2 widths: a flick.
        assertTrue(
            DrawerMotion.opensOnRelease(0.95f, fromOpen = false, flingVelocityPx = 600f, widthPx = 500f)
        )
    }

    @Test
    fun `a flick on a zero-width drawer does not divide by zero`() {
        assertFalse(DrawerMotion.opensOnRelease(0.9f, fromOpen = false, flingVelocityPx = 4000f, widthPx = 0f))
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
        assertFalse(DrawerMotion.opensOnRelease(back, fromOpen = false, widthPx = width))
    }
}
