package com.corejbh.coradian.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.corejbh.coradian.ai.ModelCandidate
import com.corejbh.coradian.ai.ModelCatalog
import com.corejbh.coradian.ai.ModelRanker
import com.corejbh.coradian.ai.RankedModel
import com.corejbh.coradian.ui.components.Glyph
import com.corejbh.coradian.ui.components.GlyphIcon
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.MetaStyle
import com.corejbh.coradian.ui.theme.Mono

/**
 * The model shop.
 *
 * The top row is whatever the ranker put first, marked `RECOMMENDED` and given
 * one line saying why — "fits in available memory", "Q4_K_M", "Korean, Japanese
 * and English" — so the star is an argument, not a label. Everything is a
 * one-tap download into the app's own folder, with the percentage on the row
 * that is downloading, and the whisper models are listed the same way further
 * down because a voice memo needs a second file.
 */
@Composable
fun ModelShopScreen(
    state: CoradianUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onDownload: (ModelCandidate) -> Unit,
    onImport: () -> Unit,
    onDelete: (String) -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = state.strings
    BackHandler { onBack() }
    LaunchedEffect(Unit) { if (state.shop.isEmpty()) onRefresh() }

    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlyphIcon(Glyph.BACK, strings.modelShop, tint = Ink.Cyan, onClick = onBack)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "MODEL SHOP",
                    style = TextStyle(fontFamily = Mono, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp),
                    color = Ink.Cyan
                )
                Text(
                    "${ModelCatalog.humanSize(state.availableRam)} ${strings.freeMemory}",
                    style = MetaStyle.copy(fontSize = 8.5.sp),
                    color = Ink.Dim
                )
            }
            GlyphIcon(Glyph.REFRESH, strings.refresh, tint = Ink.Muted, onClick = onRefresh)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Border))

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp)
        ) {
            if (state.shopLoading) {
                item {
                    Row(Modifier.fillMaxWidth().padding(vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                        ThreeDotPulse()
                        Spacer(Modifier.width(12.dp))
                        Text(strings.searchModels, style = MetaStyle.copy(fontSize = 10.sp), color = Ink.Dim)
                    }
                }
            }

            items(state.shop, key = { it.candidate.repoId + it.candidate.fileName }) { ranked ->
                ShopRow(
                    ranked = ranked,
                    first = ranked == state.shop.firstOrNull(),
                    installed = state.installedModels.contains(java.io.File(ranked.candidate.fileName).name),
                    progress = state.downloads[ranked.candidate.repoId],
                    active = state.modelName == ranked.candidate.fileName,
                    strings = state.strings,
                    onDownload = { onDownload(ranked.candidate) }
                )
            }

            item {
                Spacer(Modifier.height(26.dp))
                Text("WHISPER", style = LabelStyle.copy(fontSize = 9.sp, letterSpacing = 2.sp), color = Ink.Cyan)
                Spacer(Modifier.height(8.dp))
            }
            items(ModelCatalog.whisperModels(), key = { it.fileName }) { candidate ->
                WhisperRow(
                    candidate = candidate,
                    installed = state.installedModels.contains(candidate.fileName),
                    progress = state.downloads[candidate.repoId + candidate.fileName],
                    onDownload = { onDownload(candidate) }
                )
            }

            item {
                Spacer(Modifier.height(26.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Action(state.strings.importModel, onImport)
                    Action(state.strings.searchModels, onRefresh)
                }
                Spacer(Modifier.height(22.dp))
                Text("INSTALLED", style = LabelStyle.copy(fontSize = 9.sp, letterSpacing = 2.sp), color = Ink.Cyan)
                Spacer(Modifier.height(8.dp))
                if (state.installedModels.isEmpty()) {
                    Text(state.strings.noModelsDetail, style = TextStyle(fontSize = 12.sp), color = Ink.Dim)
                } else {
                    state.installedModels.forEach { name ->
                        InstalledRow(
                            name = name,
                            active = state.modelName == name || state.whisperName == name,
                            strings = state.strings,
                            onSelect = { onSelect(name) },
                            onDelete = { onDelete(name) }
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun ShopRow(
    ranked: RankedModel,
    first: Boolean,
    installed: Boolean,
    progress: Float?,
    active: Boolean,
    strings: Strings,
    onDownload: () -> Unit
) {
    val candidate = ranked.candidate
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .background(
                if (first) Ink.Cyan.copy(alpha = 0.045f) else Ink.Night,
                RoundedCornerShape(8.dp)
            )
            .border(
                1.dp,
                if (first) Ink.BorderBright else Ink.Border,
                RoundedCornerShape(8.dp)
            )
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (first) {
                Row(
                    Modifier
                        .border(1.dp, Ink.Cyan, RoundedCornerShape(8.dp))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlyphIcon(Glyph.STAR, null, tint = Ink.Cyan, strokeWidth = 1.2f)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        strings.recommended,
                        style = MetaStyle.copy(fontSize = 8.sp, letterSpacing = 1.2.sp),
                        color = Ink.Cyan
                    )
                }
                Spacer(Modifier.width(8.dp))
            }
            Text(
                candidate.repoName,
                style = TextStyle(fontFamily = Mono, fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                color = Ink.Cyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "${candidate.quant.ifBlank { "?" }} · ${ModelCatalog.humanSize(candidate.sizeBytes)}" +
                (candidate.paramsBillions?.let { " · ${ModelRanker.trimmed(it)}B" } ?: ""),
            style = MetaStyle.copy(fontSize = 9.5.sp),
            color = Ink.Muted
        )
        if (ranked.reasons.isNotEmpty()) {
            Spacer(Modifier.height(5.dp))
            Text(
                ranked.reasons.take(2).joinToString(" · "),
                style = MetaStyle.copy(fontSize = 9.sp),
                color = Ink.Dim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (progress != null) {
                Box(Modifier.weight(1f).height(2.dp).background(Ink.Border)) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .background(Ink.Cyan)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "${(progress * 100).toInt()}%",
                    style = MetaStyle.copy(fontSize = 9.sp),
                    color = Ink.Cyan
                )
            } else {
                Text(
                    when {
                        active -> strings.modelInUse
                        installed -> strings.installed
                        else -> strings.download
                    },
                    style = MetaStyle.copy(fontSize = 10.sp, letterSpacing = 0.8.sp),
                    color = if (installed || active) Ink.Dim else Ink.Cyan,
                    modifier = Modifier
                        .border(
                            1.dp,
                            if (installed || active) Ink.Border else Ink.BorderBright,
                            RoundedCornerShape(13.dp)
                        )
                        .clickable(enabled = !installed && !active, onClick = onDownload)
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
private fun WhisperRow(candidate: ModelCandidate, installed: Boolean, progress: Float?, onDownload: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                candidate.fileName,
                style = TextStyle(fontFamily = Mono, fontSize = 12.sp),
                color = Ink.Muted
            )
            Text(
                ModelCatalog.humanSize(candidate.sizeBytes),
                style = MetaStyle.copy(fontSize = 9.sp),
                color = Ink.Dim
            )
        }
        when {
            progress != null -> Text(
                "${(progress * 100).toInt()}%",
                style = MetaStyle.copy(fontSize = 10.sp),
                color = Ink.Cyan
            )
            installed -> Text("●", style = TextStyle(fontSize = 10.sp), color = Ink.Dim)
            else -> Action("↓", onDownload)
        }
    }
}

@Composable
private fun InstalledRow(
    name: String,
    active: Boolean,
    strings: Strings,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            name,
            style = TextStyle(fontFamily = Mono, fontSize = 11.5.sp),
            color = if (active) Ink.Cyan else Ink.Muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (!active) {
            Text(
                strings.installed,
                style = MetaStyle.copy(fontSize = 9.sp),
                color = Ink.Dim,
                modifier = Modifier.clickable(onClick = onSelect).padding(horizontal = 8.dp)
            )
        }
        GlyphIcon(Glyph.TRASH, strings.deleteModel, tint = Ink.Dim, strokeWidth = 1.5f, onClick = onDelete)
    }
}

@Composable
private fun ThreeDotPulse() {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(3) { index ->
            Box(Modifier.width(5.dp).height(5.dp).background(Ink.Cyan.copy(alpha = 0.3f + 0.2f * index), RoundedCornerShape(3.dp)))
        }
    }
}
