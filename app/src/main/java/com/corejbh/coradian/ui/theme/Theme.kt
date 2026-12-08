package com.corejbh.coradian.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The palette: a near-black field, one neon accent, and a muted scale for
 * everything that is not the thing the user is looking at.
 *
 * Cyan is spent deliberately — links, focus, the active state, the graph — so
 * that when something glows on screen it means something.
 */
object Ink {
    val Night = Color(0xFF05080F)
    val Panel = Color(0xFF090E1A)
    val PanelRaised = Color(0xFF0C1424)
    val CodeField = Color(0xFF060B14)
    val Border = Color(0xFF16283C)
    val BorderBright = Color(0xFF1E4256)
    val Grid = Color(0xFF0D1A28)
    val Cyan = Color(0xFF00E5FF)
    val CyanSoft = Color(0xFF7DEFFF)
    val CyanDeep = Color(0xFF0A6B7A)
    val Text = Color(0xFFD7E6F2)
    val Muted = Color(0xFF7493A8)
    val Dim = Color(0xFF41606F)
    val Danger = Color(0xFFFF5C7A)
    val Amber = Color(0xFFFFC857)
}

val Mono = FontFamily.Monospace
val Sans = FontFamily.SansSerif

/** Small uppercase mono label: section headers, overlines, stats. */
val LabelStyle = TextStyle(
    fontFamily = Mono,
    fontSize = 9.sp,
    lineHeight = 12.sp,
    letterSpacing = 2.2.sp,
    fontWeight = FontWeight.Medium
)

/** Mono text for counts, dates, paths and chips. */
val MetaStyle = TextStyle(
    fontFamily = Mono,
    fontSize = 10.sp,
    lineHeight = 14.sp,
    letterSpacing = 0.6.sp
)

/** The one font that looks like a terminal: used for headings and the editor. */
val HeadingStyle = TextStyle(
    fontFamily = Mono,
    fontWeight = FontWeight.Bold,
    letterSpacing = 0.2.sp
)

@Composable
fun CoradianTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Ink.Cyan,
            onPrimary = Ink.Night,
            secondary = Ink.CyanSoft,
            onSecondary = Ink.Night,
            background = Ink.Night,
            onBackground = Ink.Text,
            surface = Ink.Panel,
            onSurface = Ink.Text,
            surfaceVariant = Ink.PanelRaised,
            onSurfaceVariant = Ink.Muted,
            outline = Ink.Border,
            outlineVariant = Ink.Border,
            error = Ink.Danger,
            onError = Ink.Night
        ),
        typography = Typography(),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(2.dp),
            small = RoundedCornerShape(3.dp),
            medium = RoundedCornerShape(4.dp),
            large = RoundedCornerShape(6.dp),
            extraLarge = RoundedCornerShape(8.dp)
        ),
        content = content
    )
}
