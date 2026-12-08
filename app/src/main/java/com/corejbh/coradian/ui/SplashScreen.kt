package com.corejbh.coradian.ui

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.Mono
import kotlinx.coroutines.delay

/**
 * The launch screen, after v1.1.0's rewrite: black, the mark, the name, and a
 * hairline that fills once. No grid, no tagline block, no statistics — the first
 * thing the user sees is the same black field the app itself is, with the cyan
 * mark in the middle of it.
 *
 * It stays for well under a second and hands over without a fade out to another
 * coloured screen, so the icon the system drew on the splash is followed by the
 * same mark in the same place.
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    var playing by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(
        targetValue = if (playing) 1f else 0f,
        animationSpec = tween(durationMillis = 620, easing = LinearOutSlowInEasing),
        label = "splash-progress"
    )

    LaunchedEffect(Unit) {
        playing = true
        delay(900)
        onFinished()
    }

    Box(Modifier.fillMaxSize().background(Ink.Night)) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Ink.Cyan.copy(alpha = 0.10f), Color.Transparent),
                    center = center,
                    radius = size.minDimension * 0.45f
                ),
                radius = size.minDimension * 0.45f,
                center = center
            )
        }

        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
                TesseractMini(Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(26.dp))
            Text(
                "CORADIAN",
                style = TextStyle(
                    fontFamily = Mono,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 9.sp
                ),
                color = Ink.Cyan
            )
            Spacer(Modifier.height(26.dp))
            Box(Modifier.width(120.dp).height(1.dp).background(Ink.Border)) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress)
                        .background(Ink.Cyan)
                )
            }
        }
    }
}

/** The same hypercube, still, at splash size. */
@Composable
private fun TesseractMini(modifier: Modifier) {
    Canvas(modifier) {
        val points = Tesseract.fit(Tesseract.project(0.9f, 0.7f, 0.34f, 0.16f), size.minDimension * 0.42f)
            .map { Offset(size.width / 2f + it.x, size.height / 2f + it.y) to it }
        Tesseract.edges.forEach { (a, b) ->
            val depth = (points[a].second.depth + points[b].second.depth) / 2f
            val t = ((depth + 1f) / 2f).coerceIn(0f, 1f)
            drawLine(
                color = Ink.Cyan.copy(alpha = 0.15f + 0.8f * t * t),
                start = points[a].first,
                end = points[b].first,
                strokeWidth = if (t > 0.5f) 1.4f else 1f
            )
        }
    }
}
