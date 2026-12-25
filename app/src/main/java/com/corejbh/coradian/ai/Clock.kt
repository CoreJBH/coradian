package com.corejbh.coradian.ai

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * What the model has to be told about time, because it cannot work it out.
 *
 * It was given a bare date. A small model does not know which weekday that is, what time it
 * is, or what "next Tuesday" comes to, and answers with a guess. The phone knows.
 */
object Clock {

    /** One line: the time, the weekday, and the days on either side. */
    fun line(now: LocalDateTime): String {
        val today = now.toLocalDate()
        return "It is now ${day(today)}, %02d:%02d. Yesterday was ${day(today.minusDays(1))}, tomorrow is ${day(today.plusDays(1))}."
            .format(Locale.US, now.hour, now.minute)
    }

    /**
     * This week and the next, day by day, when [question] is about days; otherwise "".
     * Weeks start on Monday, as they do on a Korean or Japanese calendar in speech.
     */
    fun calendar(question: String, today: LocalDate): String {
        if (DAY_WORDS.none { question.contains(it, ignoreCase = true) }) return ""
        val monday = today.with(DayOfWeek.MONDAY)
        fun week(start: LocalDate) = (0L..6L).joinToString(", ") { offset ->
            val date = start.plusDays(offset)
            "${date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US)} ${date.monthValue}/${date.dayOfMonth}"
        }
        return "This week: ${week(monday)}\nNext week: ${week(monday.plusWeeks(1))}"
    }

    /** When a note was last written, the way one would say it. */
    fun ago(millis: Long, today: LocalDate, zone: ZoneId): String {
        val date = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        return when (val days = ChronoUnit.DAYS.between(date, today)) {
            in Long.MIN_VALUE..0L -> "today"
            1L -> "yesterday"
            in 2L..6L -> "$days days ago"
            else -> date.toString()
        }
    }

    private fun day(date: LocalDate) = "$date (${date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)})"

    private val DAY_WORDS = listOf(
        "요일", "주말", "평일", "이번 주", "이번주", "다음 주", "다음주", "며칠", "몇 일", "모레", "글피", "날짜", "디데이",
        "월욜", "화욜", "수욜", "목욜", "금욜", "토욜", "일욜",
        "weekday", "weekend", "this week", "next week", "what day", "monday", "tuesday", "wednesday",
        "thursday", "friday", "saturday", "sunday", "曜日", "週末", "今週", "来週", "明後日", "何日"
    )
}
