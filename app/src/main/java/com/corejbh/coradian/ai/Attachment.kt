package com.corejbh.coradian.ai

/**
 * A question with a document under it, as one chat message.
 *
 * The two are written together and taken apart here. The search has to see the question
 * alone, or the words of the document decide which notes come up; and only the document may
 * be cut when the window is too small, never the question.
 */
object Attachment {

    private const val SEPARATOR = "\n\n---\n["

    data class Parts(val question: String, val document: String?)

    /** [document] starts with its name in brackets, the way the view model writes it. */
    fun join(question: String, document: String?): String =
        if (document == null) question else "$question\n\n---\n$document"

    fun split(message: String): Parts {
        val at = message.indexOf(SEPARATOR)
        if (at < 0) return Parts(message, null)
        return Parts(message.substring(0, at), message.substring(at + SEPARATOR.length - 1))
    }
}
