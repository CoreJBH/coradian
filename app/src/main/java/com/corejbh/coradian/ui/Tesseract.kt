package com.corejbh.coradian.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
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
import com.corejbh.coradian.ui.theme.Ink
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * The 4D hypercube at the centre of the home screen: sixteen corners, thirty-two
 * struts, projected from four dimensions into the two on screen.
 *
 * The maths is exactly the mark the design preview showed — a rotation in the
 * fourth axis (x–w), a perspective divide on w, then yaw/pitch/roll in three
 * dimensions and a second perspective divide on z. Edge brightness follows the
 * projected depth, so the far cube fades to teal and the near one burns cyan.
 *
 * It is still while the assistant is idle, and turns while a model is actually
 * generating. That is the whole status indicator: if the cube is moving, the
 * phone is working.
 */
object Tesseract {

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
        roll: Float
    ): List<Projected> {
        val ca = cos(angle); val sa = sin(angle)
        val cy = cos(yaw); val sy = sin(yaw)
        val cp = cos(pitch); val sp = sin(pitch)
        val cr = cos(roll); val sr = sin(roll)
        return corners.map { corner ->
            var x = corner[0]
            var y = corner[1]
            var z = corner[2]
            val w = corner[3]
            // Rotation in the fourth axis, then the w perspective.
            val xr = x * ca - w * sa
            val wr = x * sa + w * ca
            val k4 = 1f / (3.15f - wr * 0.55f)
            x = xr * k4
            y *= k4
            z *= k4
            // yaw (around y), pitch (around x), roll (around z).
            val x1 = x * cy + z * sy
            val z1 = -x * sy + z * cy
            val y1 = y * cp - z1 * sp
            val z2 = y * sp + z1 * cp
            val x2 = x1 * cr - y1 * sr
            val y2 = x1 * sr + y1 * cr
            val k3 = 1f / (3.05f - z2 * 0.5f)
            Projected(x2 * k3, y2 * k3, z2)
        }
    }

    /** Normalises a projection into the box of [radius] around the origin. */
    fun fit(points: List<Projected>, radius: Float): List<Projected> {
        val maxRadius = points.maxOfOrNull { hypot(it.x, it.y) }?.takeIf { it > 0.0001f } ?: 1f
        val scale = radius / maxRadius
        return points.map { Projected(it.x * scale, it.y * scale, it.depth) }
    }
}

@Composable
fun Tesseract(
    modifier: Modifier = Modifier,
    spinning: Boolean,
    glow: Boolean = true
) {
    var angle by remember { mutableFloatStateOf(0.9f) }
    var yaw by remember { mutableFloatStateOf(0.7f) }
    var pitch by remember { mutableFloatStateOf(0.34f) }
    var roll by remember { mutableFloatStateOf(0.16f) }

    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            withFrameMillis { now ->
                val delta = ((now - last).coerceAtMost(48L)) / 1000f
                last = now
                angle = (angle + delta * 0.62f) % (2f * PI.toFloat())
                yaw = (yaw + delta * 0.34f) % (2f * PI.toFloat())
                pitch = (0.34f + 0.10f * sin(angle * 0.7f))
                roll = (0.16f + 0.06f * cos(angle * 0.5f))
            }
        }
    }

    Canvas(modifier) {
        drawTesseract(angle, yaw, pitch, roll, glow)
    }
}

private fun DrawScope.drawTesseract(
    angle: Float,
    yaw: Float,
    pitch: Float,
    roll: Float,
    glow: Boolean
) {
    val radius = size.minDimension * 0.44f
    val center = Offset(size.width / 2f, size.height / 2f)
    val points = Tesseract.fit(Tesseract.project(angle, yaw, pitch, roll), radius)
        .map { Offset(center.x + it.x, center.y + it.y) to it }
    val depthOrdered = Tesseract.edges
        .map { (a, b) -> Triple((points[a].second.depth + points[b].second.depth) / 2f, a, b) }
        .sortedBy { it.first }

    depthOrdered.forEach { (depth, a, b) ->
        val t = ((depth + 1f) / 2f).coerceIn(0f, 1f)
        val color = lerp(Ink.CyanDeep, Ink.Cyan, t * t)
        val alpha = 0.10f + 0.90f * (t * t * t)
        val width = if (t < 0.5f) 1f else 1.6f
        val start = points[a].first
        val end = points[b].first
        if (glow && t > 0.7f) {
            drawLine(
                color = Ink.Cyan.copy(alpha = alpha * 0.18f),
                start = start,
                end = end,
                strokeWidth = width * 4f,
                cap = StrokeCap.Round
            )
        }
        drawLine(color = color.copy(alpha = alpha), start = start, end = end, strokeWidth = width, cap = StrokeCap.Round)
    }

    points.forEach { (offset, projected) ->
        val t = ((projected.depth + 1f) / 2f).coerceIn(0f, 1f)
        if (t < 0.52f) return@forEach
        val dot = 1.4f + 1.9f * t
        if (glow) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Ink.Cyan.copy(alpha = 0.20f * t), Color.Transparent),
                    center = offset,
                    radius = dot * 6f
                ),
                radius = dot * 6f,
                center = offset
            )
        }
        drawCircle(color = lerp(Ink.CyanDeep, Ink.Cyan, t).copy(alpha = 0.35f + 0.65f * t), radius = dot, center = offset)
    }

    // A faint halo ring keeps the mark anchored on a pure black field.
    if (glow) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Ink.Cyan.copy(alpha = 0.07f), Color.Transparent),
                center = center,
                radius = radius * 1.5f
            ),
            radius = radius * 1.5f,
            center = center
        )
    }
}

/** A one-pixel ring used as the app's "thinking" spinner elsewhere. */
@Composable
fun SoftRing(modifier: Modifier = Modifier, progress: Float) {
    Canvas(modifier) {
        val radius = size.minDimension * 0.42f
        drawCircle(Ink.Cyan.copy(alpha = 0.14f), radius, style = Stroke(width = 2f))
        drawArc(
            color = Ink.Cyan,
            startAngle = -90f,
            sweepAngle = max(8f, 360f * progress.coerceIn(0f, 1f)),
            useCenter = false,
            style = Stroke(width = 2f, cap = StrokeCap.Round)
        )
    }
}
