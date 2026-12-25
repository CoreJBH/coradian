package com.corejbh.coradian.ai

import com.corejbh.coradian.data.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptTest {

    private fun system(language: AppLanguage, web: Boolean = true) =
        Prompt.system(language, webEnabled = web)

    private fun question(vault: VaultContext = VaultContext.EmptyVault, document: String? = null) =
        Prompt.question("음속측정기 사용법좀", "It is now 2026-12-09 (Wednesday), 09:05.", noteCount = 12, folderCount = 3, vault = vault, document = document)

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
        val prompt = question()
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

    @Test
    fun `forbids Chinese characters in a Korean answer`() {
        val korean = system(AppLanguage.KO)
        assertTrue(korean.contains("한자"))
        assertTrue(korean.contains("한국어로만"))
        // Other languages get the same rule in English, not a Korean sentence.
        val english = system(AppLanguage.EN)
        assertTrue(english.contains("Chinese characters"))
        assertFalse(english.contains("한국어로만"))
    }

    @Test
    fun `the rules are the same for every question`() {
        // They open the prompt. The engine keeps them only while they do not change.
        AppLanguage.entries.forEach { language ->
            assertEquals(system(language), system(language))
            assertFalse(system(language).contains("2026"))
            assertFalse(system(language).contains("Today is"))
        }
    }

    @Test
    fun `the page of notes travels with the question`() {
        val prompt = question(VaultContext.Found("### 업무/음속측정기 사용법.md\n전원 버튼을 3초"))
        assertTrue(prompt.contains("업무/음속측정기 사용법.md"))
        assertTrue(prompt.contains("answer from them"))
        // Shared words are not proof: a general question may still be answered.
        assertTrue(prompt.contains("answer it from what you know"))
        // The notes come first and the question last.
        assertTrue(prompt.indexOf("전원 버튼을 3초") < prompt.indexOf(Prompt.QUESTION_HEADER))
        assertTrue(prompt.endsWith("음속측정기 사용법좀"))
    }

    @Test
    fun `a question no note matched is not told that notes were found`() {
        val prompt = question(VaultContext.NoMatch("메모/장보기.md, 메모/회의록.md"))
        assertTrue(prompt.contains("No note shares words with the question"))
        assertTrue(prompt.contains("answer it from what you know"))
        assertTrue(prompt.contains("메모/장보기.md"))
        assertFalse(prompt.contains("Notes from the vault that share words"))
        assertTrue(prompt.endsWith("음속측정기 사용법좀"))
    }

    @Test
    fun `an attached document stands apart from the notes and before the question`() {
        val prompt = question(VaultContext.NoMatch(""), document = "[계약서.pdf]\n보증금 500만원")
        assertTrue(prompt.contains("attached this document"))
        assertTrue(prompt.indexOf("보증금 500만원") < prompt.indexOf(Prompt.QUESTION_HEADER))
        assertTrue(prompt.endsWith("음속측정기 사용법좀"))
        assertFalse(question().contains("attached this document"))
    }

    @Test
    fun `small talk is not answered with a list of notes`() {
        val prompt = question(VaultContext.SmallTalk)
        assertTrue(prompt.contains("small talk"))
        assertFalse(prompt.contains("vault"))
        assertTrue(prompt.endsWith("음속측정기 사용법좀"))
    }

    @Test
    fun `the rules forbid making things up`() {
        assertTrue(system(AppLanguage.EN).contains("Never invent what a note says"))
        assertTrue(system(AppLanguage.EN).contains("never claim to have searched"))
    }
}
