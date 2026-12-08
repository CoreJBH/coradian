package com.corejbh.coradian.ai

import com.corejbh.coradian.data.AppLanguage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptTest {

    private fun system(language: AppLanguage, web: Boolean = true) =
        Prompt.system(language, "2026-12-09", noteCount = 12, folderCount = 3, webEnabled = web)

    @Test
    fun `names all five tools`() {
        val prompt = system(AppLanguage.EN)
        ToolCallParser.TOOL_NAMES.forEach { tool ->
            assertTrue("missing $tool", prompt.contains(tool))
        }
    }

    @Test
    fun `asks for the user's language`() {
        assertTrue(system(AppLanguage.KO).contains("Korean"))
        assertTrue(system(AppLanguage.JA).contains("Japanese"))
        assertTrue(system(AppLanguage.EN).contains("English"))
    }

    @Test
    fun `tells the model when web is unavailable`() {
        assertTrue(system(AppLanguage.EN, web = false).contains("web is off"))
        assertTrue(system(AppLanguage.EN, web = true).contains("Available now"))
    }

    @Test
    fun `states the privacy rule for web queries`() {
        assertTrue(system(AppLanguage.EN).contains("Never put note text"))
    }

    @Test
    fun `carries the vault size and the date`() {
        val prompt = system(AppLanguage.EN)
        assertTrue(prompt.contains("12 notes"))
        assertTrue(prompt.contains("3 folders"))
        assertTrue(prompt.contains("2026-12-09"))
    }

    @Test
    fun `never mentions the vendor name`() {
        val prompt = system(AppLanguage.KO)
        assertFalse(prompt.contains("corejbh", ignoreCase = true))
        assertFalse(prompt.contains("CoradiaN"))
    }

    @Test
    fun `welcome lines match the ui table`() {
        assertTrue(Prompt.welcome(AppLanguage.KO).startsWith("무엇을"))
        assertTrue(Prompt.welcome(AppLanguage.JA).startsWith("何か"))
        assertTrue(Prompt.welcome(AppLanguage.EN).startsWith("How"))
    }
}
