package com.corejbh.coradian.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

/**
 * The Coradian mark: five notes on a ring, linked around and into a central
 * note — a constellation, a graph, or a circuit depending on how you read it.
 *
 * The same geometry is used by the launcher icon and the splash, drawn here on
 * a Canvas so it can animate in without shipping a second set of images.
 */
private val RING_ANGLES = floatArrayOf(-90f, -18f, 54f, 126f, 198f)

@Composable
fun ConstellationMark(
    modifier: Modifier = Modifier,
    progress: Float = 1f,
    showGlow: Boolean = true,
    showRadar: Boolean = false
) {
    val p = progress.coerceIn(0f, 1f)
    Canvas(modifier) {
        val s = size.minDimension
        val center = Offset(size.width / 2f, size.height / 2f)
        val ringRadius = s * 0.33f
        val nodeRadius = s * 0.043f

        val ring = RING_ANGLES.map { degrees ->
            val rad = Math.toRadians(degrees.toDouble())
            center + Offset((cos(rad) * ringRadius).toFloat(), (sin(rad) * ringRadius).toFloat())
        }
        val nodes = ring + center

        if (showRadar) {
            listOf(1.18f, 1.45f, 1.78f).forEach { scale ->
                drawCircle(
                    color = Ink.Cyan.copy(alpha = 0.06f),
                    radius = ringRadius * scale,
                    center = center,
                    style = Stroke(width = s * 0.004f)
                )
            }
            drawCircle(
                color = Ink.Cyan.copy(alpha = 0.08f),
                radius = ringRadius,
                center = center,
                style = Stroke(width = s * 0.0025f)
            )
        }

        val edges = listOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 4, 4 to 0,
            5 to 0, 5 to 1, 5 to 2, 5 to 3, 5 to 4
        )
        edges.forEachIndexed { index, (a, b) ->
            val reveal = (p * (edges.size + 2) - index).coerceIn(0f, 1f)
            if (reveal <= 0f) return@forEachIndexed
            val start = nodes[a]
            val end = nodes[b]
            val partial = start + (end - start) * reveal
            if (showGlow) {
                drawLine(Ink.Cyan.copy(alpha = 0.13f), start, partial, strokeWidth = s * 0.022f)
            }
            drawLine(Ink.Cyan.copy(alpha = 0.85f), start, partial, strokeWidth = s * 0.0055f)
        }

        nodes.forEachIndexed { index, position ->
            val threshold = 0.30f + index * 0.055f
            val appear = ((p - threshold) / 0.22f).coerceIn(0f, 1f)
            if (appear <= 0f) return@forEachIndexed
            val isCenter = index == 5
            val radius = if (isCenter) nodeRadius * 1.3f else nodeRadius
            val glowRadius = if (isCenter) s * 0.17f else s * 0.10f
            if (showGlow) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Ink.Cyan.copy(alpha = 0.42f * appear),
                            Ink.Cyan.copy(alpha = 0.10f * appear),
                            Color.Transparent
                        ),
                        center = position,
                        radius = glowRadius
                    ),
                    radius = glowRadius,
                    center = position
                )
            }
            drawCircle(
                color = Ink.Cyan.copy(alpha = 0.95f * appear),
                radius = radius,
                center = position,
                style = Stroke(width = s * 0.008f)
            )
            drawCircle(Ink.Night, radius = radius * 0.72f, center = position)
            drawCircle(Ink.CyanSoft.copy(alpha = appear), radius = radius * 0.4f, center = position)
            if (isCenter) {
                drawCircle(Color.White.copy(alpha = 0.85f * appear), radius = radius * 0.16f, center = position)
            }
        }
    }
}
