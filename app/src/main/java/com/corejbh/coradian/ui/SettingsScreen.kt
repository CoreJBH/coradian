package com.corejbh.coradian.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import com.corejbh.coradian.BuildConfig
import com.corejbh.coradian.ai.AiEngine
import com.corejbh.coradian.ai.ModelCatalog
import com.corejbh.coradian.data.AppLanguage
import com.corejbh.coradian.ui.components.Glyph
import com.corejbh.coradian.ui.components.GlyphIcon
import com.corejbh.coradian.ui.theme.Ink
import com.corejbh.coradian.ui.theme.LabelStyle
import com.corejbh.coradian.ui.theme.MetaStyle
import com.corejbh.coradian.ui.theme.Mono

/**
 * Settings: language, the two toggles, the models, voice, and what the app does
 * with the user's data.
 *
 * Every control here writes a choice the user made — nothing is inferred, and
 * turning AI off actually frees the model rather than hiding the panel. The
 * model rows double as the way into the shop, because "which model is loaded"
 * and "which model could be loaded" are the same question.
 */
@Composable
fun SettingsScreen(
    state: CoradianUiState,
    onBack: () -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    onToggleAi: (Boolean) -> Unit,
    onToggleGpu: (Boolean) -> Unit,
    onToggleWeb: (Boolean) -> Unit,
    onOpenShop: () -> Unit,
    onUnload: () -> Unit,
    onTranscribe: () -> Unit,
    onSetWhisperLanguage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = state.strings
    BackHandler { onBack() }

    Column(modifier.fillMaxSize()) {
        Header("SETTINGS", strings.settings, onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Section(strings.language, strings.languageDetail)
            AppLanguage.entries.forEach { language ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clickable { onSetLanguage(language) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        LocalizedStrings.label(language),
                        style = TextStyle(fontSize = 14.sp),
                        color = if (language == state.language) Ink.Cyan else Ink.Muted
                    )
                    Spacer(Modifier.weight(1f))
                    if (language == state.language) {
                        GlyphIcon(Glyph.CHECK, null, tint = Ink.Cyan, strokeWidth = 1.6f)
                    }
                }
            }

            Section(strings.aiSection, strings.aiDetail)
            ToggleRow(
                label = if (state.aiEnabled) strings.aiOn else strings.aiOff,
                detail = state.modelName ?: strings.noModels,
                checked = state.aiEnabled,
                onCheckedChange = onToggleAi
            )
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Action(strings.modelShop, onOpenShop)
                if (state.modelName != null) Action(strings.unload, onUnload)
            }

            Section(strings.gpuLabel, strings.gpuDetail)
            ToggleRow(
                label = gpuLine(state),
                detail = "",
                checked = state.gpuEnabled,
                onCheckedChange = onToggleGpu
            )

            Section(strings.webSection, strings.webDetail)
            ToggleRow(
                label = if (state.webEnabled) strings.webOn else strings.webOff,
                detail = "DuckDuckGo",
                checked = state.webEnabled,
                onCheckedChange = onToggleWeb
            )

            Section(strings.voiceSection, strings.whisperModel)
            Text(
                state.whisperName ?: strings.whisperMissing,
                style = MetaStyle.copy(fontSize = 10.sp),
                color = if (state.whisperName != null) Ink.Muted else Ink.Dim,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("" to strings.languageAuto, "ko" to "한국어", "ja" to "日本語", "en" to "English")
                    .forEach { (code, label) ->
                        Chip(
                            label = label,
                            selected = state.whisperLanguage == code,
                            onClick = { onSetWhisperLanguage(code) }
                        )
                    }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Action(strings.transcribe, onTranscribe)
                Action(strings.modelShop, onOpenShop)
            }

            Section(strings.aboutSection, "Coradian ${BuildConfig.VERSION_NAME}")
            Text(
                strings.aboutBody,
                style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                color = Ink.Muted
            )
            Spacer(Modifier.height(12.dp))
            Text(strings.privacyTitle, style = LabelStyle.copy(fontSize = 9.sp), color = Ink.CyanDeep)
            Spacer(Modifier.height(6.dp))
            Text(
                strings.privacyBody,
                style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                color = Ink.Muted
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "llama.cpp · whisper.cpp · ABI ${com.corejbh.coradian.ai.NativeLoader.abi} · " +
                    "${ModelCatalog.humanSize(state.availableRam)} ${strings.freeMemory}",
                style = MetaStyle.copy(fontSize = 9.sp),
                color = Ink.Dim
            )
            Spacer(Modifier.height(40.dp))
        }
    }
}

/**
 * Where the model's weights are right now, in one line.
 *
 * The state comes from the engine, not from the setting: the toggle can be on
 * while the phone has no Vulkan GPU, or while a driver refused the model — and
 * in both cases the user is told the answer still works, on the CPU.
 */
private fun gpuLine(state: CoradianUiState): String {
    val strings = state.strings
    return when (state.gpuState) {
        AiEngine.GpuState.ACTIVE -> state.gpuName?.let {
            String.format(Locale.US, strings.gpuActive, it)
        } ?: strings.gpuActive
        AiEngine.GpuState.FALLBACK -> strings.gpuFallback
        AiEngine.GpuState.UNSUPPORTED -> strings.gpuNoDevice
        AiEngine.GpuState.OFF -> if (state.gpuEnabled) strings.gpuLabel else strings.gpuCpuOnly
    }
}

@Composable
fun Header(overline: String, title: String, onBack: () -> Unit) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlyphIcon(Glyph.BACK, title, tint = Ink.Cyan, onClick = onBack)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    overline,
                    style = TextStyle(fontFamily = Mono, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp),
                    color = Ink.Cyan
                )
                Text(title, style = MetaStyle.copy(fontSize = 8.5.sp), color = Ink.Dim)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Border))
    }
}

@Composable
fun Section(title: String, detail: String) {
    Spacer(Modifier.height(26.dp))
    Text(title, style = LabelStyle.copy(fontSize = 9.sp, letterSpacing = 2.sp), color = Ink.Cyan)
    Spacer(Modifier.height(5.dp))
    if (detail.isNotEmpty()) {
        Text(
            detail,
            style = TextStyle(fontSize = 11.5.sp, lineHeight = 17.sp),
            color = Ink.Dim
        )
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun ToggleRow(label: String, detail: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = TextStyle(fontSize = 14.sp), color = Ink.Cyan)
            if (detail.isNotEmpty()) {
                Text(
                    detail,
                    style = MetaStyle.copy(fontSize = 9.sp),
                    color = Ink.Dim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Ink.Night,
                checkedTrackColor = Ink.Cyan,
                checkedBorderColor = Ink.Cyan,
                uncheckedThumbColor = Ink.Dim,
                uncheckedTrackColor = Ink.Panel,
                uncheckedBorderColor = Ink.Border
            )
        )
    }
}

@Composable
fun Action(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = MetaStyle.copy(fontSize = 10.sp, letterSpacing = 0.8.sp),
        color = Ink.Cyan,
        modifier = Modifier
            .border(1.dp, Ink.BorderBright, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .background(
                if (selected) Ink.Cyan.copy(alpha = 0.14f) else Ink.Panel,
                RoundedCornerShape(13.dp)
            )
            .border(
                1.dp,
                if (selected) Ink.BorderBright else Ink.Border,
                RoundedCornerShape(13.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp)
    ) {
        Text(
            label,
            style = MetaStyle.copy(fontSize = 10.sp),
            color = if (selected) Ink.Cyan else Ink.Muted
        )
    }
}
