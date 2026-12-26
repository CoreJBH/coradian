package com.corejbh.coradian.ai

import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.log10
import kotlin.math.min

/**
 * A downloadable model, described by the facts a recommendation needs.
 *
 * [languages] holds lowercase ISO codes the model's repo advertises ("en",
 * "ko", "ja", "multilingual"); [tags] keeps the raw Hugging Face tags so the
 * ranker can look for "gguf", "conversational" and the like without a second
 * request.
 */
data class ModelCandidate(
    val repoId: String,
    val fileName: String,
    val sizeBytes: Long,
    val downloads: Long = 0,
    val lastModified: Long = 0,
    val languages: Set<String> = emptySet(),
    val tags: List<String> = emptyList(),
    val gated: Boolean = false
) {
    val repoName: String get() = repoId.substringAfterLast('/')
    val quant: String get() = ModelCatalog.quantOf(fileName)
    val paramsBillions: Double? get() = ModelCatalog.paramsOf(fileName.ifBlank { repoName })

    /** "Qwen3.5-2B · Q4_K_M · 1.2 GB" — the one line the shop shows. */
    val label: String
        get() = listOf(
            repoName,
            quant,
            ModelCatalog.humanSize(sizeBytes)
        ).filter { it.isNotBlank() }.joinToString(" · ")

    val downloadUrl: String get() = "https://huggingface.co/$repoId/resolve/main/$fileName"
}

/** A scored candidate, with the reasons that moved it up or down. */
data class RankedModel(
    val candidate: ModelCandidate,
    val score: Double,
    val reasons: List<String>
)

/**
 * Chooses which model to put at the top of the shop.
 *
 * The score is the device's own answer to "what will actually run here":
 * a model that does not fit in available RAM is not recommended no matter how
 * popular it is, `Q4_K_M` is preferred because it is the quality/size point
 * small phones can run at a usable speed, a model that lists Korean and
 * Japanese costs less than one that only lists English, and recent, downloaded
 * models get a modest boost because the community has already vetted them.
 *
 * Every term is additive and observable, so the shop can show why something was
 * recommended instead of an unexplained star. The function is pure, and the
 * tests pin the ordering.
 */
object ModelRanker {

    /** Share of free RAM a model may use and still leave room for the context. */
    const val RAM_BUDGET_FRACTION = 0.55

    private val QUANT_POINTS = mapOf(
        "Q4_K_M" to 2.4, "Q4_K_L" to 2.0, "IQ4_XS" to 1.9, "Q4_K_S" to 1.8,
        "Q5_K_M" to 1.6, "Q5_K_S" to 1.4, "Q4_0" to 1.2, "Q4_1" to 1.1,
        "Q3_K_M" to 0.6, "Q3_K_S" to 0.5, "Q6_K" to 0.4, "Q2_K" to 0.1,
        "Q8_0" to 0.0
    )

