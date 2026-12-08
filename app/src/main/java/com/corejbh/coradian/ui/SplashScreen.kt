package com.corejbh.coradian.ui

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.R
import com.corejbh.coradian.ui.theme.CyberBackground
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.Mono
import kotlinx.coroutines.delay

/**
 * The launch screen: the card mark sits in a cyan bloom, the name settles, and
 * the app takes over after a beat. It draws the same vector as the icon, so the
 * system splash and this screen look like one continuous launch.
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    var playing by remember { mutableStateOf(false) }
    val progress by animateFloatAsState(
        targetValue = if (playing) 1f else 0f,
        animationSpec = tween(durationMillis = 1000, easing = LinearOutSlowInEasing),
        label = "splash-progress"
    )

    LaunchedEffect(Unit) {
        playing = true
        delay(1300)
        onFinished()
    }

    Box(Modifier.fillMaxSize().background(Ink.Night)) {
        CyberBackground(Modifier.fillMaxSize(), gridStep = 40.dp)

        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val bloom = size.minDimension * 0.52f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Ink.Cyan.copy(alpha = 0.16f), Color.Transparent),
                            center = center,
                            radius = bloom
                        ),
                        radius = bloom,
                        center = center
                    )
                }
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.height(22.dp))
            Text(
                "CORADIAN",
                style = TextStyle(
                    fontFamily = Mono,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 8.sp
                ),
                color = Ink.Cyan,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "OFFLINE MARKDOWN VAULT",
                style = LabelStyle.copy(fontSize = 9.sp, letterSpacing = 3.6.sp),
                color = Ink.Muted
            )
            Spacer(Modifier.height(32.dp))
            Box(Modifier.width(172.dp).height(2.dp).background(Ink.Border)) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress)
                        .background(Brush.horizontalGradient(listOf(Ink.CyanDeep, Ink.Cyan)))
                )
            }
        }

        Text(
            "LOCAL FILES ONLY · NO NETWORK",
            style = LabelStyle.copy(fontSize = 8.sp, letterSpacing = 2.4.sp),
            color = Ink.Dim,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 42.dp)
        )
    }
}
