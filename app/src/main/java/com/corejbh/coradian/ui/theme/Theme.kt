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
 * The palette: pure black and one cyan.
 *
 * Every text run, icon and rule in the app is a shade of `#00D8EB`; there is no
 * grey, no white, no second accent. Depth comes from opacity and from the glow
 * around things that matter, the way a Codec screen reads — not from panels of a
 * different colour. Destructive actions are not red for the same reason: the
 * wording carries the warning, and the palette stays one colour.
 */
object Ink {
    val Night = Color(0xFF000000)
    val Panel = Color(0xFF05090B)
    val PanelRaised = Color(0xFF0A0F14)
    val CodeField = Color(0xFF03070A)
    val Border = Color(0xFF10333D)
    val BorderBright = Color(0xFF1B5C6C)
    val Grid = Color(0xFF041216)

    /** Primary cyan, the ink everything is written in. */
    val Cyan = Color(0xFF00D8EB)

    /** Brighter cyan for the thing being looked at. */
    val CyanSoft = Color(0xFF2CEBFF)

    /** The dim teal behind everything else. */
    val CyanDeep = Color(0xFF168296)

    val Text = Color(0xFF00D8EB)
    val Muted = Color(0xFF5EC8D6)
    val Dim = Color(0xFF1A7080)

    /** Destructive actions keep the palette; only their wording carries weight. */
    val Danger = Color(0xFF2CEBFF)
    val Amber = Color(0xFF2CEBFF)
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
