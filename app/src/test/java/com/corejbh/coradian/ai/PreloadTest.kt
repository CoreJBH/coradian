package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PreloadTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val gb = 1024L * 1024 * 1024
    private val model = ModelCatalog.Choice.COMPRESSED.candidate.sizeBytes
    private val fine = Preload.Phone(CpuProfile.THERMAL_NONE, powerSave = false, availableBytes = 4 * gb, lowMemory = false)

    @Test
    fun `a phone that is fine loads ahead`() {
        assertTrue(Preload.allowed(fine, model))
        assertTrue(Preload.allowed(fine.copy(thermalStatus = CpuProfile.THERMAL_LIGHT), model))
    }

    @Test
    fun `heat, battery saver and little memory put it off until the question`() {
        assertFalse(Preload.allowed(fine.copy(thermalStatus = CpuProfile.THERMAL_MODERATE), model))
        assertFalse(Preload.allowed(fine.copy(powerSave = true), model))
        assertFalse(Preload.allowed(fine.copy(lowMemory = true), model))
        assertFalse(Preload.allowed(fine.copy(availableBytes = model + 1), model))
        assertFalse("no model", Preload.allowed(fine, 0L))
        // In memory already, only the work counts.
        assertTrue(Preload.mayRead(fine.copy(availableBytes = 0L)))
        assertFalse(Preload.mayRead(fine.copy(thermalStatus = CpuProfile.THERMAL_SEVERE)))
    }

    @Test
    fun `a state belongs to one model, one build and one set of rules`() {
        val states = File(folder.root, "rules")
        val file = folder.newFile("a.gguf").apply { writeText("weights"); setLastModified(1_000_000L) }
        fun state(rules: String = "r", build: String = "1", of: File = file) = Preload.stateFile(states, of, rules, build)
        val first = state()
        assertEquals(first, state())
        assertEquals(states, first!!.parentFile)
        assertNotEquals(first, state(rules = "r2"))
        assertNotEquals(first, state(build = "2"))
        assertNotEquals(first, state(of = folder.newFile("b.gguf").apply { writeText("weights"); setLastModified(1_000_000L) }))
        // The same name downloaded again.
        file.setLastModified(9_000_000L)
        assertNotEquals(first, state())
        assertNull(Preload.stateFile(null, file, "r", "1"))
    }

    @Test
    fun `only the newest states stay`() {
        val states = folder.newFolder("rules")
        val files = (1..5).map { File(states, "$it.state").apply { writeText("s"); setLastModified(it * 10_000L) } }
        // The oldest was just used, so it is not old any more.
        Preload.tidy(states, files[0], now = 100_000L)
        assertEquals(setOf("1.state", "4.state", "5.state"), states.list()!!.toSet())
        Preload.tidy(null, null)
    }

    @Test
    fun `a load ahead that never ended is not tried again until an answer worked`() {
        val file = File(folder.root, "deep/mark")
        assertTrue(PreloadMark(file).begin())
        // The app ended here. This is the next start.
        val next = PreloadMark(file)
        assertFalse(next.begin())
        assertFalse(next.begin())
        next.end()
        assertTrue(next.begin())
        next.end()
        assertFalse(file.exists())
    }
}
