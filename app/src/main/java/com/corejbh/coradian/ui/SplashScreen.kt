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
    /**
     * The three shapes in icon units, exactly as `res/drawable/ic_launcher_foreground.xml`
     * draws them on its 108 × 108 canvas: the back card, the gap cut out of it, and
     * the front card. Compose and the vector cannot share a file, so these numbers
     * are the one place to change both, and `AppMarkTest` holds them to the box below.
     */
    const val BACK_LEFT = 30f
    const val BACK_TOP = 25f
    const val BACK_RIGHT = 70f
    const val BACK_BOTTOM = 75f
    const val BACK_RADIUS = 6f

    const val GAP_LEFT = 35.8f
    const val GAP_TOP = 30.8f
    const val GAP_RIGHT = 80.2f
    const val GAP_BOTTOM = 85.2f
    const val GAP_RADIUS = 7f

    const val FRONT_LEFT = 38f
    const val FRONT_TOP = 33f
    const val FRONT_RIGHT = 78f
    const val FRONT_BOTTOM = 83f
    const val FRONT_RADIUS = 6f

    /**
     * The mark's tight visible box: what the cards paint, with the gap's larger
     * rect left out because it only removes pixels. x 30–78, y 25–83.
     * (`minOf`/`maxOf` are calls and cannot stand in a `const`, so the corners are
     * named directly; `AppMarkTest` checks they are still the tight box of all three
     * shapes, so a card moved here without the box following fails the build.)
     */
    const val LEFT = BACK_LEFT
    const val TOP = BACK_TOP
    const val RIGHT = FRONT_RIGHT
    const val BOTTOM = FRONT_BOTTOM
    const val WIDTH = RIGHT - LEFT
    const val HEIGHT = BOTTOM - TOP

    /** width / height of the mark's tight bounding box (48 × 58 in icon units). */
    const val ASPECT = WIDTH / HEIGHT

    /**
     * Where that box lands inside a canvas of [width] × [height] pixels: the
     * largest uniform scale that fits, centred.
     */
    fun frame(width: Float, height: Float): Frame {
        val scale = min(width / WIDTH, height / HEIGHT)
        return Frame(
            scale = scale,
            left = (width - WIDTH * scale) / 2f - LEFT * scale,
            top = (height - HEIGHT * scale) / 2f - TOP * scale
        )
    }

    /** A placement: icon unit → pixel is `x * scale + left`, `y * scale + top`. */
    data class Frame(val scale: Float, val left: Float, val top: Float) {
        fun x(icon: Float): Float = left + icon * scale
        fun y(icon: Float): Float = top + icon * scale
    }
}

@Composable
fun AppMark(modifier: Modifier = Modifier) {
    Canvas(modifier) { drawAppMark() }
}

private fun DrawScope.drawAppMark() {
    // Icon units: the 108 × 108 launcher canvas. The back card keeps the whole
    // 30–70 it is drawn with in the vector (v1.1.10 and earlier started it at
    // 36, which cut its left edge away), and the box the mark is centred on is
    // what it actually paints — x 30–78, y 25–83 — not the gap's larger rect.
    val frame = AppMark.frame(size.width, size.height)
    val backCard = rounded(
        AppMark.BACK_LEFT, AppMark.BACK_TOP, AppMark.BACK_RIGHT, AppMark.BACK_BOTTOM,
        AppMark.BACK_RADIUS
    )
    val gap = rounded(
        AppMark.GAP_LEFT, AppMark.GAP_TOP, AppMark.GAP_RIGHT, AppMark.GAP_BOTTOM,
        AppMark.GAP_RADIUS
    )
    val frontCard = rounded(
        AppMark.FRONT_LEFT, AppMark.FRONT_TOP, AppMark.FRONT_RIGHT, AppMark.FRONT_BOTTOM,
        AppMark.FRONT_RADIUS
    )
    backCard.op(backCard, gap, PathOperation.Difference)

    translate(left = frame.left, top = frame.top) {
        scale(frame.scale, pivot = Offset.Zero) {
            drawPath(backCard, Color(0xFF168296))
            drawPath(frontCard, Color(0xFF00D8EB))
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
