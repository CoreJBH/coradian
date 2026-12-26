package com.corejbh.coradian.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class ClockTest {

    private val christmas = LocalDate.of(2026, 12, 25)

    @Test
    fun `the weekday and the days around it are said`() {
        assertEquals(
            "Today is 2026-12-25 (Friday). Yesterday was 2026-12-24 (Thursday), tomorrow is 2026-12-26 (Saturday).",
            Clock.today(christmas)
        )
    }

    @Test
    fun `two weeks are named, across the new year`() {
        val text = Clock.weeks(christmas)
        assertTrue(text, text.contains("This week: Mon 12/21"))
        assertTrue(text, text.contains("Next week: Mon 12/28"))
        assertTrue(text, text.contains("Fri 1/1"))
        // Sunday still belongs to the week that began on Monday.
        assertEquals(text, Clock.weeks(LocalDate.of(2026, 12, 27)))
    }

    @Test
    fun `only a question about the hour pays for it`() {
        val now = LocalDateTime.of(2026, 12, 25, 8, 5)
        assertEquals("It is now 08:05.", Clock.time("지금 몇 시야?", now))
        assertEquals("", Clock.time("비트코인이 뭐야", now))
    }

    @Test
    fun `a note's age is counted in days, not hours`() {
        val zone = ZoneId.of("Asia/Seoul")
        fun at(day: Int, hour: Int) = LocalDateTime.of(2026, 12, day, hour, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals("today", Clock.ago(at(25, 0), christmas, zone))
        assertEquals("yesterday", Clock.ago(at(24, 23), christmas, zone))
        assertEquals("3 days ago", Clock.ago(at(22, 12), christmas, zone))
        assertEquals("2026-12-01", Clock.ago(at(1, 12), christmas, zone))
        // A clock that was set back must not make a note come from the future.
        assertEquals("today", Clock.ago(at(26, 1), christmas, zone))
    }
}
