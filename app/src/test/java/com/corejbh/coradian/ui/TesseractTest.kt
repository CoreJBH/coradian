package com.corejbh.coradian.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt

class TesseractTest {

    @Test
    fun `a hypercube has sixteen corners and thirty two edges`() {
        assertEquals(16, Tesseract.corners.size)
        assertEquals(32, Tesseract.edges.size)
    }

    @Test
    fun `every edge joins corners one axis apart`() {
        Tesseract.edges.forEach { (a, b) ->
            val differences = (0..3).count { axis -> Tesseract.corners[a][axis] != Tesseract.corners[b][axis] }
            assertEquals(1, differences)
        }
    }

    @Test
    fun `every corner is the endpoint of four edges`() {
        val degree = IntArray(16)
        Tesseract.edges.forEach { (a, b) -> degree[a]++; degree[b]++ }
        assertTrue(degree.all { it == 4 })
    }

    @Test
    fun `projection stays finite for any angle`() {
        listOf(0f, 0.7f, 1.57f, 3.14f, 4.71f, 6.28f).forEach { angle ->
            val points = Tesseract.project(angle, angle * 0.5f, angle * 0.3f, angle * 0.2f)
            assertEquals(16, points.size)
            assertTrue(points.all { it.x.isFinite() && it.y.isFinite() && it.depth.isFinite() })
        }
    }

    @Test
    fun `projection is deterministic`() {
        val first = Tesseract.project(0.9f, 0.7f, 0.34f, 0.16f)
        val second = Tesseract.project(0.9f, 0.7f, 0.34f, 0.16f)
        first.zip(second).forEach { (a, b) ->
            assertTrue(abs(a.x - b.x) < 1e-6f)
            assertTrue(abs(a.y - b.y) < 1e-6f)
        }
    }

    @Test
    fun `fitting places every point inside the requested radius`() {
        val fitted = Tesseract.fit(Tesseract.project(1.2f, 0.4f, 0.2f, 0.1f), radius = 100f)
        val farthest = fitted.maxOf { kotlin.math.hypot(it.x, it.y) }
        assertTrue(farthest <= 100.5f)
        assertTrue(farthest > 50f)
    }

    @Test
    fun `depth varies, which is what shades the near cube brighter`() {
        val depths = Tesseract.project(0.9f, 0.7f, 0.34f, 0.16f).map { it.depth }
        assertTrue(depths.max() - depths.min() > 0.2f)
    }

    @Test
    fun `a full turn never collapses the sixteen corners into a flat square`() {
        // The v1.1.0 projection held its tilt fixed and divided w by 3.15 - 0.55w,
        // so once every revolution the corners landed on top of each other and the
        // mark drew as a single square with an X through it. Sweep the whole turn
        // and count where the corners actually land: a real hypercube keeps its
        // silhouette at every angle.
        var worst = Int.MAX_VALUE
        var worstAngle = 0f
        for (step in 0 until 720) {
            val angle = step * 2f * PI.toFloat() / 720f
            val points = Tesseract.frame(angle, radius = 1f)
            val distinct = points
                .map { "${(it.x * 100).roundToInt()}:${(it.y * 100).roundToInt()}" }
                .toSet()
                .size
            if (distinct < worst) {
                worst = distinct
                worstAngle = angle
            }
        }
        assertTrue("collapsed to $worst corners at $worstAngle", worst >= 14)
    }

    @Test
    fun `the two cells of the hypercube stay at different scales`() {
        // d4 = 2.8 puts the far cell at roughly half the near cell's size, which is
        // what makes the inner cube read as inside the outer one.
        val farNearRatio = (Tesseract.D4 - 1f) / (Tesseract.D4 + 1f)
        assertEquals(1.8f / 3.8f, farNearRatio, 0.0001f)
    }

    @Test
    fun `the end of a cycle is the beginning of it`() {
        // v1.1.3 wrapped its angle at 2π while the tilt ran at 0.7, 0.5 and 0.35
        // times that angle: the projection at the end of a turn was a different
        // figure than at the start, and the screen showed a snap every twenty-four
        // seconds. Every motion now completes whole cycles inside [Tesseract.PERIOD].
        val start = Tesseract.frame(0f, radius = 1f)
        val end = Tesseract.frame(Tesseract.PERIOD, radius = 1f)
        start.zip(end).forEach { (a, b) ->
            assertTrue(abs(a.x - b.x) < 1e-3f)
            assertTrue(abs(a.y - b.y) < 1e-3f)
            assertTrue(abs(a.depth - b.depth) < 1e-3f)
        }
        val tiltStart = Tesseract.tilt(0f)
        val tiltEnd = Tesseract.tilt(Tesseract.PERIOD)
        tiltStart.zip(tiltEnd).forEach { (a, b) -> assertTrue(abs(a - b) < 1e-3f) }
    }

    @Test
    fun `the mark really moves across a cycle`() {
        val a = Tesseract.frame(0.4f, radius = 1f)
        val b = Tesseract.frame(0.4f + Tesseract.PERIOD / 8f, radius = 1f)
        val moved = a.zip(b).maxOf { (first, second) ->
            abs(first.x - second.x) + abs(first.y - second.y)
        }
        assertTrue("the mark barely moved between two phases", moved > 0.05f)
    }

    @Test
    fun `the shared phase never jumps when it is advanced`() {
        var phase = TesseractMarch.current()
        var now = 1_000_000_000L
        repeat(600) {
            now += 16_000_000L
            val next = TesseractMarch.advance(now, working = it % 2 == 0)
            val delta = if (next >= phase) next - phase else next + Tesseract.PERIOD - phase
            assertTrue("phase jumped by $delta", delta < 0.02f)
            phase = next
        }
    }

    @Test
    fun `the silhouette holds across the whole cycle, not just one turn`() {
        var worst = Int.MAX_VALUE
        for (step in 0 until 720) {
            val phase = step * Tesseract.PERIOD / 720f
            val distinct = Tesseract.frame(phase, radius = 1f)
                .map { "${(it.x * 100).roundToInt()}:${(it.y * 100).roundToInt()}" }
                .toSet()
                .size
            if (distinct < worst) worst = distinct
        }
        assertTrue("collapsed to $worst corners somewhere in the cycle", worst >= 14)
    }
}
