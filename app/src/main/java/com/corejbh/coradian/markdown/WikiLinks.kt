package com.corejbh.coradian.markdown

import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteKeys

/**
 * `[[WikiLink]]` and `#tag` extraction.
 *
 * The rules are deliberately narrow, because both are drawn as tappable chips:
 * a false positive becomes a link to a note that does not exist.
 *
 *   [[Target]]            a link to the note titled or filed as "Target"
 *   [[Target|shown]]      the same link, displayed as "shown"
 *   #tag                  a tag of letters, digits, `_`, `-` and `/`
 *
 * A tag must start with a letter, so `#00E5FF` in a colour list and a `#`
 * heading marker (`# Title`) are not tags. Code fences and inline code are
 * stripped before scanning, so a tag inside a code sample is not indexed.
 */
object WikiLinks {

    private val WIKI = Regex("""\[\[([^\[\]\n|]{1,160})(?:\|([^\[\]\n]{1,160}))?]]""")
    private val TAG = Regex("""(?<![\p{L}\p{N}_#/])#(\p{L}[\p{L}\p{N}_\-/]{0,40})""")
    private val INLINE_CODE = Regex("`[^`\n]*`")
    private val WHITESPACE = Regex("\\s+")

    /** Distinct link targets, in first-appearance order. */
    fun targetsIn(text: String): List<String> =
        WIKI.findAll(text)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { normalize(it) }
            .toList()

    /** Distinct tags, lowercase and without the `#`, in first-appearance order. */
    fun tagsIn(text: String): List<String> =
        TAG.findAll(stripCode(text))
            .map { it.groupValues[1].lowercase() }
            .distinct()
            .toList()

    fun normalize(raw: String): String = raw.trim().lowercase().replace(WHITESPACE, " ")

    /**
     * Removes fenced blocks (including an unclosed fence, which the renderer
     * also treats as code to the end of the note) and inline code spans.
     */
    fun stripCode(text: String): String {
        if (text.isEmpty()) return text
        val out = StringBuilder(text.length)
        var fence: String? = null
        text.split('\n').forEach { line ->
            val trimmed = line.trimStart()
            if (fence == null) {
                if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                    fence = if (trimmed.startsWith("```")) "```" else "~~~"
                } else {
                    out.append(line).append('\n')
                }
            } else if (trimmed.startsWith(fence!!)) {
                fence = null
            }
        }
        return INLINE_CODE.replace(out.toString(), " ")
    }

    /** The note a link target points at, by title first, then by file name. */
    fun resolve(target: String, notes: List<Note>): Note? {
        val key = normalize(target)
        if (key.isEmpty()) return null
        val fileKey = key.replace('-', ' ').replace('_', ' ')
        return notes.firstOrNull { NoteKeys.normalize(it.title) == key }
            ?: notes.firstOrNull { NoteKeys.fileKey(it.fileName) == fileKey }
    }
}