    fun score(candidate: ModelCandidate, deviceRamBytes: Long): RankedModel {
        val reasons = ArrayList<String>()
        if (candidate.gated) {
            return RankedModel(candidate, -100.0, listOf("gated: needs a Hugging Face login"))
        }

        var score = 0.0

        // Size against the memory the device can actually give a model.
        val budget = (deviceRamBytes * RAM_BUDGET_FRACTION).coerceAtLeast(512.0 * 1024 * 1024)
        val size = candidate.sizeBytes
        if (size <= 0) {
            score += 0.4
        } else {
            val ratio = size.toDouble() / budget
            if (ratio > 1.0) {
                score -= 4.0 + min(4.0, (ratio - 1.0) * 6.0)
                reasons += "does not fit in available memory"
            } else {
                // Best when it uses roughly half the budget: room for the KV
                // cache and the rest of the app.
                val fit = 1.0 - abs(ratio - 0.55) / 0.55
                score += 2.2 * fit.coerceIn(0.0, 1.0)
                reasons += "fits in available memory"
            }
        }

        // Quantisation.
        val quantPoints = QUANT_POINTS[candidate.quant]
        if (quantPoints != null) {
            score += quantPoints
            if (candidate.quant == "Q4_K_M") reasons += "Q4_K_M: best size/quality for phones"
        } else if (candidate.quant.isNotEmpty()) {
            score += 0.5
        }

        // Languages the app speaks.
        val languages = candidate.languages
        val korean = "ko" in languages || "korean" in languages
        val japanese = "ja" in languages || "japanese" in languages
        val english = "en" in languages || "english" in languages
        val multilingual = candidate.tags.any { it.contains("multilingual") } ||
            "multilingual" in languages
        when {
            korean && japanese && english -> {
                score += 2.2
                reasons += "Korean, Japanese and English"
            }
            korean && english -> {
                score += 1.8
                reasons += "Korean and English"
            }
            multilingual -> {
                score += 1.4
                reasons += "multilingual"
            }
            english -> {
                score += 0.7
                reasons += "English"
            }
        }
        val chineseOnly = ("zh" in languages || "chinese" in languages) && !korean && !japanese && !english
        if (chineseOnly) {
            score -= 0.6
            reasons += "Chinese-only language tags"
        }

        // A parameter count that suits a phone: 1B–4B answers well and streams
        // at a usable speed; 8B+ is a different class of wait on a phone CPU.
        val params = candidate.paramsBillions
        if (params != null) {
            when {
                params in 1.0..4.5 -> {
                    score += 0.9
                    reasons += "phone-sized (${trimmed(params)}B)"
                }
                params > 8.0 -> {
                    score -= 1.0
                    reasons += "large for on-device (${trimmed(params)}B)"
                }
                params < 1.0 -> score += 0.2
            }
        }

        // Freshness: a model updated this year is likelier to be the one people
        // actually use; the boost fades over about eight months.
        if (candidate.lastModified > 0) {
            val ageDays = ((System.currentTimeMillis() / 1000) - candidate.lastModified) / 86400.0
            score += 1.1 * exp(-max(ageDays, 0.0) / 240.0)
        }

        // Popularity, compressed so a 5M-download model is not unbeatable.
        if (candidate.downloads > 0) {
            score += min(1.4, log10(candidate.downloads.toDouble() + 1.0) / 2.4)
        }

        return RankedModel(candidate, score, reasons)
    }

    /** Highest score first; ties keep the input order, which the caller sets. */
    fun rank(candidates: List<ModelCandidate>, deviceRamBytes: Long): List<RankedModel> =
        candidates
            .map { score(it, deviceRamBytes) }
            .sortedByDescending { it.score }

    fun trimmed(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString() else String.format(Locale.US, "%.1f", value)
}

/**
 * The model catalogue: what to search for, what is known to work, and the
 * labels the shop shows.
 *
 * A live Hugging Face search supplies most of the list; [curated] is a short
 * hand-checked set that is always offered, so the shop is useful on a network
 * where the search API is unreachable and the "recommended" row has a sane
 * default on the very first launch.
 */
object ModelCatalog {

    /** The default the spec names: a 2B Qwen, Q4_K_M, non-thinking. */
    val DEFAULT_REPO = "unsloth/Qwen3.5-2B-GGUF"
    val DEFAULT_FILE = "Qwen3.5-2B-Q4_K_M.gguf"

    /** The three models a person is asked to choose from, lightest first. */
    enum class Choice(val candidate: ModelCandidate) {
        QUICK(QWEN_2B), COMPRESSED(BONSAI_4B), SMART(QWEN_4B),

        /** Knows less than [QUICK]. Here to be compared, never taken or recommended by the app. */
        TINY(BONSAI_2B);

        companion object {
            /**
             * The order they are shown in. The quick one stands first: on a phone it read a
             * question almost twice as fast as Bonsai 4B. Bonsai comes next where the processor
             * has the [matrix] instructions its code is written for; elsewhere it is the
             * slowest of the three. What is there for comparison only stands last.
             */
            fun shown(matrix: Boolean): List<Choice> =
                if (matrix) listOf(QUICK, COMPRESSED, SMART, TINY) else listOf(QUICK, SMART, COMPRESSED, TINY)
        }
    }

