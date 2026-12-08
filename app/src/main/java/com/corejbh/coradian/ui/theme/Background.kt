package com.corejbh.coradian.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The field every screen sits on: near-black, a faint technical grid, a cyan
 * wash from the top corner, and four corner ticks. It is drawn with one Canvas
 * pass, so it costs nothing per screen and never looks like a solid rectangle.
 */
@Composable
fun CyberBackground(
    modifier: Modifier = Modifier,
    gridStep: Dp = 34.dp
) {
    Canvas(modifier.fillMaxSize()) {
        drawRect(Ink.Night)

        val step = gridStep.toPx()
        val gridColor = Ink.Grid.copy(alpha = 0.8f)
        var x = 0f
        while (x <= size.width) {
            drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            x += step
        }
        var y = 0f
        while (y <= size.height) {
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            y += step
        }

        drawRect(
            Brush.radialGradient(
                colors = listOf(Ink.Cyan.copy(alpha = 0.055f), Color.Transparent),
                center = Offset(size.width * 0.84f, 0f),
                radius = size.maxDimension * 0.85f
            )
        )
        drawRect(
            Brush.verticalGradient(
                colors = listOf(Color.Transparent, Ink.Night.copy(alpha = 0.6f)),
                startY = size.height * 0.55f,
                endY = size.height
            )
        )

        val tick = 12.dp.toPx()
        val inset = 12.dp.toPx()
        val stroke = 1.dp.toPx()
        val tickColor = Ink.Cyan.copy(alpha = 0.3f)
        drawLine(tickColor, Offset(inset, inset), Offset(inset + tick, inset), stroke)
        drawLine(tickColor, Offset(inset, inset), Offset(inset, inset + tick), stroke)
        drawLine(
            tickColor,
            Offset(size.width - inset, size.height - inset),
            Offset(size.width - inset - tick, size.height - inset),
            stroke
        )
        drawLine(
            tickColor,
            Offset(size.width - inset, size.height - inset),
            Offset(size.width - inset, size.height - inset - tick),
            stroke
        )
    }
}
