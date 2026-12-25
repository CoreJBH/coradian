package com.corejbh.coradian.ai

import com.corejbh.coradian.ai.CpuProfile.Engine
import com.corejbh.coradian.ai.CpuProfile.ThreadPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The engine build and the cores a phone gets, from what its processor says of itself. */
class CpuProfileTest {

    private fun cpuinfo(vararg cores: String) =
        cores.withIndex().joinToString("\n") { (index, features) ->
            "processor\t: $index\nBogoMIPS\t: 38.40\nFeatures\t: $features\nCPU implementer\t: 0x41\n"
        }

    private val old = "fp asimd evtstrm aes pmull sha1 sha2 crc32 cpuid"
    private val dot = "$old atomics fphp asimdhp asimdrdm lrcpc dcpop asimddp"
    private val new = "$dot sha3 sm3 sm4 sha512 asimdfhm dit uscat ilrcpc flagm i8mm bf16 bti"

    private fun engines(vararg cores: String) = CpuProfile.engines(CpuProfile.features(cpuinfo(*cores)))

    @Test
    fun `a phone with the matrix instructions gets the build that uses them`() {
        assertEquals(listOf(Engine.I8MM, Engine.DOTPROD, Engine.BASE), engines(new, new, new))
    }

    @Test
    fun `an older phone never gets a build it would crash on`() {
        assertEquals(listOf(Engine.DOTPROD, Engine.BASE), engines(dot, dot))
        assertEquals(listOf(Engine.BASE), engines(old, old))
    }

    @Test
    fun `a feature counts only when each core has it`() {
        assertEquals(listOf(Engine.DOTPROD, Engine.BASE), engines(new, dot))
        assertEquals(listOf(Engine.BASE), engines(new, old))
    }

    @Test
    fun `an unreadable processor file means the build that runs everywhere`() {
        assertEquals(listOf(Engine.BASE), CpuProfile.engines(CpuProfile.features("")))
        assertEquals(listOf(Engine.BASE), CpuProfile.engines(CpuProfile.features("no colon here")))
    }

    // Top frequencies in kHz, as the phones report them.
    private val snapdragon8Gen3 = listOf(2265600L, 2265600L, 3148800L, 3148800L, 3148800L, 2956800L, 2956800L, 3398400L)
    private val exynos2400 = listOf(1959000L, 1959000L, 1959000L, 1959000L, 2592000L, 2592000L, 2592000L, 2900000L, 2900000L, 3207000L)

    @Test
    fun `the slow cores of a Flip6 and an S24+ are left out`() {
        assertEquals(listOf(2, 3, 4, 5, 6, 7), CpuProfile.fastCores(snapdragon8Gen3))
        assertEquals(listOf(4, 5, 6, 7, 8, 9), CpuProfile.fastCores(exynos2400))
        assertEquals(0b11111100L, CpuProfile.mask(CpuProfile.fastCores(snapdragon8Gen3)))
    }

    @Test
    fun `equal cores are all used and unknown ones are not chosen from`() {
        assertEquals(listOf(0, 1, 2, 3), CpuProfile.fastCores(List(4) { 2000000L }))
        assertEquals(emptyList<Int>(), CpuProfile.fastCores(listOf(2000000L, 0L)))
        assertEquals(emptyList<Int>(), CpuProfile.fastCores(emptyList()))
        // One fast core alone would be a queue, not a choice.
        assertEquals(emptyList<Int>(), CpuProfile.fastCores(listOf(1000000L, 1000000L, 3000000L)))
        assertEquals(0L, CpuProfile.mask(emptyList()))
    }

    @Test
    fun `reading takes four threads and writing three`() {
        assertEquals(ThreadPlan(read = 6, write = 3), CpuProfile.threads(cores = 8, fastCores = 6))
        assertEquals(ThreadPlan(read = 6, write = 3), CpuProfile.threads(cores = 10, fastCores = 6))
        // Unknown cores: one stays with the screen.
        assertEquals(ThreadPlan(read = 3, write = 3), CpuProfile.threads(cores = 4, fastCores = 0))
        // Two fast cores: a third thread would wait on a slow one.
        assertEquals(ThreadPlan(read = 2, write = 2), CpuProfile.threads(cores = 8, fastCores = 2))
        assertEquals(ThreadPlan(read = 2, write = 2), CpuProfile.threads(cores = 1, fastCores = 0))
    }

    @Test
    fun `a hot phone gets fewer threads`() {
        val cool = CpuProfile.threads(8, 6, thermalStatus = CpuProfile.THERMAL_NONE)
        val light = CpuProfile.threads(8, 6, thermalStatus = CpuProfile.THERMAL_LIGHT)
        val warm = CpuProfile.threads(8, 6, thermalStatus = CpuProfile.THERMAL_MODERATE)
        val hot = CpuProfile.threads(8, 6, thermalStatus = CpuProfile.THERMAL_SEVERE)
        assertEquals(ThreadPlan(6, 3), cool)
        assertEquals(ThreadPlan(4, 3), light)
        assertEquals(ThreadPlan(3, 2), warm)
        assertEquals(ThreadPlan(2, 2), hot)
        assertEquals(hot, CpuProfile.threads(8, 6, thermalStatus = 6))
    }

    @Test
    fun `the weights are copied only with room to spare`() {
        val model = 1_280_835_840L
        assertTrue(CpuProfile.mayRepack(4L * 1024 * 1024 * 1024, model))
        assertFalse(CpuProfile.mayRepack(1500L * 1024 * 1024, model))
        assertFalse(CpuProfile.mayRepack(4L * 1024 * 1024 * 1024, 0L))
    }

    @Test
    fun `what an answer cost adds up over its rounds`() {
        val cost = AnswerCost(900, 0, 3_000_000, 10, 1_000_000) + AnswerCost(1000, 850, 500_000, 30, 3_000_000)
        assertEquals(1050L, cost.readTokens)
        assertEquals(3.5, cost.readSeconds, 1e-9)
        assertEquals(10.0, cost.writtenPerSecond, 1e-9)
        assertEquals(0.0, AnswerCost(5, 0, 1, 0, 0).writtenPerSecond, 1e-9)
    }
}
