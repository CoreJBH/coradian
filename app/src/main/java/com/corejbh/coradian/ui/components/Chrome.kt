package com.corejbh.coradian.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.ui.theme.ConstellationMark
import com.corejbh.coradian.ui.theme.HeadingStyle
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.MetaStyle
import com.corejbh.coradian.ui.theme.Mono

/** The hairline under every header: bright at the left, gone by the right. */
@Composable
fun NeonRule(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(Ink.Cyan.copy(alpha = 0.65f), Ink.Cyan.copy(alpha = 0.16f), Color.Transparent)
                )
            )
    )
}

@Composable
fun CyberTopBar(
    title: String,
    overline: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onBack != null) {
                BarIcon(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
            } else {
                Spacer(Modifier.width(8.dp))
            }
            Column(Modifier.weight(1f).padding(start = 2.dp, end = 8.dp)) {
                if (overline != null) {
                    Text(
                        overline,
                        style = LabelStyle,
                        color = Ink.Cyan.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                }
                Text(
                    title,
                    style = HeadingStyle.copy(fontSize = 16.sp),
                    color = Ink.Text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = actions
            )
        }
        NeonRule()
    }
}

@Composable
fun BarIcon(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = Ink.Cyan,
    enabled: Boolean = true
) {
    Box(
        Modifier
            .size(44.dp)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (enabled) tint else Ink.Dim,
            modifier = Modifier.size(20.dp)
        )
    }
}

/** A bar action that is not a Material icon, such as the graph glyph. */
@Composable
fun BarGlyph(label: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
fun GraphGlyph(modifier: Modifier = Modifier, tint: Color = Ink.Cyan) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val points = listOf(
            Offset(w * 0.18f, h * 0.74f),
            Offset(w * 0.5f, h * 0.22f),
            Offset(w * 0.84f, h * 0.62f)
        )
        drawLine(tint.copy(alpha = 0.75f), points[0], points[1], strokeWidth = size.minDimension * 0.07f)
        drawLine(tint.copy(alpha = 0.75f), points[1], points[2], strokeWidth = size.minDimension * 0.07f)
        drawLine(tint.copy(alpha = 0.75f), points[2], points[0], strokeWidth = size.minDimension * 0.07f)
        points.forEach { center ->
            drawCircle(Ink.Night, radius = size.minDimension * 0.15f, center = center)
            drawCircle(tint, radius = size.minDimension * 0.11f, center = center)
        }
    }
}

@Composable
fun NeonButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true
) {
    val accent = if (danger) Ink.Danger else Ink.Cyan
    Box(
        modifier
            .height(40.dp)
            .background(
                if (primary) accent.copy(alpha = 0.92f) else Ink.Panel.copy(alpha = 0.55f),
                RoundedCornerShape(3.dp)
            )
            .border(1.dp, accent.copy(alpha = if (enabled) 0.75f else 0.28f), RoundedCornerShape(3.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = MetaStyle.copy(fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Medium),
            color = if (primary) Ink.Night else if (enabled) accent else Ink.Dim,
            maxLines = 1
        )
    }
}

@Composable
fun TagPill(
    tag: String,
    active: Boolean = false,
    count: Int? = null,
    onClick: () -> Unit
) {
    val accent = if (active) Ink.Cyan else Ink.Muted
    Row(
        Modifier
            .background(
                if (active) Ink.Cyan.copy(alpha = 0.14f) else Ink.Panel.copy(alpha = 0.5f),
                RoundedCornerShape(2.dp)
            )
            .border(1.dp, if (active) Ink.Cyan.copy(alpha = 0.7f) else Ink.Border, RoundedCornerShape(2.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("#$tag", style = MetaStyle, color = accent, maxLines = 1)
        if (count != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                count.toString(),
                style = MetaStyle.copy(fontSize = 9.sp),
                color = if (active) Ink.Cyan.copy(alpha = 0.8f) else Ink.Dim
            )
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = LabelStyle, color = Ink.Cyan.copy(alpha = 0.9f))
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(1.dp).background(Ink.Border))
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            Text(trailing, style = LabelStyle, color = Ink.Dim)
        }
    }
}

@Composable
fun EmptyState(title: String, detail: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ConstellationMark(Modifier.size(92.dp), progress = 1f)
        Spacer(Modifier.height(22.dp))
        Text(
            title,
            style = HeadingStyle.copy(fontSize = 14.sp),
            color = Ink.Text,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))
        Text(
            detail,
            style = TextStyle(fontFamily = Mono, fontSize = 11.sp, lineHeight = 18.sp),
            color = Ink.Muted,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
fun MessageBanner(message: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Ink.PanelRaised, RoundedCornerShape(3.dp))
            .border(1.dp, Ink.Cyan.copy(alpha = 0.55f), RoundedCornerShape(3.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(6.dp).background(Ink.Cyan, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(
            message,
            style = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 17.sp),
            color = Ink.Text
        )
    }
}
