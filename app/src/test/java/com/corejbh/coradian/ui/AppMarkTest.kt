package com.corejbh.coradian.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The splash mark's geometry. v1.1.10 and earlier drew the back card from x 36
 * while the launcher vector draws it from x 30, so the left 6 icon units of the
 * card were missing and the mark sat off-centre inside a box measured from the
 * gap (x 35.8–80.2, y 25–85.2) instead of from the cards themselves. These tests
 * pin the shapes to the vector and the box to the shapes.
 */
class AppMarkTest {

    private val epsilon = 0.0001f

    @Test
    fun `the tight box is the tight box of the three shapes`() {
        val xs = listOf(AppMark.BACK_LEFT, AppMark.BACK_RIGHT, AppMark.FRONT_LEFT, AppMark.FRONT_RIGHT)
        val ys = listOf(AppMark.BACK_TOP, AppMark.BACK_BOTTOM, AppMark.FRONT_TOP, AppMark.FRONT_BOTTOM)
        assertEquals(xs.min(), AppMark.LEFT, 0f)
        assertEquals(xs.max(), AppMark.RIGHT, 0f)
        assertEquals(ys.min(), AppMark.TOP, 0f)
        assertEquals(ys.max(), AppMark.BOTTOM, 0f)
    }

    @Test
    fun `the back card keeps its drawn left edge`() {
        // The vector draws M36,25 as a corner arc start, not as the left edge:
        // the card's own rectangle starts at x 30.
        assertEquals(30f, AppMark.BACK_LEFT, 0f)
        assertEquals(30f, AppMark.LEFT, 0f)
    }

    @Test
    fun `the gap never enlarges the box`() {
        assertTrue(AppMark.GAP_LEFT >= AppMark.LEFT)
        assertTrue(AppMark.GAP_TOP >= AppMark.TOP)
        assertTrue(AppMark.GAP_RIGHT >= AppMark.RIGHT)
        assertTrue(AppMark.GAP_BOTTOM >= AppMark.BOTTOM)
    }

    @Test
    fun `the aspect is 48 by 58, not the old 44_4 by 60_2`() {
        assertEquals(48f, AppMark.WIDTH, 0f)
        assertEquals(58f, AppMark.HEIGHT, 0f)
        assertEquals(48f / 58f, AppMark.ASPECT, epsilon)
        assertTrue(AppMark.ASPECT > 0.8f)
    }

    @Test
    fun `a tall canvas fits the width and centres the rest`() {
        // The splash asks for 132 dp tall, so height is the loose axis: the mark
        // fills the width and the spare height is split evenly above and below.
        val frame = AppMark.frame(width = 120f, height = 200f)
        assertEquals(120f / 48f, frame.scale, epsilon)
        assertEquals(0f, frame.x(AppMark.LEFT), epsilon)
        assertEquals(120f, frame.x(AppMark.RIGHT), epsilon)
        assertEquals((200f - 58f * frame.scale) / 2f, frame.y(AppMark.TOP), epsilon)
        assertEquals(200f - (200f - 58f * frame.scale) / 2f, frame.y(AppMark.BOTTOM), epsilon)
    }

    @Test
    fun `a wide canvas fits the height and centres the rest`() {
        val frame = AppMark.frame(width = 400f, height = 58f)
        assertEquals(1f, frame.scale, epsilon)
        assertEquals(0f, frame.y(AppMark.TOP), epsilon)
        assertEquals(58f, frame.y(AppMark.BOTTOM), epsilon)
        assertEquals((400f - 48f) / 2f, frame.x(AppMark.LEFT), epsilon)
        assertEquals(400f - (400f - 48f) / 2f, frame.x(AppMark.RIGHT), epsilon)
    }

    @Test
    fun `nothing the mark draws lands outside the canvas`() {
        // The sizes the splash can hand it: 132 dp tall at any density, plus a
        // few odd ones in case a caller sizes the Canvas itself.
        val sizes = listOf(132f to 109.24f, 528f to 436.97f, 32f to 26.48f, 1000f to 1000f)
        for ((width, height) in sizes) {
            val frame = AppMark.frame(width, height)
            for (x in listOf(AppMark.BACK_LEFT, AppMark.BACK_RIGHT, AppMark.FRONT_LEFT, AppMark.FRONT_RIGHT)) {
                assertTrue("x=$x at ${width}x$height", frame.x(x) >= -epsilon)
                assertTrue("x=$x at ${width}x$height", frame.x(x) <= width + epsilon)
            }
            for (y in listOf(AppMark.BACK_TOP, AppMark.BACK_BOTTOM, AppMark.FRONT_TOP, AppMark.FRONT_BOTTOM)) {
                assertTrue("y=$y at ${width}x$height", frame.y(y) >= -epsilon)
                assertTrue("y=$y at ${width}x$height", frame.y(y) <= height + epsilon)
            }
        }
    }

    @Test
    fun `one axis is always filled exactly`() {
        for ((width, height) in listOf(120f to 200f, 400f to 58f, 132f to 132f)) {
            val frame = AppMark.frame(width, height)
            val drawn = frame.x(AppMark.RIGHT) - frame.x(AppMark.LEFT) - width
            val spansWidth = kotlin.math.abs(drawn) < epsilon
            val tall = frame.y(AppMark.BOTTOM) - frame.y(AppMark.TOP) - height
            assertTrue(
                "$width x $height fills neither axis",
                spansWidth || kotlin.math.abs(tall) < epsilon
            )
        }
    }

    @Test
    fun `the mark keeps its proportions at any canvas size`() {
        for ((width, height) in listOf(120f to 200f, 400f to 58f, 132f to 132f)) {
            val frame = AppMark.frame(width, height)
            val drawnWidth = frame.x(AppMark.RIGHT) - frame.x(AppMark.LEFT)
            val drawnHeight = frame.y(AppMark.BOTTOM) - frame.y(AppMark.TOP)
            assertEquals(drawnWidth / drawnHeight, AppMark.ASPECT, epsilon)
        }
    }
}
