package com.corejbh.coradian.ui

import com.corejbh.coradian.data.AppLanguage
import com.corejbh.coradian.ai.AnswerTiming
import com.corejbh.coradian.ai.CpuProfile
import com.corejbh.coradian.ai.Preload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StringsTest {

    private val languages = AppLanguage.entries

    @Test
    fun `there are exactly three languages`() {
        assertEquals(listOf("en", "ko", "ja"), languages.map { it.code })
    }

    @Test
    fun `each language has its own table`() {
        val codes = LocalizedStrings.all.map { it.code }
        assertEquals(listOf("en", "ko", "ja"), codes)
        languages.forEach { language ->
            assertEquals(language.code, LocalizedStrings.of(language).code)
        }
    }

    @Test
    fun `the welcome line is the one the design asked for`() {
        assertEquals("How can I help you?", LocalizedStrings.of(AppLanguage.EN).welcome)
        assertEquals("무엇을 도와드릴까요?", LocalizedStrings.of(AppLanguage.KO).welcome)
        assertEquals("何かお手伝いしましょうか？", LocalizedStrings.of(AppLanguage.JA).welcome)
    }

    @Test
    fun `no table is empty anywhere`() {
        LocalizedStrings.all.forEach { table ->
            val empty = table.javaClass.declaredFields
                .filter { it.type == String::class.java }
                .mapNotNull { field ->
                    field.isAccessible = true
                    val value = field.get(table) as? String
                    if (value.isNullOrBlank()) field.name else null
                }
            assertTrue("${table.code} has empty strings: $empty", empty.isEmpty())
        }
    }

    @Test
    fun `no table contains chinese characters`() {
        val chinese = Regex("[\\u4E00-\\u9FFF]")
        LocalizedStrings.all.forEach { table ->
            table.javaClass.declaredFields
                .filter { it.type == String::class.java }
                .forEach { field ->
                    field.isAccessible = true
                    val value = field.get(table) as? String ?: return@forEach
                    // The Japanese table legitimately uses kanji, which share the
                    // Han range; Japanese text is allowed, simplified Chinese-only
                    // strings are not. This asserts the Korean and English tables
                    // are clean, and that the app never ships a zh table.
                    if (table.code != "ja" && field.name != "languageDetail") {
                        assertFalse(
                            "${table.code}.${field.name} contains Han characters",
                            chinese.containsMatchIn(value)
                        )
                    }
                }
        }
        assertFalse(LocalizedStrings.all.any { it.code == "zh" })
    }

    @Test
    fun `the offline promise and the web promise are both written`() {
        val ko = LocalizedStrings.of(AppLanguage.KO)
        assertTrue(ko.privacyBody.contains("업로드"))
        assertTrue(ko.webDetail.contains("검색어"))
        val en = LocalizedStrings.of(AppLanguage.EN)
        assertTrue(en.privacyBody.contains("Nothing is uploaded"))
    }

    @Test
    fun `language names are shown in their own script`() {
        assertEquals("English", LocalizedStrings.label(AppLanguage.EN))
        assertEquals("한국어", LocalizedStrings.label(AppLanguage.KO))
        assertEquals("日本語", LocalizedStrings.label(AppLanguage.JA))
    }

    @Test
    fun `device locale picks a supported language and falls back to English`() {
        assertEquals(AppLanguage.KO, AppLanguage.forDevice("ko_KR"))
        assertEquals(AppLanguage.JA, AppLanguage.forDevice("ja_JP"))
        assertEquals(AppLanguage.EN, AppLanguage.forDevice("en_US"))
        assertEquals(AppLanguage.EN, AppLanguage.forDevice("de_DE"))
        assertEquals(AppLanguage.EN, AppLanguage.from("unknown"))
    }

    @Test
    fun `the wait is told in its parts`() {
        val ko = LocalizedStrings.of(AppLanguage.KO)
        assertEquals("미리 불러오기 3.2초 · 첫 글자 0.8초", ko.answerTiming(AnswerTiming(3210, true, 812)))
        assertEquals("불러오기 3.2초 · 첫 글자 4.0초", ko.answerTiming(AnswerTiming(3210, false, 4012)))
        assertEquals("첫 글자 0.8초", ko.answerTiming(AnswerTiming(null, true, 812)))
        assertEquals(null, ko.answerTiming(AnswerTiming(null, false, null)))
        AppLanguage.entries.forEach {
            assertEquals(2, LocalizedStrings.of(it).answerTiming(AnswerTiming(1000, true, 1000))!!.split(" · ").size)
        }
    }

    @Test
    fun `a wait and its reason are not hidden`() {
        val ko = LocalizedStrings.of(AppLanguage.KO)
        assertEquals("기다림 1.8초 · 첫 글자 2.4초", ko.answerTiming(AnswerTiming(null, false, 2400, waitedMillis = 1800)))
        assertEquals("첫 글자 0.6초", ko.answerTiming(AnswerTiming(null, false, 600, waitedMillis = 20)))
        assertEquals(
            "불러오기 2.7초 (폰이 뜨거워 미리 못 함) · 첫 글자 3.4초 · 폰이 따뜻함",
            ko.answerTiming(AnswerTiming(2700, false, 3400, notAhead = Preload.Reason.HOT, thermalStatus = CpuProfile.THERMAL_SEVERE))
        )
    }
}
