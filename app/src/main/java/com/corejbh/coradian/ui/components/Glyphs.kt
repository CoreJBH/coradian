package com.corejbh.coradian.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.corejbh.coradian.ui.theme.Ink

/**
 * The app's icons, drawn rather than imported.
 *
 * Every glyph is a handful of lines on a 24-unit grid, which is what the design
 * asks for: a thin cyan outline with no fill and no second weight. Drawing them
 * also keeps `material-icons-extended` — several megabytes of vectors the app
 * would use four of — out of the APK.
 */
enum class Glyph {
    SIDEBAR, DOTS, SEARCH, PLUS, FOLDER, FILE, GRAPH, GEAR, CLIP, SEND,
    CHEVRON_RIGHT, CHEVRON_DOWN, BACK, TRASH, PENCIL, DOWNLOAD, WEB, MIC,
    NOTE_NEW, FOLDER_NEW, CLOSE, CHECK, SHARE, IMPORT, EXPORT, REFRESH, STAR, MOVE, GRIP,
    BOLT
}

@Composable
fun GlyphIcon(
    glyph: Glyph,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = Ink.Muted,
    strokeWidth: Float = 1.7f,
    iconSize: Dp = 24.dp,
    onClick: (() -> Unit)? = null
) {
    val description = contentDescription
    val box = if (onClick != null) {
        modifier.size(iconSize).clickable(onClick = onClick)
    } else {
        modifier.size(iconSize)
    }
    Box(
        box.semantics { if (description != null) this.contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(iconSize)) {
            val unit = size.minDimension / 24f
            drawGlyph(glyph, tint, strokeWidth * unit)
        }
    }
}

