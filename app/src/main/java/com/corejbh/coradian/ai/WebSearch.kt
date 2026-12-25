package com.corejbh.coradian.ai

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Web lookups through DuckDuckGo's no-JavaScript endpoint.
 *
 * The app never posts the query anywhere it needs an account for, sets no
 * cookie jar, and keeps no history: one request, the snippets that come back,
 * and nothing retained after the answer is written. Only the query text leaves
 * the device. The model writes that text and is told to keep notes out of it, but
 * it has read them, so this cannot be guaranteed; that is why `Web` starts off.
 */
object WebSearch {

    private const val ENDPOINT = "https://html.duckduckgo.com/html/"
    private const val MAX_RESULTS = 5
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Coradian) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

    data class Hit(val title: String, val url: String, val snippet: String) {
        fun render(): String = "- $title\n  $url\n  $snippet".trim()
    }

    /** Returns up to [MAX_RESULTS] hits, or an empty list when the lookup failed. */
    fun search(query: String, timeoutMillis: Int = 12_000): List<Hit> = try {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = fetch("$ENDPOINT?q=$encoded")
        parse(body).take(MAX_RESULTS)
    } catch (_: Exception) {
        emptyList()
    }

    fun fetch(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept-Language", "en-US,en;q=0.8")
            setRequestProperty("Accept", "text/html,application/xhtml+xml")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val stream = connection.inputStream
            return stream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Pulls results out of the HTML result page.
     *
     * DuckDuckGo's markup is stable enough for this: each result is an
     * `<a class="result__a" href="…">title</a>` followed by a snippet element
     * (`result__snippet`). The parser is deliberately forgiving, because the
     * page changes shape from time to time and a lookup that returns three
     * good hits is still useful.
     */
    fun parse(html: String): List<Hit> {
        if (html.isBlank()) return emptyList()
        val hits = ArrayList<Hit>()
        val linkPattern = Regex(
            """<a[^>]+class="[^"]*result__a[^"]*"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val snippetPattern = Regex(
            """class="[^"]*result__snippet[^"]*"[^>]*>(.*?)</(?:a|div|td|span)>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val snippets = snippetPattern.findAll(html).map { clean(it.groupValues[1]) }.toList()

        linkPattern.findAll(html).forEachIndexed { index, match ->
            val url = decodeRedirect(match.groupValues[1])
            if (url.isBlank()) return@forEachIndexed
            val title = clean(match.groupValues[2])
            if (title.isBlank()) return@forEachIndexed
            hits += Hit(title, url, snippets.getOrElse(index) { "" })
        }
        if (hits.isNotEmpty()) return hits

        // Lite endpoint markup: links in a table, snippets in the following row.
        val lite = Regex(
            """<a[^>]+class="result-link"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val liteSnippets = Regex(
            """class="result-snippet"[^>]*>(.*?)</td>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        ).findAll(html).map { clean(it.groupValues[1]) }.toList()
        lite.findAll(html).forEachIndexed { index, match ->
            hits += Hit(clean(match.groupValues[2]), decodeRedirect(match.groupValues[1]),
                liteSnippets.getOrElse(index) { "" })
        }
        return hits
    }

    /** DuckDuckGo wraps links as `//duckduckgo.com/l/?uddg=<encoded>`; unwrap that. */
    fun decodeRedirect(href: String): String {
        val marker = "uddg="
        val index = href.indexOf(marker)
        if (index < 0) return href.replace("&amp;", "&").trim()
        val raw = href.substring(index + marker.length).substringBefore('&')
        return try {
            java.net.URLDecoder.decode(raw, "UTF-8").also { if (!it.startsWith("http")) return href.trim() }
        } catch (_: Exception) {
            href.trim()
        }
    }

    fun clean(fragment: String): String =
        fragment
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#x27;", "'")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
}
