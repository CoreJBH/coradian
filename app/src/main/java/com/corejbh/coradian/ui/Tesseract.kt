package com.corejbh.coradian.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * The 4D hypercube at the centre of the home screen: sixteen corners, thirty-two
 * struts, projected from four dimensions into the two on screen.
 *
 * The maths is the classic tesseract projection, and it is what makes the shape
 * read as a cube turning itself inside out rather than a tilted box:
 *
 *  1. sixteen corners at every combination of ±1 in x, y, z, w;
 *  2. a rotation in the x–w plane (a second, slower rotation in y–w adds the
 *     drift that keeps the silhouette from ever lining up edge-on);
 *  3. a perspective divide on w with `d4 = 2.8`, which puts the far cell of the
 *     hypercube at roughly half the scale of the near one;
 *  4. a gentle three-axis tilt (yaw ≈ 0.62, pitch ≈ 0.36, roll ≈ 0.10, all
 *     slowly breathing) and a second perspective divide on z with `d3 = 4.0`.
 *
 * The old projection divided w by 3.15 − 0.55·w, a ratio of only 1.4 between the
 * two cells, and held the tilt fixed: at one point in every revolution the
 * corners landed on top of each other and the mark collapsed into a flat square
 * with an X through it. The constants below are pinned by
 * [TesseractTest], which sweeps a full revolution and refuses any angle where
 * the sixteen corners stop being sixteen distinct points.
 *
 * It drifts all the time — slowly, calmly — so the mark is alive while the user
 * reads the screen, and the same figure is used on the splash and the home
 * screen so the hand-over has nothing to jump.
 */
object Tesseract {

    /** Fourth-dimension perspective distance. 2.6–3.0 gives the iconic ratio. */
    const val D4 = 2.8f

    /** Third-dimension perspective distance. */
    const val D3 = 4.0f

    /** Corner coordinates: every combination of ±1 in four axes. */
    val corners: List<FloatArray> = buildList {
        for (x in intArrayOf(-1, 1)) {
            for (y in intArrayOf(-1, 1)) {
                for (z in intArrayOf(-1, 1)) {
                    for (w in intArrayOf(-1, 1)) add(floatArrayOf(x.toFloat(), y.toFloat(), z.toFloat(), w.toFloat()))
                }
            }
        }
    }

    /**
     * Two corners are joined when they differ in exactly one axis — that is what
     * makes a hypercube's 32 edges instead of every-corner-to-every-corner.
     */
    val edges: List<Pair<Int, Int>> = buildList {
        for (a in corners.indices) {
            for (b in a + 1 until corners.size) {
                var differences = 0
                for (axis in 0..3) if (corners[a][axis] != corners[b][axis]) differences++
                if (differences == 1) add(a to b)
            }
        }
    }

    /** One projected corner: screen-space x/y and the depth used for shading. */
    data class Projected(val x: Float, val y: Float, val depth: Float)

    fun project(
        angle: Float,
        yaw: Float,
        pitch: Float,
        roll: Float,
        yw: Float = 0f
    ): List<Projected> {
        val ca = cos(angle); val sa = sin(angle)
        val cw = cos(yw); val sw = sin(yw)
        val cy = cos(yaw); val sy = sin(yaw)
        val cp = cos(pitch); val sp = sin(pitch)
        val cr = cos(roll); val sr = sin(roll)
        return corners.map { corner ->
            val x0 = corner[0]
            val y0 = corner[1]
            val z0 = corner[2]
            val w0 = corner[3]
            // The slow y–w rotation, then the x–w rotation that turns the inner
            // cell inside out, then the w perspective.
            val xa = x0 * cw - w0 * sw
            val wa = x0 * sw + w0 * cw
            val xr = xa * ca - wa * sa
            val wr = xa * sa + wa * ca
            val k4 = 1f / (D4 - wr)
            val x1 = xr * k4
            val y1 = y0 * k4
            val z1 = z0 * k4
            // yaw (around y), pitch (around x), roll (around z).
            val x2 = x1 * cy + z1 * sy
            val z2 = -x1 * sy + z1 * cy
            val y3 = y1 * cp - z2 * sp
            val z3 = y1 * sp + z2 * cp
            val x4 = x2 * cr - y3 * sr
            val y4 = x2 * sr + y3 * cr
            val k3 = 1f / (D3 - z3)
            Projected(x4 * k3, y4 * k3, z3)
        }
    }

    /** The tilt that keeps the mark off-axis and never edge-on, for a given turn. */
    fun tilt(angle: Float): FloatArray = floatArrayOf(
        0.62f + 0.10f * sin(angle * 0.7f),
        0.36f + 0.08f * cos(angle * 0.5f),
        0.10f + 0.05f * sin(angle * 0.35f)
    )

    /** Normalises a projection into the box of [radius] around the origin. */
    fun fit(points: List<Projected>, radius: Float): List<Projected> {
        val maxRadius = points.maxOfOrNull { hypot(it.x, it.y) }?.takeIf { it > 0.0001f } ?: 1f
        val scale = radius / maxRadius
        return points.map { Projected(it.x * scale, it.y * scale, it.depth) }
    }

    /** Projects one turn of the mark, already fitted, ready to draw. */
    fun frame(angle: Float, radius: Float): List<Projected> {
        val tilt = tilt(angle)
        return fit(project(angle, tilt[0], tilt[1], tilt[2], angle * 0.31f), radius)
    }
}