    fun curated(): List<ModelCandidate> = Choice.entries.filter { it != Choice.TINY }.map { it.candidate }

    /**
     * True when [candidate] can be loaded without pushing the phone to its limit. The file
     * is mapped, not copied, so it needs less than the shop's ranking assumes.
     */
    fun hasRoom(candidate: ModelCandidate, availableBytes: Long): Boolean =
        availableBytes >= candidate.sizeBytes + ROOM_BESIDE_MODEL

    /** The chat window, the saved reading states and the app itself. */
    const val ROOM_BESIDE_MODEL = 700L * 1024 * 1024

    private val QWEN_2B: ModelCandidate
        get() = ModelCandidate(
            repoId = DEFAULT_REPO,
            fileName = DEFAULT_FILE,
            sizeBytes = 1_280_835_840L,
            downloads = 741_402,
            lastModified = 1_772_466_455L,
            languages = setOf("en", "ko", "ja", "multilingual"),
            tags = listOf("gguf", "qwen", "conversational", "multilingual")
        )

    /**
     * Qwen3.5-4B with every weight brought down to -1, 0 or 1, by PrismML. Only its Q2_0
     * file runs on llama.cpp itself; the two smaller ones need PrismML's own engine.
     * The size is PrismML's rounded figure.
     */
    private val BONSAI_4B: ModelCandidate
        get() = ModelCandidate(
            repoId = "prism-ml/Ternary-Bonsai-2-4B-gguf",
            fileName = "Ternary-Bonsai-2-4B-Q2_0.gguf",
            sizeBytes = 1_210_000_000L,
            lastModified = 1_792_022_400L,
            languages = setOf("multilingual"),
            tags = listOf("gguf", "qwen", "conversational")
        )

    /** The same done to Qwen3.5-2B. PrismML's MMLU-Redux: 67.6, where the 2B itself has 79.4. */
    private val BONSAI_2B: ModelCandidate
        get() = ModelCandidate(
            repoId = "prism-ml/Ternary-Bonsai-2-2B-gguf",
            fileName = "Ternary-Bonsai-2-2B-Q2_0.gguf",
            sizeBytes = 550_000_000L,
            lastModified = 1_792_022_400L,
            languages = setOf("multilingual"),
            tags = listOf("gguf", "qwen", "conversational")
        )

    /** A model the app offers for comparison and never picks by itself. */
    fun forComparison(fileName: String): Boolean = fileName == Choice.TINY.candidate.fileName

    /**
     * Which of the downloaded [fileNames] answers when none was chosen, or the chosen one is
     * gone: the quick one if it is there. A model someone chose is never replaced by this.
     */
    fun unlessChosen(fileNames: List<String>): String? = fileNames.minByOrNull {
        when {
            it == DEFAULT_FILE -> 0
            forComparison(it) -> 2
            else -> 1
        }
    }

    private val QWEN_4B: ModelCandidate
        get() = ModelCandidate(
            repoId = "unsloth/Qwen3.5-4B-GGUF",
            fileName = "Qwen3.5-4B-Q4_K_M.gguf",
            sizeBytes = 2_740_937_888L,
            downloads = 1_608_285,
            lastModified = 1_772_466_497L,
            languages = setOf("en", "ko", "ja", "multilingual"),
            tags = listOf("gguf", "qwen", "conversational", "multilingual")
        )

    /** Whisper models offered in settings; the multilingual ones, by design. */
    fun whisperModels(): List<ModelCandidate> = listOf(
        ModelCandidate(
            repoId = "ggerganov/whisper.cpp",
            fileName = "ggml-base.bin",
            sizeBytes = 147_951_465L,
            downloads = 0,
            lastModified = 1_700_000_000L,
            languages = setOf("multilingual"),
            tags = listOf("whisper", "base")
        ),
        ModelCandidate(
            repoId = "ggerganov/whisper.cpp",
            fileName = "ggml-small.bin",
            sizeBytes = 487_601_967L,
            downloads = 0,
            lastModified = 1_700_000_000L,
            languages = setOf("multilingual"),
            tags = listOf("whisper", "small")
        )
    )

