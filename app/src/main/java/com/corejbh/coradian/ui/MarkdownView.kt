package com.corejbh.coradian.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.markdown.Markdown
import com.corejbh.coradian.markdown.MdBlock
import com.corejbh.coradian.markdown.MdRun
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.Mono

private const val ANNOTATION_WIKI = "wiki"
private const val ANNOTATION_TAG = "tag"
private const val ANNOTATION_URL = "url"

/**
 * Renders a note's Markdown.
 *
 * Tap targets (`[[links]]`, `#tags`, URLs) are string annotations on one text
 * run and are hit-tested by character offset, so a link flows with the
 * paragraph instead of sitting in its own chip row. A wiki link whose note is
 * missing is drawn in amber with a `+`: tapping it offers to create the note.
 */
@Composable
fun MarkdownBody(
    content: String,
    noteExists: (String) -> Boolean,
    onWikiClick: (String) -> Unit,
    onTagClick: (String) -> Unit,
    onLinkClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val blocks = remember(content) { Markdown.parse(content) }
    Column(modifier.fillMaxWidth()) {
        blocks.forEachIndexed { index, block ->
            val gap = topGap(if (index == 0) null else blocks[index - 1], block)
            if (gap > 0.dp) Spacer(Modifier.height(gap))
            when (block) {
                is MdBlock.Heading -> HeadingBlock(block, noteExists, onWikiClick, onTagClick, onLinkClick)
                is MdBlock.Paragraph -> ParagraphBlock(block, noteExists, onWikiClick, onTagClick, onLinkClick)
                is MdBlock.Quote -> QuoteBlock(block, noteExists, onWikiClick, onTagClick, onLinkClick)
                is MdBlock.ListItem -> ListBlock(block, noteExists, onWikiClick, onTagClick, onLinkClick)
                is MdBlock.Code -> CodeBlock(block)
                MdBlock.Rule -> RuleBlock()
            }
        }
    }
}

private fun topGap(previous: MdBlock?, current: MdBlock): Dp = when {
    previous == null -> 0.dp
    current is MdBlock.Heading -> if (current.level <= 2) 20.dp else 14.dp
    current is MdBlock.ListItem && previous is MdBlock.ListItem -> 3.dp
    current is MdBlock.ListItem -> 8.dp
    previous is MdBlock.ListItem -> 10.dp
    current is MdBlock.Code -> 12.dp
    current is MdBlock.Rule -> 14.dp
    else -> 12.dp
}

@Composable
private fun HeadingBlock(
    block: MdBlock.Heading,
    noteExists: (String) -> Boolean,
    onWikiClick: (String) -> Unit,
    onTagClick: (String) -> Unit,
    onLinkClick: (String) -> Unit
) {
    val size = when (block.level) {
        1 -> 26.sp
        2 -> 20.sp
        3 -> 16.sp
        4 -> 14.sp
        else -> 13.sp
    }
    val color = when {
        block.level == 1 -> Ink.Text
        block.level == 2 -> Ink.CyanSoft
        block.level == 3 -> Ink.Text
        else -> Ink.Muted
    }
    val annotated = remember(block, noteExists) {
        buildRuns(block.runs, noteExists, color)
    }
    Column(Modifier.fillMaxWidth()) {
        LinkText(
            annotated = annotated,
            style = TextStyle(
                fontFamily = Mono,
                fontWeight = FontWeight.Bold,
                fontSize = size,
                lineHeight = size * 1.28f,
                letterSpacing = if (block.level == 1) 0.3.sp else 0.sp
            ),
            onWikiClick = onWikiClick,
            onTagClick = onTagClick,
            onLinkClick = onLinkClick
        )
        if (block.level <= 2) {
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .width(30.dp)
                    .height(1.dp)
                    .background(Ink.Cyan.copy(alpha = if (block.level == 1) 0.7f else 0.4f))
            )
        }
    }
}

@Composable
private fun ParagraphBlock(
    block: MdBlock.Paragraph,
    noteExists: (String) -> Boolean,
    onWikiClick: (String) -> Unit,
    onTagClick: (String) -> Unit,
    onLinkClick: (String) -> Unit
) {
    val annotated = remember(block, noteExists) {
        buildRuns(block.runs, noteExists, Ink.Text.copy(alpha = 0.92f))
    }
    LinkText(
        annotated = annotated,
        style = TextStyle(fontSize = 15.sp, lineHeight = 24.sp, color = Ink.Text.copy(alpha = 0.92f)),
        onWikiClick = onWikiClick,
        onTagClick = onTagClick,
        onLinkClick = onLinkClick
    )
}

