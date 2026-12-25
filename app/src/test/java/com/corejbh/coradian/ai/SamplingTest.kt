package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class SamplingTest {

    @Test
    fun `Qwen3,5 runs on the numbers Qwen gives for it`() {
        listOf("qwen35", "qwen35moe", " Qwen35 ").forEach {
            assertEquals(Sampling.QWEN35, Sampling.forModel(it))
        }
        assertEquals(1.0f, Sampling.QWEN35.repeatPenalty)
    }

    @Test
    fun `every other model keeps what it had`() {
        listOf(null, "", "qwen2", "qwen3", "gemma3", "llama").forEach {
            assertEquals(Sampling.DEFAULT, Sampling.forModel(it))
        }
    }
}
