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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.data.Note
import com.corejbh.coradian.graph.ForceLayout
import com.corejbh.coradian.graph.LinkIndex
import com.corejbh.coradian.graph.Vec2
import com.corejbh.coradian.ui.components.CyberTopBar
import com.corejbh.coradian.ui.components.EmptyState
import com.corejbh.coradian.ui.components.NeonButton
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.MetaStyle
import com.corejbh.coradian.ui.theme.Mono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

/**
 * The link graph, drawn on one Canvas.
 *
 * Positions come from [ForceLayout] (deterministic, so the picture is stable),
 * and the canvas only has to translate and scale them: pan, pinch-zoom and a
 * tap that opens the nearest node. Every note is a node even when it has no
 * links — a vault with one note still shows one node, not an empty screen.
 */
@Composable
fun GraphScreen(
    notes: List<Note>,
    index: LinkIndex,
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
    val labelStyle = remember { TextStyle(fontFamily = Mono, fontSize = 10.sp, color = Ink.CyanSoft) }
    val labels = remember(layout, notes) {
        notes.associate { note ->
            note.id to measurer.measure(AnnotatedString(note.title.take(30)), labelStyle)
        }
    }

    BackHandler { onBack() }

    Column(modifier.fillMaxSize()) {
        val unresolved = index.dangling.values.sumOf { it.size }
        CyberTopBar(
            title = "GRAPH",
            overline = "${notes.size} NODES · ${index.edges.size} LINKS · $unresolved UNRESOLVED",
            onBack = onBack
        )

        if (notes.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    title = "NOTHING TO MAP",
                    detail = "Write a note and link another one with [[WikiLinks]]. The graph draws itself from those links."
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

                // The grid is in screen space, so it stays crisp under the transform.
                val step = 34.dp.toPx()
                var gx = 0f
                while (gx <= size.width) {
                    drawLine(Ink.Grid.copy(alpha = 0.5f), Offset(gx, 0f), Offset(gx, size.height), 1f)
                    gx += step
                }
                var gy = 0f
                while (gy <= size.height) {
                    drawLine(Ink.Grid.copy(alpha = 0.5f), Offset(0f, gy), Offset(size.width, gy), 1f)
                    gy += step
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Ink.Cyan.copy(alpha = 0.05f), Color.Transparent),
                        center = center,
                        radius = size.minDimension * 0.7f
                    ),
                    radius = size.minDimension * 0.7f,
                    center = center
                )

                withTransform({
                    translate(pan.x, pan.y)
                    scale(zoom, zoom, pivot = center)
                }) {
                    index.edges.forEach { edge ->
                        val from = layout[edge.from] ?: return@forEach
                        val to = layout[edge.to] ?: return@forEach
                        drawLine(
                            Ink.Cyan.copy(alpha = 0.09f),
                            Offset(from.x, from.y),
                            Offset(to.x, to.y),
                            strokeWidth = 6f
                        )
                        drawLine(
                            Ink.Cyan.copy(alpha = 0.45f),
                            Offset(from.x, from.y),
                            Offset(to.x, to.y),
                            strokeWidth = 1.2f
                        )
                    }

                    notes.forEach { note ->
                        val position = layout[note.id] ?: return@forEach
                        val point = Offset(position.x, position.y)
                        val radius = 6.5.dp.toPx()
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    Ink.Cyan.copy(alpha = 0.35f),
                                    Ink.Cyan.copy(alpha = 0.08f),
                                    Color.Transparent
                                ),
                                center = point,
                                radius = 28.dp.toPx()
                            ),
                            radius = 28.dp.toPx(),
                            center = point
                        )
                        drawCircle(
                            color = Ink.Cyan.copy(alpha = 0.9f),
                            radius = radius,
                            center = point,
                            style = Stroke(width = 1.6f)
                        )
                        drawCircle(Ink.Night, radius = radius * 0.72f, center = point)
                        drawCircle(Ink.CyanSoft, radius = radius * 0.34f, center = point)
                    }

                    val showLabels = notes.size <= 20 || zoom >= 0.75f
                    if (showLabels) {
                        notes.forEach { note ->
                            val position = layout[note.id] ?: return@forEach
                            val label = labels[note.id] ?: return@forEach
                            val topLeft = Offset(
                                position.x + 13f,
                                position.y - label.size.height / 2f
                            )
                            drawRoundRect(
                                color = Ink.Night.copy(alpha = 0.72f),
                                topLeft = Offset(topLeft.x - 3f, topLeft.y - 1f),
                                size = Size(label.size.width + 8f, label.size.height + 4f),
                                cornerRadius = CornerRadius(2f, 2f)
                            )
                            drawText(label, topLeft = topLeft)
                        }
                    }
                }
            }

            // Readout
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(16.dp)
                    .background(Ink.Panel.copy(alpha = 0.85f), RoundedCornerShape(3.dp))
                    .border(1.dp, Ink.Border, RoundedCornerShape(3.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text("DRAG TO PAN · PINCH TO ZOOM", style = LabelStyle.copy(fontSize = 8.sp), color = Ink.Muted)
                Spacer(Modifier.height(5.dp))
                Text(
                    "${notes.size} NOTES · ${index.edges.size} EDGES · ZOOM ${(zoom * 100).toInt()}%",
                    style = MetaStyle.copy(fontSize = 9.sp),
                    color = Ink.Cyan.copy(alpha = 0.8f)
                )
            }

            Row(
                Modifier.align(Alignment.BottomEnd).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NeonButton("−", onClick = { zoom = (zoom / 1.3f).coerceAtLeast(0.35f) }, modifier = Modifier.width(46.dp))
                NeonButton("+", onClick = { zoom = (zoom * 1.3f).coerceAtMost(4.5f) }, modifier = Modifier.width(46.dp))
                NeonButton("FIT", onClick = {
                    pan = Offset.Zero
                    zoom = 1f
                })
            }
        }
    }
}