private fun DrawScope.drawGlyph(glyph: Glyph, color: Color, w: Float) {
    val s = size.minDimension / 24f
    fun px(x: Float, y: Float) = Offset(x * s, y * s)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
        drawLine(color, px(x1, y1), px(x2, y2), strokeWidth = w, cap = StrokeCap.Round)

    when (glyph) {
        Glyph.SIDEBAR -> {
            drawRoundRect(
                color = color,
                topLeft = px(3f, 4.5f),
                size = Size(18 * s, 15 * s),
                cornerRadius = CornerRadius(2 * s),
                style = Stroke(width = w)
            )
            line(9f, 4.5f, 9f, 19.5f)
        }
        Glyph.DOTS -> {
            listOf(7f, 12f, 17f).forEach { y ->
                drawCircle(color, radius = 1.5f * s, center = px(12f, y))
            }
        }
        Glyph.SEARCH -> {
            drawCircle(color, radius = 5.4f * s, center = px(10.5f, 10.5f), style = Stroke(width = w))
            line(14.6f, 14.6f, 19.5f, 19.5f)
        }
        Glyph.PLUS -> {
            line(5f, 12f, 19f, 12f)
            line(12f, 5f, 12f, 19f)
        }
        Glyph.CLOSE -> {
            line(6f, 6f, 18f, 18f)
            line(18f, 6f, 6f, 18f)
        }
        Glyph.CHECK -> {
            line(5f, 12.5f, 10f, 17.5f)
            line(10f, 17.5f, 19f, 6.5f)
        }
        Glyph.FOLDER -> {
            line(3.5f, 8f, 3.5f, 6.5f)
            line(3.5f, 6.5f, 9.5f, 6.5f)
            line(9.5f, 6.5f, 11f, 8.5f)
            drawRoundRect(
                color = color,
                topLeft = px(3.5f, 8.5f),
                size = Size(17 * s, 10 * s),
                cornerRadius = CornerRadius(2 * s),
                style = Stroke(width = w)
            )
        }
        Glyph.FILE -> {
            line(6f, 4f, 14f, 4f)
            line(14f, 4f, 18f, 8f)
            line(18f, 8f, 18f, 20f)
            line(18f, 20f, 6f, 20f)
            line(6f, 20f, 6f, 4f)
            line(14f, 4f, 14f, 8f)
            line(14f, 8f, 18f, 8f)
            line(8.5f, 13f, 15.5f, 13f)
            line(8.5f, 16.5f, 15.5f, 16.5f)
        }
        Glyph.GRAPH -> {
            val a = px(12.5f, 4.5f)
            val b = px(19.5f, 19f)
            val c = px(4.8f, 18f)
            drawLine(color, a, b, w, StrokeCap.Round)
            drawLine(color, b, c, w, StrokeCap.Round)
            drawLine(color, c, a, w, StrokeCap.Round)
            listOf(a, b, c).forEach { drawCircle(color, radius = 2.2f * s, center = it) }
        }
        Glyph.GEAR -> {
            listOf(7f to 0.66f, 12f to 0.34f, 17f to 0.70f).forEach { (y, knob) ->
                line(4f, y, 20f, y)
                drawCircle(color, radius = 1.9f * s, center = px(4f + 16f * knob, y))
            }
        }
        Glyph.CLIP -> {
            // A paperclip: two arcs and a stem.
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(15.5f * s, 7.5f * s)
                lineTo(8.5f * s, 14.5f * s)
                cubicTo(6.2f * s, 16.8f * s, 9.2f * s, 19.8f * s, 11.5f * s, 17.5f * s)
                lineTo(18f * s, 11f * s)
                cubicTo(20.4f * s, 8.6f * s, 17f * s, 5.2f * s, 14.6f * s, 7.6f * s)
                lineTo(8.2f * s, 14f * s)
            }
            drawPath(path, color, style = Stroke(width = w, cap = StrokeCap.Round))
        }
        Glyph.SEND -> {
            line(12f, 19f, 12f, 5.5f)
            line(6.5f, 11f, 12f, 5.4f)
            line(17.5f, 11f, 12f, 5.4f)
        }
        Glyph.CHEVRON_RIGHT -> {
            line(10f, 7f, 15f, 12f)
            line(15f, 12f, 10f, 17f)
        }
        Glyph.CHEVRON_DOWN -> {
            line(7f, 10f, 12f, 15f)
            line(12f, 15f, 17f, 10f)
        }
        Glyph.BACK -> {
            line(19f, 12f, 5.5f, 12f)
            line(11f, 6f, 5.2f, 12f)
            line(11f, 18f, 5.2f, 12f)
        }
        Glyph.TRASH -> {
            line(4.5f, 7f, 19.5f, 7f)
            line(9.5f, 7f, 9.5f, 4.5f)
            line(9.5f, 4.5f, 14.5f, 4.5f)
            line(14.5f, 4.5f, 14.5f, 7f)
            line(6.5f, 7f, 7.5f, 20f)
            line(7.5f, 20f, 16.5f, 20f)
            line(16.5f, 20f, 17.5f, 7f)
            line(10.5f, 10.5f, 11f, 17f)
            line(13.5f, 10.5f, 13f, 17f)
        }
        Glyph.PENCIL -> {
            line(5f, 19f, 8f, 18.2f)
            line(8f, 18.2f, 18.5f, 7.7f)
            line(18.5f, 7.7f, 16.3f, 5.5f)
            line(16.3f, 5.5f, 5.8f, 16f)
            line(5.8f, 16f, 5f, 19f)
        }
        Glyph.DOWNLOAD -> {
            line(12f, 4f, 12f, 15f)
            line(7.5f, 10.8f, 12f, 15.2f)
            line(16.5f, 10.8f, 12f, 15.2f)
            line(4.5f, 19.5f, 19.5f, 19.5f)
        }
        Glyph.WEB -> {
            drawCircle(color, radius = 8f * s, center = px(12f, 12f), style = Stroke(width = w))
            line(4f, 12f, 20f, 12f)
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(12f * s, 4f * s)
                cubicTo(7.4f * s, 8f * s, 7.4f * s, 16f * s, 12f * s, 20f * s)
                cubicTo(16.6f * s, 16f * s, 16.6f * s, 8f * s, 12f * s, 4f * s)
            }
            drawPath(path, color, style = Stroke(width = w))
        }
        Glyph.MIC -> {
            drawRoundRect(
                color = color,
                topLeft = px(9.2f, 3.5f),
                size = Size(5.6f * s, 10.5f * s),
                cornerRadius = CornerRadius(2.8f * s),
                style = Stroke(width = w)
            )
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(6f * s, 11.5f * s)
                cubicTo(6f * s, 18f * s, 18f * s, 18f * s, 18f * s, 11.5f * s)
            }
            drawPath(path, color, style = Stroke(width = w, cap = StrokeCap.Round))
            line(12f, 17.5f, 12f, 20.5f)
        }
        Glyph.NOTE_NEW -> {
            line(5f, 4.5f, 12f, 4.5f)
            line(12f, 4.5f, 15.5f, 8f)
            line(15.5f, 8f, 15.5f, 19.5f)
            line(15.5f, 19.5f, 5f, 19.5f)
            line(5f, 19.5f, 5f, 4.5f)
            line(17.5f, 12f, 21.5f, 12f)
            line(19.5f, 10f, 19.5f, 14f)
        }
        Glyph.FOLDER_NEW -> {
            line(2.5f, 8f, 2.5f, 6.5f)
            line(2.5f, 6.5f, 8.5f, 6.5f)
            line(8.5f, 6.5f, 10f, 8.5f)
            drawRoundRect(
                color = color,
                topLeft = px(2.5f, 8.5f),
                size = Size(16 * s, 10 * s),
                cornerRadius = CornerRadius(2 * s),
                style = Stroke(width = w)
            )
            line(19f, 11f, 23f, 11f)
            line(21f, 9f, 21f, 13f)
        }
        Glyph.SHARE -> {
            line(12f, 4f, 12f, 15f)
            line(7.5f, 8.5f, 12f, 4f)
            line(16.5f, 8.5f, 12f, 4f)
            line(5f, 13f, 5f, 20f)
            line(5f, 20f, 19f, 20f)
            line(19f, 20f, 19f, 13f)
        }
        Glyph.IMPORT -> {
            line(12f, 15f, 12f, 4f)
            line(7.5f, 8.5f, 12f, 4f)
            line(16.5f, 8.5f, 12f, 4f)
            line(4.5f, 19.5f, 19.5f, 19.5f)
        }
        Glyph.EXPORT -> {
            line(12f, 4f, 12f, 15f)
            line(7.5f, 8.5f, 12f, 4f)
            line(16.5f, 8.5f, 12f, 4f)
            line(4.5f, 16.5f, 4.5f, 20f)
            line(4.5f, 20f, 19.5f, 20f)
            line(19.5f, 20f, 19.5f, 16.5f)
        }
        Glyph.REFRESH -> {
            drawArc(
                color = color,
                startAngle = 40f,
                sweepAngle = 280f,
                useCenter = false,
                topLeft = px(4.5f, 4.5f),
                size = Size(15 * s, 15 * s),
                style = Stroke(width = w, cap = StrokeCap.Round)
            )
            line(17.5f, 3.5f, 19.5f, 7.5f)
            line(19.5f, 7.5f, 15.5f, 8.5f)
        }
        Glyph.STAR -> {
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(12f * s, 3.5f * s)
                lineTo(14.6f * s, 9.4f * s)
                lineTo(21f * s, 10.1f * s)
                lineTo(16.2f * s, 14.3f * s)
                lineTo(17.5f * s, 20.6f * s)
                lineTo(12f * s, 17.3f * s)
                lineTo(6.5f * s, 20.6f * s)
                lineTo(7.8f * s, 14.3f * s)
                lineTo(3f * s, 10.1f * s)
                lineTo(9.4f * s, 9.4f * s)
                close()
            }
            drawPath(path, color, style = Stroke(width = w))
        }
        Glyph.GRIP -> {
            // Two columns of three dots: the drawer's drag handle.
            listOf(7f, 12f, 17f).forEach { y ->
                drawCircle(color, radius = 1.3f * s, center = px(9f, y))
                drawCircle(color, radius = 1.3f * s, center = px(15f, y))
            }
        }
        Glyph.MOVE -> {
            line(12f, 3.5f, 12f, 20.5f)
            line(3.5f, 12f, 20.5f, 12f)
            line(9f, 6.5f, 12f, 3.5f)
            line(15f, 6.5f, 12f, 3.5f)
            line(9f, 17.5f, 12f, 20.5f)
            line(15f, 17.5f, 12f, 20.5f)
        }
        Glyph.BOLT -> {
            // Fast mode: one zigzag, thin enough to sit beside the sidebar mark
            // at 11 dp without turning into a blob.
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(13.5f * s, 3f * s)
                lineTo(6f * s, 13.5f * s)
                lineTo(11f * s, 13.5f * s)
                lineTo(10.5f * s, 21f * s)
                lineTo(18f * s, 10.5f * s)
                lineTo(13f * s, 10.5f * s)
                close()
            }
            drawPath(path, color, style = Stroke(width = w, cap = StrokeCap.Round))
        }
    }
}

/** A glyph with a circular ripple, used where the design shows a bare icon. */
@Composable
fun GlyphButton(
    glyph: Glyph,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Ink.Muted
) {
    Box(
        modifier
            .size(40.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        GlyphIcon(glyph, contentDescription, tint = tint)
    }
}
