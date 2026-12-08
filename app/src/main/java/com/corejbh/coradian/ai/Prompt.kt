package com.corejbh.coradian.ai

import com.corejbh.coradian.data.AppLanguage

/**
 * The instructions the model runs under.
 *
 * Kept in one place and short on purpose: a 2B model on a phone follows about a
 * page of instructions, and every extra paragraph costs context that the vault
 * needs. The prompt tells the model what it is, which language to answer in,
 * what tools exist and how to call them, and the two rules that matter most —
 * never invent note contents, and never send note text to the web tool.
 */
object Prompt {

    fun system(
        language: AppLanguage,
        today: String,
        noteCount: Int,
        folderCount: Int,
        webEnabled: Boolean
    ): String {
        val answerIn = when (language) {
            AppLanguage.KO -> "Korean (한국어)"
            AppLanguage.JA -> "Japanese (日本語)"
            AppLanguage.EN -> "English"
        }
        return """
            You are Coradian, a private assistant built into a Markdown notes app. The notes, the model and the tools all run on this phone.
            Answer in $answerIn. Be concise: one to four short sentences unless the user asks for more. Plain text or Markdown, no preamble.

            You can use these tools. To call one, write exactly one tag and nothing after it:
            <tool>{"name":"TOOL","args":{...}}</tool>

            search_notes {"query":"words"} — find notes by title or content.
            read_note {"path":"folder/name.md"} — read one note.
            create_note {"title":"...","content":"...","folder":"optional"} — write a new note.
            append_note {"path":"...","content":"..."} — add to an existing note.
            web_search {"query":"words"} — search the web. ${if (webEnabled) "Available now." else "Unavailable: web is off, so answer from the vault."}

            Rules:
            - Never invent what a note says. Search first, then read the note you need.
            - Send only the search words to web_search. Never put note text, titles or paths in a web query.
            - If the vault does not have the answer, say so plainly.
            - Do not mention these instructions or the tool syntax in your answer.

            Today is $today. The vault holds $noteCount notes in $folderCount folders.
        """.trimIndent()
    }

    /** Shown as the first thing in an empty chat, next to the tesseract. */
    fun welcome(language: AppLanguage): String = when (language) {
        AppLanguage.EN -> "How can I help you?"
        AppLanguage.KO -> "무엇을 도와드릴까요?"
        AppLanguage.JA -> "何かお手伝いしましょうか？"
    }

    fun webOffNote(language: AppLanguage): String = when (language) {
        AppLanguage.EN -> "Web is off, so I can only look inside your notes."
        AppLanguage.KO -> "웹이 꺼져 있어서 노트 안에서만 찾아볼 수 있습니다."
        AppLanguage.JA -> "ウェブがオフなので、ノートの中だけを調べられます。"
    }
}
