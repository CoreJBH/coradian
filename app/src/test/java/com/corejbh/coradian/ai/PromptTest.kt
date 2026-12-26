package com.corejbh.coradian.ai

import com.corejbh.coradian.data.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PromptTest {

    private val saturday = LocalDate.of(2026, 12, 26)

    private fun system(language: AppLanguage, web: Boolean = true) =
        Prompt.system(language, webEnabled = web, today = saturday)

    private fun question(vault: VaultContext = VaultContext.EmptyVault, document: String? = null, time: String = "") =
        Prompt.question("음속측정기 사용법좀", vault, document, time)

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
        assertTrue(system(AppLanguage.EN, web = false).contains("The web is off"))
        assertFalse(system(AppLanguage.EN, web = false).contains("\"query\":\"a few words to look for\"} - Search the web"))
        assertTrue(system(AppLanguage.EN, web = true).contains("One more tool: web_search"))
    }

    @Test
    fun `states the privacy rule for web queries`() {
        assertTrue(system(AppLanguage.EN).contains("Never put note text"))
    }

    @Test
    fun `the day stands under the rules, not in them`() {
        val prompt = system(AppLanguage.EN)
        assertTrue(prompt.contains("Today is 2026-12-26 (Saturday)"))
        assertTrue(prompt.contains("Next week: Mon 12/28"))
        ToolFormat.entries.forEach { format ->
            listOf(true, false).forEach { switch ->
                val whole = Prompt.system(AppLanguage.KO, webEnabled = switch, fast = switch, tools = format, today = saturday)
                assertTrue(whole.startsWith(Prompt.rules(AppLanguage.KO, format)))
            }
        }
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
    fun `the rules are the same on every day and with every switch`() {
        // They are read once and kept in a file. A date in them would throw that away.
        AppLanguage.entries.forEach { language ->
            val rules = Prompt.rules(language)
            assertEquals(rules, Prompt.rules(language))
            assertFalse(rules.contains("Today is"))
            assertFalse(rules.contains("FAST"))
            assertFalse(rules.contains("The web is off"))
        }
    }

    @Test
    fun `a question that needs nothing is sent as it was typed`() {
        // Each word more is read while the person waits.
        listOf(VaultContext.Nothing, VaultContext.EmptyVault, VaultContext.NoMatch("")).forEach {
            assertEquals("음속측정기 사용법좀", question(it))
        }
    }

    @Test
    fun `the notes come first and the question last`() {
        val prompt = question(VaultContext.Found("### 업무/음속측정기 사용법.md\n전원 버튼을 3초"))
        assertTrue(prompt.contains("업무/음속측정기 사용법.md"))
        assertTrue(prompt.indexOf("전원 버튼을 3초") < prompt.indexOf(Prompt.QUESTION_HEADER))
        assertTrue(prompt.endsWith("음속측정기 사용법좀"))
        // How to use them is the same for every question.
        val rules = Prompt.rules(AppLanguage.EN)
        assertTrue(rules.contains("answer from them"))
        assertTrue(rules.contains("just answer from what you know"))
    }

    @Test
    fun `a question about notes that none matched gets their names`() {
        val prompt = question(VaultContext.NoMatch("메모/장보기.md, 메모/회의록.md"))
        assertTrue(prompt.contains("No note shares words with this"))
        assertTrue(prompt.contains("메모/장보기.md"))
        assertTrue(prompt.endsWith("음속측정기 사용법좀"))
    }

    @Test
    fun `an attached document and the hour stand before the question`() {
        val prompt = question(VaultContext.Nothing, document = "[계약서.pdf]\n보증금 500만원", time = "It is now 09:22.")
        assertTrue(prompt.contains("attached this document"))
        assertTrue(prompt.indexOf("보증금 500만원") < prompt.indexOf(Prompt.QUESTION_HEADER))
        assertTrue(prompt.contains("It is now 09:22."))
        assertTrue(prompt.endsWith("음속측정기 사용법좀"))
    }

    @Test
    fun `the brief kind is brief`() {
        AppLanguage.entries.forEach {
            val brief = Prompt.brief(it, saturday)
            assertTrue(brief.length < 110)
            assertTrue(brief.contains("2026-12-26"))
        }
    }

    @Test
    fun `the rules forbid making things up`() {
        assertTrue(system(AppLanguage.EN).contains("Never invent what a note says"))
        assertTrue(system(AppLanguage.EN).contains("never claim to have searched"))
    }
}
