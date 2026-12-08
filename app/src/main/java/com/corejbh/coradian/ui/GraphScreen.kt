package com.corejbh.coradian.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.data.Note
import com.corejbh.coradian.graph.ForceLayout
import com.corejbh.coradian.graph.LinkIndex
import com.corejbh.coradian.graph.Vec2
import com.corejbh.coradian.ui.components.Glyph
import com.corejbh.coradian.ui.components.GlyphIcon
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.MetaStyle
import com.corejbh.coradian.ui.theme.Mono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * The link graph, full-bleed on black.
 *
 * Positions come from [ForceLayout], which is deterministic, so the picture does
 * not jump between visits. The canvas draws glowing cyan nodes and hairline
 * edges; pan, pinch-zoom and a tap that opens the nearest node are the only
 * interactions, and one floating button resets the view. There is no grid, no
 * readout panel and no toolbar — the graph is the screen.
 */
@Composable
fun GraphScreen(
    notes: List<Note>,
    index: LinkIndex,
    strings: Strings,
    onBack: () -> Unit,
    onOpenNote: (Note) -> Unit,
    modifier: Modifier = Modifier
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    val layout by produceState<Map<String, Vec2>>(
        initialValue = emptyMap(),
        notes,
        index.edges,
        canvasSize
    ) {
        if (canvasSize.width == 0 || canvasSize.height == 0) {
            value = emptyMap()
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            ForceLayout.compute(
                ids = notes.map { it.id },
                edges = index.edges.map { it.from to it.to },
                width = canvasSize.width.toFloat(),
                height = canvasSize.height.toFloat()
            )
        }
    }

    val measurer = rememberTextMeasurer()
    val labelStyle = remember {
        TextStyle(fontFamily = Mono, fontSize = 9.sp, color = Ink.Muted)
    }
    val labels = remember(layout, notes) {
        notes.associate { note ->
            note.id to measurer.measure(AnnotatedString(note.title.take(24)), labelStyle)
        }
    }

    BackHandler { onBack() }

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlyphIcon(Glyph.BACK, strings.graph, tint = Ink.Cyan, onClick = onBack)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "GRAPH",
                    style = TextStyle(fontFamily = Mono, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp),
                    color = Ink.Cyan
                )
                Text(
                    "${notes.size} · ${index.edges.size}",
                    style = MetaStyle.copy(fontSize = 8.5.sp),
                    color = Ink.Dim
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Border))

        if (notes.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    strings.noNotes,
                    style = LabelStyle.copy(letterSpacing = 1.8.sp),
                    color = Ink.Dim
                )
            }
            return@Column
        }

        Box(Modifier.fillMaxSize()) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(Unit) {
                        detectTransformGestures { centroid, panChange, zoomChange, _ ->
                            val previous = zoom
                            val next = (previous * zoomChange).coerceIn(0.35f, 4.5f)
                            val center = Offset(size.width / 2f, size.height / 2f)
                            pan = centroid - center - (centroid - center - pan) * (next / previous) + panChange
                            zoom = next
                        }
                    }
                    .pointerInput(layout, notes) {
                        detectTapGestures(
                            onDoubleTap = {
                                pan = Offset.Zero
                                zoom = 1f
                            },
                            onTap = { tap ->
                                val center = Offset(size.width / 2f, size.height / 2f)
                                val point = (tap - center - pan) / zoom + center
                                var hit: Note? = null
                                var best = Float.MAX_VALUE
                                notes.forEach { note ->
                                    val position = layout[note.id] ?: return@forEach
                                    val distance = sqrt(
                                        (position.x - point.x) * (position.x - point.x) +
                                            (position.y - point.y) * (position.y - point.y)
                                    )
                                    if (distance < best) {
                                        best = distance
                                        hit = note
                                    }
                                }
                                val threshold = 34.dp.toPx() / zoom
                                val target = hit
                                if (target != null && best <= threshold) onOpenNote(target)
                            }
                        )
                    }
            ) {
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Ink.Cyan.copy(alpha = 0.05f), Color.Transparent),
                        center = center,
                        radius = size.minDimension * 0.75f
                    ),
                    radius = size.minDimension * 0.75f,
                    center = center
                )

                withTransform({
                    translate(pan.x, pan.y)
                    scale(zoom, zoom, pivot = center)
                }) {
                    index.edges.forEach { edge ->
                        val from = layout[edge.from] ?: return@forEach
                        val to = layout[edge.to] ?: return@forEach
                        val start = Offset(from.x, from.y)
                        val end = Offset(to.x, to.y)
                        drawLine(Ink.Cyan.copy(alpha = 0.07f), start, end, strokeWidth = 7f)
                        drawLine(Ink.Cyan.copy(alpha = 0.34f), start, end, strokeWidth = 1f)
                    }

                    notes.forEach { note ->
                        val position = layout[note.id] ?: return@forEach
                        val point = Offset(position.x, position.y)
                        val degree = index.backlinkCount(note.id) + index.outgoingCount(note.id)
                        val radius = (5.5f + minOf(degree, 6) * 0.9f).dp.toPx()
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Ink.Cyan.copy(alpha = 0.30f),
                                    Ink.Cyan.copy(alpha = 0.06f),
                                    Color.Transparent
                                ),
                                center = point,
                                radius = radius * 5f
                            ),
                            radius = radius * 5f,
                            center = point
                        )
                        drawCircle(Ink.Cyan.copy(alpha = 0.95f), radius = radius, center = point)
                        drawCircle(Ink.Night, radius = radius * 0.55f, center = point)
                        drawCircle(Ink.CyanSoft.copy(alpha = 0.9f), radius = radius * 0.28f, center = point)
                    }

                    val showLabels = notes.size <= 26 || zoom >= 0.8f
                    if (showLabels) {
                        notes.forEach { note ->
                            val position = layout[note.id] ?: return@forEach
                            val label = labels[note.id] ?: return@forEach
                            drawText(
                                label,
                                topLeft = Offset(
                                    position.x + 12f,
                                    position.y - label.size.height / 2f
                                )
                            )
                        }
                    }
                }
            }

            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(20.dp)
                    .size(42.dp)
                    .background(Ink.Panel, RoundedCornerShape(21.dp))
                    .border(1.dp, Ink.Border, RoundedCornerShape(21.dp)),
                contentAlignment = Alignment.Center
            ) {
                GlyphIcon(Glyph.REFRESH, strings.refresh, tint = Ink.Muted, strokeWidth = 1.5f) {
                    pan = Offset.Zero
                    zoom = 1f
                }
            }

            Row(
                Modifier.align(Alignment.BottomStart).padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    "${notes.size} · ${index.edges.size} · ${(zoom * 100).toInt()}%",
                    style = MetaStyle.copy(fontSize = 9.sp),
                    color = Ink.Dim
                )
            }
        }
    }
}