/** Radians per second while nothing is happening: a calm, even drift. */
private const val IDLE_DRIFT = 0.26f

/** Radians per second while a model is answering: a touch livelier, still calm. */
private const val WORKING_DRIFT = 0.34f

/**
 * Draws [Tesseract] and keeps it drifting.
 *
 * [working] is the only thing that changes: the turn quickens very slightly and
 * the glow breathes, so the screen says "the phone is thinking" without the mark
 * ever spinning. Between turns the drift continues at [IDLE_DRIFT], which is
 * what makes the home screen feel alive instead of frozen.
 *
 * [stroke] is the pen weight of the near ends of the struts. A hairline on a
 * black field: at 1.9.dp the mark read as a heavy, glowing cage rather than the
 * drawing it is, so the welcome mark is 1.05.dp and the small marks in the
 * conversation are thinner still. [glow] adds the halo; the mini marks turn it
 * off, because a halo the size of a fingertip is just blur.
 */
@Composable
fun Tesseract(
    modifier: Modifier = Modifier,
    working: Boolean = false,
    glow: Boolean = true,
    stroke: Dp = 1.05.dp
) {
    var angle by remember { mutableFloatStateOf(0.62f) }
    var breathing by remember { mutableFloatStateOf(0f) }
    val active = rememberUpdatedState(working)
    val strokePx = with(LocalDensity.current) { stroke.toPx() }

    LaunchedEffect(Unit) {
        var last = withFrameMillis { it }
        while (true) {
            withFrameMillis { now ->
                val delta = ((now - last).coerceAtMost(64L)) / 1000f
                last = now
                val speed = if (active.value) WORKING_DRIFT else IDLE_DRIFT
                angle = (angle + delta * speed) % (2f * PI.toFloat())
                breathing = (breathing + delta * 0.9f) % (2f * PI.toFloat())
            }
        }
    }

    Canvas(modifier) {
        drawTesseract(angle, strokePx, glow, breathing)
    }
}

private fun DrawScope.drawTesseract(
    angle: Float,
    strokePx: Float,
    glow: Boolean,
    breathing: Float
) {
    val radius = size.minDimension * 0.46f
    val center = Offset(size.width / 2f, size.height / 2f)
    val fitted = Tesseract.frame(angle, radius)
    val points = fitted.map { Offset(center.x + it.x, center.y + it.y) to it }

    val pulse = if (glow) 0.92f + 0.08f * sin(breathing) else 1f

    // A faint halo so the mark sits on the black field instead of floating on it.
    if (glow) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(TesseractInk.Near.copy(alpha = 0.03f), Color.Transparent),
                center = center,
                radius = radius * 1.6f
            ),
            radius = radius * 1.6f,
            center = center
        )
    }

    val depthOrdered = Tesseract.edges
        .map { (a, b) -> Triple((points[a].second.depth + points[b].second.depth) / 2f, a, b) }
        .sortedBy { it.first }

    depthOrdered.forEach { (depth, a, b) ->
        val t = ((depth + 1.2f) / 2.4f).coerceIn(0f, 1f)
        val color = lerp(TesseractInk.Far, TesseractInk.Near, t)
        val alpha = (0.66f + 0.22f * t) * pulse
        val width = strokePx * (0.90f + 0.35f * t)
        val start = points[a].first
        val end = points[b].first

        if (glow && t > 0.45f) {
            drawLine(
                color = color.copy(alpha = alpha * 0.12f),
                start = start,
                end = end,
                strokeWidth = width * 3.2f,
                cap = StrokeCap.Round
            )
        }
        drawLine(
            color = color.copy(alpha = alpha),
            start = start,
            end = end,
            strokeWidth = width,
            cap = StrokeCap.Round
        )
    }

    // Vertex nodes: only the near half, small enough to read as pixels of light.
    points.forEach { (offset, projected) ->
        val t = ((projected.depth + 1.2f) / 2.4f).coerceIn(0f, 1f)
        if (t < 0.4f) return@forEach
        val dot = strokePx * (0.75f + 0.65f * t)
        if (glow) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(TesseractInk.Near.copy(alpha = 0.12f * t * pulse), Color.Transparent),
                    center = offset,
                    radius = dot * 4.5f
                ),
                radius = dot * 4.5f,
                center = offset
            )
        }
        drawCircle(
            color = lerp(TesseractInk.Far, TesseractInk.Near, t).copy(alpha = (0.60f + 0.28f * t) * pulse),
            radius = dot,
            center = offset
        )
    }
}

/** The two strokes of the mark: #00E5FF far, #2CEBFF near. */
private object TesseractInk {
    val Far = Color(0xFF00E5FF)
    val Near = Color(0xFF2CEBFF)
}

/** A one-pixel ring used as the app's "thinking" spinner elsewhere. */
@Composable
fun SoftRing(modifier: Modifier = Modifier, progress: Float) {
    Canvas(modifier) {
        val radius = size.minDimension * 0.42f
        drawCircle(TesseractInk.Near.copy(alpha = 0.14f), radius, style = Stroke(width = 2f))
        drawArc(
            color = Color(0xFF00E5FF),
            startAngle = -90f,
            sweepAngle = max(8f, 360f * progress.coerceIn(0f, 1f)),
            useCenter = false,
            style = Stroke(width = 2f, cap = StrokeCap.Round)
        )
    }
}
