package com.corejbh.coradian.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * The field every screen sits on: nothing.
 *
 * v1.1.0 removed the grid, the corner ticks and the cyan wash. The background is
 * pure `#000000` so the interface reads as one black surface with glowing cyan
 * on it; the only light on screen is what the content itself emits. The one
 * concession is an almost invisible bloom behind the top bar, which keeps the
 * black from looking like an unlit rectangle on OLED.
 */
@Composable
fun CyberBackground(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        drawRect(Ink.Night)
        drawRect(
            Brush.radialGradient(
                colors = listOf(Ink.Cyan.copy(alpha = 0.035f), Color.Transparent),
                center = Offset(size.width * 0.5f, 0f),
                radius = size.maxDimension * 0.62f
            )
        )
    }
}
