package com.corejbh.coradian.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Format {

    /** 0 B, 812 B, 4.2 KB, 1.3 MB — one decimal from KB up. */
    fun bytes(value: Long): String {
        if (value < 1024) return "$value B"
        val units = listOf("KB", "MB", "GB")
        var size = value.toDouble() / 1024.0
        var unit = 0
        while (size >= 1024 && unit < units.lastIndex) {
            size /= 1024.0
            unit++
        }
        val rounded = (kotlin.math.round(size * 10.0) / 10.0)
        val text = if (abs(rounded - rounded.toLong()) < 0.05) rounded.toLong().toString() else rounded.toString()
        return "$text ${units[unit]}"
    }

    fun date(millis: Long): String =
        SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date(millis)).uppercase(Locale.US)

    fun clock(millis: Long): String =
        SimpleDateFormat("HH:mm", Locale.US).format(Date(millis))

    /** Two-digit counter for the mono stat lines ("04 NOTES"). */
    fun counter(value: Int): String = if (value < 100) value.toString().padStart(2, '0') else value.toString()

    /**
     * A one-paragraph plain-text teaser: the heading is dropped (the row already
     * shows the title), syntax markers are removed, and the result is cut on a
     * word boundary rather than mid-character.
     */
    fun snippet(content: String, limit: Int = 140): String {
        val withoutTitle = content.lineSequence()
            .dropWhile { it.isBlank() }
            .drop(1)
            .joinToString("\n")
            .ifBlank { content }
        var text = withoutTitle
            .replace(Regex("(?s)```.*?```"), " ")
            .replace(Regex("`[^`]*`"), " ")
            .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
            .replace(Regex("\\[\\[([^\\]|]*)(?:\\|[^\\]]*)?]]"), "$1")
            .replace(Regex("^\\s{0,3}#{1,6}\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("^\\s*[-*+]\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("^\\s*>\\s?", RegexOption.MULTILINE), "")
            .replace(Regex("[*_~#>|]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (text.length > limit) {
            val cut = text.take(limit)
            val boundary = cut.lastIndexOf(' ')
            text = (if (boundary > limit / 2) cut.take(boundary) else cut).trimEnd() + "…"
        }
        return text
    }
}
