package com.corejbh.coradian.ui

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.Mono
import kotlinx.coroutines.delay
import kotlin.math.min

/**
 * The launch screen: black, the app's own mark, the name, and a hairline that
 * fills once.
 *
 * The mark is the launcher icon — two rounded cards, the back one `#168296` and
 * the front one `#00D8EB`, with the gap between them cut out — drawn solid and
 * upright at the same weight the system shows on the splash, so the hand-over
 * from the system window to this screen has nothing to redraw.
 *
 * The screen fades straight into the home screen, which is already drawing the
 * hypercube underneath it, so the transition reads as one continuous field
 * rather than two screens.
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
        delay(820)
        onFinished()
    }

    Box(Modifier.fillMaxSize().background(Ink.Night)) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Ink.Cyan.copy(alpha = 0.08f), Color.Transparent),
                    center = center,
                    radius = size.minDimension * 0.42f
                ),
                radius = size.minDimension * 0.42f,
                center = center
            )
        }

        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AppMark(
                Modifier
                    .height(132.dp)
                    .aspectRatio(AppMark.ASPECT)
            )
            Spacer(Modifier.height(30.dp))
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
            Spacer(Modifier.height(28.dp))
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

/**
 * The launcher mark as Compose geometry: the same two cards
 * `res/drawable/ic_launcher_foreground.xml` draws, with the gap between them
 * cut out of the back card so the two layers read as two layers on any
 * background.
 */
object AppMark {
    /** width / height of the mark's tight bounding box (44.4 × 60.2 in icon units). */
    const val ASPECT = 44.4f / 60.2f
}

@Composable
fun AppMark(modifier: Modifier = Modifier) {
    Canvas(modifier) { drawAppMark() }
}

private fun DrawScope.drawAppMark() {
    // Icon units: the 108 × 108 launcher canvas, mark occupying x 35.8–80.2,
    // y 25–85.2.
    val markWidth = 44.4f
    val markHeight = 60.2f
    val scaleFactor = min(size.width / markWidth, size.height / markHeight)
    val left = (size.width - markWidth * scaleFactor) / 2f - 35.8f * scaleFactor
    val top = (size.height - markHeight * scaleFactor) / 2f - 25f * scaleFactor

    translate(left = left, top = top) {
        scale(scaleFactor, pivot = Offset.Zero) {
            val back = rounded(36f, 25f, 70f, 75f, 6f)
            val gap = rounded(35.8f, 30.8f, 80.2f, 85.2f, 7f)
            back.op(back, gap, PathOperation.Difference)
            drawPath(back, Color(0xFF168296))
            drawPath(rounded(38f, 33f, 78f, 83f, 6f), Color(0xFF00D8EB))
        }
    }
}

private fun rounded(x0: Float, y0: Float, x1: Float, y1: Float, radius: Float): Path =
    Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(x0, y0, x1, y1),
                cornerRadius = CornerRadius(radius, radius)
            )
        )
    }
