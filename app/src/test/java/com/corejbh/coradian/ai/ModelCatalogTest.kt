package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {

    @Test
    fun `reads the quantisation out of a file name`() {
        assertEquals("Q4_K_M", ModelCatalog.quantOf("Qwen3.5-2B-Q4_K_M.gguf"))
        assertEquals("Q8_0", ModelCatalog.quantOf("Llama-3.2-3B-Q8_0.gguf"))
        assertEquals("IQ4_XS", ModelCatalog.quantOf("model-IQ4_XS.gguf"))
        assertEquals("BF16", ModelCatalog.quantOf("model-BF16.gguf"))
        assertEquals("", ModelCatalog.quantOf("plain.gguf"))
    }

    @Test
    fun `reads a parameter count in billions`() {
        assertEquals(2.0, ModelCatalog.paramsOf("Qwen3.5-2B-Q4_K_M.gguf")!!, 0.001)
        assertEquals(1.5, ModelCatalog.paramsOf("Qwen2.5-1.5B-Instruct")!!, 0.001)
        assertEquals(7.0, ModelCatalog.paramsOf("Mistral-7b-v0.3")!!, 0.001)
        assertNull(ModelCatalog.paramsOf("no-params-here"))
    }

    @Test
    fun `picks the Q4_K_M sibling and ignores projectors`() {
        val repo = ModelCatalog.curated().first()
        val files = listOfNotNull(
            ModelCatalog.candidateFromFile(repo, "model-mmproj-F16.gguf", 600_000_000),
            ModelCatalog.candidateFromFile(repo, "model-Q8_0.gguf", 2_000_000_000),
            ModelCatalog.candidateFromFile(repo, "model-Q4_K_M.gguf", 1_200_000_000)
        )
        assertEquals(2, files.size)
        val picked = ModelCatalog.pickQuantFile(files)
        assertEquals("model-Q4_K_M.gguf", picked?.fileName)
    }

    @Test
    fun `falls back to the smallest Q4 when there is no exact match`() {
        val repo = ModelCatalog.curated().first()
        val files = listOfNotNull(
            ModelCatalog.candidateFromFile(repo, "a-Q4_K_S.gguf", 1_100_000_000),
            ModelCatalog.candidateFromFile(repo, "b-Q4_0.gguf", 1_300_000_000)
        )
        assertEquals("a-Q4_K_S.gguf", ModelCatalog.pickQuantFile(files)?.fileName)
    }

    @Test
    fun `rejects files that are not runnable models`() {
        val repo = ModelCatalog.curated().first()
        assertNull(ModelCatalog.candidateFromFile(repo, "model-mmproj-F16.gguf", 1))
        assertNull(ModelCatalog.candidateFromFile(repo, "imatrix.gguf", 1))
        assertNull(ModelCatalog.candidateFromFile(repo, "README.md", 1))
        assertNull(ModelCatalog.candidateFromFile(repo, "model-00002-of-00003.gguf", 1))
        assertNotNull(ModelCatalog.candidateFromFile(repo, "model-00001-of-00003.gguf", 1))
    }

    @Test
    fun `builds a download url from the repository and file`() {
        val candidate = ModelCatalog.curated().first()
        assertEquals(
            "https://huggingface.co/${candidate.repoId}/resolve/main/${candidate.fileName}",
            candidate.downloadUrl
        )
    }

    @Test
    fun `the curated default is the one the spec names`() {
        val first = ModelCatalog.curated().first()
        assertEquals("unsloth/Qwen3.5-2B-GGUF", first.repoId)
        assertEquals("Qwen3.5-2B-Q4_K_M.gguf", first.fileName)
        assertEquals("Q4_K_M", first.quant)
    }

    @Test
    fun `offers two multilingual whisper models`() {
        val whisper = ModelCatalog.whisperModels()
        assertEquals(listOf("ggml-base.bin", "ggml-small.bin"), whisper.map { it.fileName })
        assertTrue(whisper.all { it.sizeBytes > 100_000_000 })
    }

    @Test
    fun `formats byte sizes`() {
        assertEquals("1.2 GB", ModelCatalog.humanSize(1_280_835_840L))
        assertEquals("141 MB", ModelCatalog.humanSize(147_951_465L))
        assertEquals("size unknown", ModelCatalog.humanSize(0))
    }

    @Test
    fun `reads language tags`() {
        assertTrue(ModelCatalog.languagesOf(listOf("ko", "ja", "en")).containsAll(listOf("ko", "ja", "en")))
        assertTrue(ModelCatalog.languagesOf(listOf("multilingual")).contains("multilingual"))
        assertTrue(ModelCatalog.languagesOf(emptyList(), "Korean and Japanese capable").contains("ko"))
        assertTrue(ModelCatalog.languagesOf(listOf("zh")).contains("zh"))
    }

    @Test
    fun `builds a shop label with quant and size`() {
        val label = ModelCatalog.curated().first().label
        assertTrue(label.contains("Q4_K_M"))
        assertTrue(label.contains("GB"))
    }

    @Test
    fun `three models to choose from, and one to compare with`() {
        val choices = ModelCatalog.Choice.entries.map { it.candidate }
        assertEquals(4, choices.map { it.repoId }.distinct().size)
        assertEquals(listOf(2.0, 4.0, 4.0, 2.0), choices.map { it.paramsBillions })
        // Bonsai 2B knows less than the 2B it was made from: never recommended.
        assertEquals(choices.dropLast(1), ModelCatalog.curated())
        assertTrue(ModelCatalog.forComparison(ModelCatalog.Choice.TINY.candidate.fileName))
        assertEquals(1, choices.count { ModelCatalog.forComparison(it.fileName) })
        // The only packing of Bonsai that llama.cpp itself can run.
        assertEquals("Q2_0", ModelCatalog.Choice.COMPRESSED.candidate.quant)
    }

    @Test
    fun `the quick one stands first, and Bonsai next only where its code is fast`() {
        assertEquals(ModelCatalog.Choice.COMPRESSED, ModelCatalog.Choice.shown(matrix = true)[1])
        assertEquals(ModelCatalog.Choice.COMPRESSED, ModelCatalog.Choice.shown(matrix = false)[2])
        listOf(true, false).forEach {
            assertEquals(4, ModelCatalog.Choice.shown(it).toSet().size)
            assertEquals(ModelCatalog.Choice.QUICK, ModelCatalog.Choice.shown(it).first())
            assertEquals(ModelCatalog.Choice.TINY, ModelCatalog.Choice.shown(it).last())
        }
    }

    @Test
    fun `without a choice the quick one answers, and the one to compare with only alone`() {
        val (quick, packed, _, tiny) = ModelCatalog.Choice.entries.map { it.candidate.fileName }
        assertEquals(quick, ModelCatalog.unlessChosen(listOf(tiny, packed, quick)))
        assertEquals(packed, ModelCatalog.unlessChosen(listOf(tiny, packed)))
        assertEquals(tiny, ModelCatalog.unlessChosen(listOf(tiny)))
        assertNull(ModelCatalog.unlessChosen(emptyList()))
    }

    @Test
    fun `packings of another engine are not offered`() {
        val repo = ModelCatalog.Choice.COMPRESSED.candidate
        listOf("B-PQ2_0.gguf", "B-PTQ1_0.gguf", "B-PQ2_0-MTP-Q8_0.gguf", "B-DFlash2-BF16.gguf").forEach {
            assertNull(it, ModelCatalog.candidateFromFile(repo, it, 1))
        }
        assertNotNull(ModelCatalog.candidateFromFile(repo, "B-Q2_0.gguf", 1))
    }

    @Test
    fun `a model has room when its file and the chat fit`() {
        val gb = 1024L * 1024 * 1024
        assertTrue(ModelCatalog.hasRoom(ModelCatalog.Choice.SMART.candidate, 4 * gb))
        assertTrue(ModelCatalog.hasRoom(ModelCatalog.Choice.COMPRESSED.candidate, 2 * gb))
        org.junit.Assert.assertFalse(ModelCatalog.hasRoom(ModelCatalog.Choice.SMART.candidate, 3 * gb))
    }
}