    /** Pulls the Q4_K_M sibling out of a repo's file list; null when there is none. */
    fun pickQuantFile(files: List<ModelCandidate>): ModelCandidate? {
        val usable = files.filter {
            it.fileName.endsWith(".gguf", true) &&
                !it.fileName.contains("mmproj", true) &&
                !it.fileName.contains("imatrix", true)
        }
        val exact = usable.filter { quantOf(it.fileName) == "Q4_K_M" }
        if (exact.isNotEmpty()) return exact.minByOrNull { it.sizeBytes }
        val loose = usable.filter { it.fileName.contains("Q4_K", true) }
        if (loose.isNotEmpty()) return loose.minByOrNull { it.sizeBytes }
        val anyQuant = usable.filter { it.fileName.contains("Q4", true) || it.fileName.contains("IQ4", true) }
        if (anyQuant.isNotEmpty()) return anyQuant.minByOrNull { it.sizeBytes }
        return usable.minByOrNull { it.sizeBytes }
    }

    /**
     * Turns a file name into a candidate. `mmproj` (vision projectors), `imatrix`
     * and split shards other than the first are not runnable models on their own.
     */
    fun candidateFromFile(
        repo: ModelCandidate,
        fileName: String,
        sizeBytes: Long,
        languages: Set<String> = emptySet(),
        tags: List<String> = emptyList()
    ): ModelCandidate? {
        val lower = fileName.lowercase()
        if (!lower.endsWith(".gguf")) return null
        if (lower.contains("mmproj") || lower.contains("imatrix") || lower.contains("lora")) return null
        // PrismML's own packings and draft models: this engine refuses them after the download.
        if (listOf("pq2_0", "ptq1_0", "dflash").any { it in lower }) return null
        if (Regex("-0000[2-9]-of-").containsMatchIn(lower)) return null
        return repo.copy(
            fileName = fileName,
            sizeBytes = sizeBytes,
            languages = if (languages.isEmpty()) repo.languages else languages,
            tags = if (tags.isEmpty()) repo.tags else tags
        )
    }

    /** Quantisation label from a GGUF file name, e.g. `Q4_K_M`. */
    fun quantOf(fileName: String): String {
        val match = Regex("(?i)(IQ\\d[_A-Z0-9]*|Q\\d[_A-Z0-9]*|F16|BF16|F32)")
            .find(fileName.substringBeforeLast('.')) ?: return ""
        return match.value.uppercase()
    }

    /** Parameter count in billions, from `2B`, `1.5B`, `7b`, `3B-Instruct`. */
    fun paramsOf(name: String): Double? {
        val match = Regex("(\\d+(?:\\.\\d+)?)\\s*[Bb](?![a-zA-Z])").find(name) ?: return null
        return match.groupValues[1].toDoubleOrNull()
    }

    fun humanSize(bytes: Long): String = when {
        bytes <= 0 -> "size unknown"
        bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
        bytes >= 1024L * 1024 -> String.format(Locale.US, "%.0f MB", bytes / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }

    /** Language codes a repo advertises, from its tags and description. */
    fun languagesOf(tags: List<String>, description: String = ""): Set<String> {
        val text = (tags.joinToString(" ") + " " + description).lowercase()
        val found = HashSet<String>()
        if (Regex("\\bko\\b|korean|한국").containsMatchIn(text)) found += "ko"
        if (Regex("\\bja\\b|japanese|日本語").containsMatchIn(text)) found += "ja"
        if (Regex("\\ben\\b|english").containsMatchIn(text)) found += "en"
        if (Regex("\\bzh\\b|chinese|中文").containsMatchIn(text)) found += "zh"
        if (text.contains("multilingual")) found += "multilingual"
        return found
    }

    /** Bytes of free memory, as the device reports it right now. */
    fun suggestionBudget(availableBytes: Long): Long =
        (availableBytes * ModelRanker.RAM_BUDGET_FRACTION).toLong()
}
