package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRankerTest {

    private val gb = 1024L * 1024 * 1024

    private fun candidate(
        name: String,
        quant: String,
        sizeGb: Double,
        downloads: Long = 1000,
        ageDays: Long = 30,
        languages: Set<String> = setOf("en"),
        gated: Boolean = false
    ) = ModelCandidate(
        repoId = "someone/$name",
        fileName = "$name-$quant.gguf",
        sizeBytes = (sizeGb * gb).toLong(),
        downloads = downloads,
        lastModified = (System.currentTimeMillis() / 1000) - ageDays * 86400,
        languages = languages,
        gated = gated
    )

    @Test
    fun `prefers a Q4_K_M that fits over a bigger Q8 that does not`() {
        val good = candidate("Qwen3.5-2B", "Q4_K_M", 1.2, languages = setOf("en", "ko", "ja"))
        val bad = candidate("Qwen3.5-8B", "Q8_0", 8.5, downloads = 500_000)
        val ranked = ModelRanker.rank(listOf(bad, good), deviceRamBytes = 3 * gb)
        assertEquals(good.repoId, ranked.first().candidate.repoId)
        assertTrue(ranked.first().reasons.any { it.contains("Q4_K_M") })
        assertTrue(ranked.last().reasons.any { it.contains("does not fit") })
    }

    @Test
    fun `prefers a model that lists Korean and Japanese`() {
        val multilingual = candidate("Qwen-Ko", "Q4_K_M", 1.3, languages = setOf("en", "ko", "ja"))
        val englishOnly = candidate("Llama-En", "Q4_K_M", 1.3, languages = setOf("en"))
        val ranked = ModelRanker.rank(listOf(englishOnly, multilingual), deviceRamBytes = 4 * gb)
        assertEquals(multilingual.repoId, ranked.first().candidate.repoId)
        assertTrue(ranked.first().reasons.any { it.contains("Korean") })
    }

    @Test
    fun `excludes a gated repository`() {
        val gated = candidate("Gated", "Q4_K_M", 1.0, gated = true)
        val ranked = ModelRanker.score(gated, 4 * gb)
        assertTrue(ranked.score < -50)
    }

    @Test
    fun `prefers a fresh model over a stale one of the same size`() {
        val fresh = candidate("Fresh", "Q4_K_M", 1.2, ageDays = 5)
        val stale = candidate("Stale", "Q4_K_M", 1.2, ageDays = 900)
        val ranked = ModelRanker.rank(listOf(stale, fresh), deviceRamBytes = 4 * gb)
        assertEquals(fresh.repoId, ranked.first().candidate.repoId)
    }

    @Test
    fun `penalises a Chinese-only language set`() {
        val chinese = candidate("Zh-Only", "Q4_K_M", 1.2, languages = setOf("zh"))
        val neutral = candidate("Neutral", "Q4_K_M", 1.2, languages = emptySet())
        val ranked = ModelRanker.rank(listOf(chinese, neutral), deviceRamBytes = 4 * gb)
        assertEquals(neutral.repoId, ranked.first().candidate.repoId)
    }

    @Test
    fun `prefers a phone sized model to an eight billion parameter one`() {
        val small = candidate("Small-2B", "Q4_K_M", 1.2)
        val large = candidate("Large-13B", "Q4_K_M", 1.2)
        val ranked = ModelRanker.rank(listOf(large, small), deviceRamBytes = 4 * gb)
        assertEquals(small.repoId, ranked.first().candidate.repoId)
    }

    @Test
    fun `never divides by a zero budget`() {
        val ranked = ModelRanker.rank(listOf(candidate("Any", "Q4_K_M", 1.0)), deviceRamBytes = 0)
        assertEquals(1, ranked.size)
        assertTrue(ranked.first().score.isFinite())
    }

    @Test
    fun `keeps the input order when two candidates score the same`() {
        val a = candidate("A", "Q4_K_M", 1.2)
        val b = candidate("B", "Q4_K_M", 1.2)
        val ranked = ModelRanker.rank(listOf(a, b), deviceRamBytes = 4 * gb)
        assertEquals(listOf(a.repoId, b.repoId), ranked.map { it.candidate.repoId })
    }

    @Test
    fun `formats a parameter count without noise`() {
        assertEquals("2", ModelRanker.trimmed(2.0))
        assertEquals("1.5", ModelRanker.trimmed(1.5))
    }
}
