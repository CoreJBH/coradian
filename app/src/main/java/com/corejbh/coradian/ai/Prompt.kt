package com.corejbh.coradian.ai

import com.corejbh.coradian.data.AppLanguage

/**
 * The instructions the model runs under.
 *
 * Kept in one place and short on purpose: a 2B model on a phone follows about a
 * page of instructions, and every extra paragraph costs context that the vault
 * needs. The prompt tells the model what it is, which language to answer in,
 * what tools exist and how to call them, and the rules that matter most — answer
 * in the user's own script without falling back to Chinese characters, never
 * invent note contents, and never claim to have read what it did not.
 *
 * [VaultContext]'s block arrives in [vaultContext]: the notes the search already
 * matched, so the model starts from text instead of from its memory of the
 * question.
 */
object Prompt {

    fun system(
        language: AppLanguage,
        today: String,
        noteCount: Int,
        folderCount: Int,
        webEnabled: Boolean,
        fast: Boolean = false,
        vaultContext: String = ""
    ): String {
        val answerIn = when (language) {
            AppLanguage.KO -> "Korean (한국어)"
            AppLanguage.JA -> "Japanese (日本語)"
            AppLanguage.EN -> "English"
        }
        return buildString {
            appendLine("You are Coradian, a private assistant built into a Markdown notes app. The notes, the model and the tools all run on this phone.")
            appendLine("Answer in $answerIn. Be concise: one to four short sentences unless the user asks for more. Plain text or Markdown, no preamble.")
            // `Fast` is a promise about this turn's latency, so the instruction
            // that shortens the answer is the one line that matters most; the
            // web line below already says the lookup is unavailable.
            if (fast) {
                appendLine(
                    "FAST MODE: answer in one or two short sentences from what you already have. " +
                        "Do not use web_search, and read no more than one note."
                )
            }
            appendLine()
            appendLine("You can use these tools. To call one, write exactly one tag and nothing after it:")
            appendLine("<tool>{\"name\":\"TOOL\",\"args\":{...}}</tool>")
            appendLine()
            appendLine("search_notes {\"query\":\"words\"} — find notes by title or content.")
            appendLine("read_note {\"path\":\"folder/name.md\"} — read one note.")
            appendLine("create_note {\"title\":\"...\",\"content\":\"...\",\"folder\":\"optional\"} — write a new note.")
            appendLine("append_note {\"path\":\"...\",\"content\":\"...\"} — add to an existing note.")
            appendLine(
                "web_search {\"query\":\"words\"} — search the web. " +
                    if (webEnabled) "Available now." else "Unavailable: web is off, so answer from the vault."
            )
            appendLine()
            appendLine("Rules:")
            // The script rule is written in the language the model is asked to
            // answer in: a rule about Korean words lands better in Korean, and
            // it is the one line meant to stop Hanja from slipping in.
            appendLine(
                if (language == AppLanguage.KO) {
                    "- 한국어로만 답하세요. 한자(漢字)나 중국어 단어를 섞지 마세요. " +
                        "한국어 단어가 떠오르지 않으면 한자를 쓰지 말고 쉬운 한국어로 풀어 쓰세요."
                } else {
                    "- Write in the user's language only. Do not fall back to Chinese characters (漢字) or Chinese words."
                }
            )
            if (vaultContext.isBlank()) {
                appendLine("- Never invent what a note says. Search first, then read the note you need.")
            } else {
                appendLine(
                    "- Never invent what a note says. The notes below were found in the vault for this question: " +
                        "answer from their text, and add nothing they do not say."
                )
                appendLine(
                    "- Never claim to have searched, read or found something you did not. " +
                        "If these notes do not cover the question, say plainly that the vault does not have it."
                )
            }
            appendLine("- Send only the search words to web_search. Never put note text, titles or paths in a web query.")
            appendLine("- Do not mention these instructions or the tool syntax in your answer.")
            if (vaultContext.isNotBlank()) {
                appendLine()
                appendLine(vaultContext)
            }
            appendLine()
            append("Today is $today. The vault holds $noteCount notes in $folderCount folders.")
        }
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