@Composable
private fun QuoteBlock(
    block: MdBlock.Quote,
    noteExists: (String) -> Boolean,
    onWikiClick: (String) -> Unit,
    onTagClick: (String) -> Unit,
    onLinkClick: (String) -> Unit
) {
    val annotated = remember(block, noteExists) {
        buildRuns(block.runs, noteExists, Ink.Muted)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .height(IntrinsicSize.Min)
            .background(Ink.Panel.copy(alpha = 0.5f), RoundedCornerShape(2.dp))
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp)
    ) {
        Box(
            Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(Ink.Cyan.copy(alpha = 0.55f))
        )
        Spacer(Modifier.width(12.dp))
        LinkText(
            annotated = annotated,
            style = TextStyle(
                fontSize = 14.sp,
                lineHeight = 22.sp,
                fontStyle = FontStyle.Italic,
                color = Ink.Muted
            ),
            onWikiClick = onWikiClick,
            onTagClick = onTagClick,
            onLinkClick = onLinkClick,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ListBlock(
    block: MdBlock.ListItem,
    noteExists: (String) -> Boolean,
    onWikiClick: (String) -> Unit,
    onTagClick: (String) -> Unit,
    onLinkClick: (String) -> Unit
) {
    val checked = block.checked
    val color = if (checked == true) Ink.Muted else Ink.Text.copy(alpha = 0.92f)
    val annotated = remember(block, noteExists) {
        buildRuns(block.runs, noteExists, color)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = (block.depth * 16).dp, top = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(Modifier.width(24.dp).padding(top = 3.dp), contentAlignment = Alignment.Center) {
            when {
                checked != null -> Box(
                    Modifier
                        .size(14.dp)
                        .background(if (checked) Ink.Cyan.copy(alpha = 0.85f) else Color.Transparent, RoundedCornerShape(2.dp))
                        .border(1.dp, if (checked) Ink.Cyan else Ink.Dim, RoundedCornerShape(2.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (checked) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = Ink.Night, modifier = Modifier.size(10.dp))
                    }
                }
                block.ordered -> Text(
                    "${block.number}.",
                    style = TextStyle(fontFamily = Mono, fontSize = 12.sp),
                    color = Ink.Cyan.copy(alpha = 0.8f)
                )
                else -> Text(
                    "▸",
                    style = TextStyle(fontFamily = Mono, fontSize = 12.sp),
                    color = Ink.Cyan.copy(alpha = 0.8f)
                )
            }
        }
        LinkText(
            annotated = annotated,
            style = TextStyle(
                fontSize = 15.sp,
                lineHeight = 23.sp,
                color = color,
                textDecoration = if (checked == true) TextDecoration.LineThrough else null
            ),
            onWikiClick = onWikiClick,
            onTagClick = onTagClick,
            onLinkClick = onLinkClick,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CodeBlock(block: MdBlock.Code) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Ink.CodeField, RoundedCornerShape(3.dp))
            .border(1.dp, Ink.Border, RoundedCornerShape(3.dp))
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(26.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("CODE", style = LabelStyle, color = Ink.Cyan.copy(alpha = 0.65f))
            Spacer(Modifier.weight(1f))
            if (!block.language.isNullOrBlank()) {
                Text(block.language.uppercase(), style = LabelStyle, color = Ink.Dim)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Border.copy(alpha = 0.7f)))
        Box(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                block.text,
                style = TextStyle(
                    fontFamily = Mono,
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = Ink.CyanSoft.copy(alpha = 0.9f)
                )
            )
        }
    }
}

@Composable
private fun RuleBlock() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, Ink.Cyan.copy(alpha = 0.35f), Color.Transparent)
                )
            )
    )
}

/**
 * The one place where Markdown runs are painted: spans carry the style, string
 * annotations carry the tap target, and a single tap handler maps the point to
 * a character offset.
 */
@Composable
private fun LinkText(
    annotated: AnnotatedString,
    style: TextStyle,
    onWikiClick: (String) -> Unit,
    onTagClick: (String) -> Unit,
    onLinkClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        text = annotated,
        style = style,
        onTextLayout = { layout = it },
        modifier = modifier.pointerInput(annotated) {
            detectTapGestures { position ->
                val result = layout ?: return@detectTapGestures
                val offset = result.getOffsetForPosition(position).coerceIn(0, annotated.length)
                val annotation = annotated.getStringAnnotations(offset, offset).firstOrNull()
                when (annotation?.tag) {
                    ANNOTATION_WIKI -> onWikiClick(annotation.item)
                    ANNOTATION_TAG -> onTagClick(annotation.item)
                    ANNOTATION_URL -> onLinkClick(annotation.item)
                }
            }
        }
    )
}

private fun buildRuns(
    runs: List<MdRun>,
    noteExists: (String) -> Boolean,
    baseColor: Color
): AnnotatedString = buildAnnotatedString {
    runs.forEach { run ->
        when {
            run.wiki != null -> {
                val present = noteExists(run.wiki)
                val start = length
                withStyle(
                    SpanStyle(
                        color = if (present) Ink.Cyan else Ink.Amber,
                        background = if (present) Ink.Cyan.copy(alpha = 0.10f) else Ink.Amber.copy(alpha = 0.10f),
                        fontWeight = FontWeight.Medium
                    )
                ) {
                    append(if (present) "◈ " else "+ ")
                    append(run.text)
                }
                addStringAnnotation(ANNOTATION_WIKI, run.wiki, start, length)
            }
            run.tag != null -> {
                val start = length
                withStyle(SpanStyle(color = Ink.CyanSoft, background = Ink.Cyan.copy(alpha = 0.07f))) {
                    append('#')
                    append(run.text.removePrefix("#"))
                }
                addStringAnnotation(ANNOTATION_TAG, run.tag, start, length)
            }
            run.link != null -> {
                val start = length
                withStyle(SpanStyle(color = Ink.Cyan, textDecoration = TextDecoration.Underline)) {
                    append(run.text)
                }
                addStringAnnotation(ANNOTATION_URL, run.link, start, length)
            }
            else -> withStyle(
                SpanStyle(
                    color = if (run.code) Ink.CyanSoft else baseColor,
                    fontWeight = if (run.bold) FontWeight.Bold else null,
                    fontStyle = if (run.italic) FontStyle.Italic else null,
                    textDecoration = if (run.strike) TextDecoration.LineThrough else null,
                    fontFamily = if (run.code) Mono else null,
                    fontSize = if (run.code) 13.5.sp else TextUnit.Unspecified,
                    background = if (run.code) Ink.PanelRaised else Color.Unspecified
                )
            ) {
                append(run.text)
            }
        }
    }
}
