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

    /** The day with its weekday, and the days on either side. */
    fun today(today: LocalDate): String =
        "Today is ${day(today)}. Yesterday was ${day(today.minusDays(1))}, tomorrow is ${day(today.plusDays(1))}."

    /**
     * This week and the next, day by day, so that nothing has to be counted.
     * Weeks start on Monday, as they do on a Korean or Japanese calendar in speech.
     */
    fun weeks(today: LocalDate): String {
        val monday = today.with(DayOfWeek.MONDAY)
        fun week(start: LocalDate) = (0L..6L).joinToString(", ") { offset ->
            val date = start.plusDays(offset)
            "${date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US)} ${date.monthValue}/${date.dayOfMonth}"
        }
        return "This week: ${week(monday)}\nNext week: ${week(monday.plusWeeks(1))}"
    }

    /** The hour, when [question] asks for it; otherwise "". It is the one thing no reading ahead can know. */
    fun time(question: String, now: LocalDateTime): String =
        if (TIME_WORDS.none { question.contains(it, ignoreCase = true) }) ""
        else "It is now %02d:%02d.".format(Locale.US, now.hour, now.minute)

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

    private val TIME_WORDS = listOf(
        "몇 시", "몇시", "지금", "시간", "아까", "방금", "이따", "오전", "오후",
        "time", "o'clock", "right now", "何時", "今、", "時間", "いま"
    )
}
