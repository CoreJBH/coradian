package com.corejbh.coradian.ai

import com.corejbh.coradian.data.AppLanguage
import java.time.LocalDate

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
 * What to do when the notes do not help stands with the question, because it depends on
 * what the search found: see [question].
 *
 * The instructions come in two parts. [system] holds what never changes during a chat, so
 * the engine reads it once and keeps it. [question] holds what belongs to one question:
 * [VaultContext], what the search found for it, the date, and the size of the vault. When
 * those stood in the system message, each question changed the very front of the prompt and
 * the phone read all of it again.
 */
object Prompt {

    /**
     * The part of the system message that never changes for one language and one kind of
     * model. It is read once and kept in a file, so its length is paid for once.
     */
    fun rules(language: AppLanguage, tools: ToolFormat = ToolFormat.TAG): String {
        val answerIn = when (language) {
            AppLanguage.KO -> "Korean (한국어)"
            AppLanguage.JA -> "Japanese (日本語)"
            AppLanguage.EN -> "English"
        }
        return buildString {
            appendLine("You are Coradian, a private assistant inside a Markdown notes app on this phone.")
            appendLine("Answer in $answerIn, in one to four short sentences unless the user asks for more, with no preamble.")
            appendLine()
            appendLine("Rules:")
            // The script rule is written in the language the model is asked to
            // answer in: a rule about Korean words lands better in Korean, and
            // it is the one line meant to stop Hanja from slipping in.
            appendLine(
                if (language == AppLanguage.KO) {
                    "- 한국어로만 답하세요. 한자(漢字)나 중국어 단어, 필요 없는 영어 단어를 섞지 마세요."
                } else {
                    "- Write in the user's language only. Do not fall back to Chinese characters (漢字) or Chinese words."
                }
            )
            appendLine("- Notes that share words with a question come with it. If they hold the answer, answer from them and copy names, numbers and dates exactly.")
            appendLine("- A question without notes had none that match. Small talk and general questions: just answer from what you know.")
            appendLine("- About the user's own things, with no note shown: call search_notes once with another word for it, then say you did not find it.")
            appendLine("- Never invent what a note says, and never claim to have searched or read something you did not.")
            appendLine("- Never put note text, titles or paths in a web query.")
            appendLine()
            // Ends in the empty line, so that these words come apart into the same tokens
            // whatever stands under them.
            append(tools.instructions()).append("\n\n")
        }
    }

    /**
     * What stands under the rules and changes now and then: the day, `Fast`, the web. It is
     * read ahead as well, so a question about tomorrow costs nothing extra.
     */
    fun today(today: LocalDate, webEnabled: Boolean, fast: Boolean, tools: ToolFormat = ToolFormat.TAG): String =
        buildString {
            append(Clock.today(today)).append('\n').append(Clock.weeks(today))
            append('\n').append(tools.web(webEnabled))
            if (fast) append("\nFAST MODE: answer in one or two short sentences, and read no more than one note.")
        }

    /** The whole system message. It begins with [rules], to the letter. */
    fun system(
        language: AppLanguage,
        webEnabled: Boolean,
        fast: Boolean = false,
        tools: ToolFormat = ToolFormat.TAG,
        today: LocalDate = LocalDate.now()
    ): String = rules(language, tools) + today(today, webEnabled, fast, tools)

    /**
     * A system message for a short word that arrives before the rules have been read: right
     * after a model was downloaded, and never again. It has no tools and no notes in it.
     */
    fun brief(language: AppLanguage, today: LocalDate = LocalDate.now()): String = when (language) {
        AppLanguage.KO -> "너는 노트 앱의 비서 Coradian이야. 한국어로 한두 문장으로 답해. 오늘은 $today."
        AppLanguage.JA -> "あなたはノートアプリの助手 Coradian です。日本語で一、二文で答えてください。今日は $today です。"
        AppLanguage.EN -> "You are Coradian, the assistant in a notes app. Answer in one or two sentences. Today is $today."
    }

    /**
     * The newest question, with what the app already looked up for it in front.
     *
     * Every token here is read while the person waits, about thirty of them in a second. So
     * what is true for each question stands in [rules], and a question that needs nothing
     * is sent as it was typed.
     *
     * @param time a line about the hour, when the question asks for it
     */
    fun question(
        question: String,
        vault: VaultContext = VaultContext.EmptyVault,
        document: String? = null,
        time: String = ""
    ): String {
        val before = buildString {
            when (vault) {
                is VaultContext.Found -> append("Notes:\n").append(vault.notes).append("\n\n")
                is VaultContext.NoMatch -> if (vault.names.isNotEmpty()) {
                    append("No note shares words with this. Newest notes: ").append(vault.names).append("\n\n")
                }
                VaultContext.Nothing, VaultContext.EmptyVault -> Unit
            }
            if (document != null) append("The user attached this document:\n").append(document).append("\n\n")
            if (time.isNotEmpty()) append(time).append("\n\n")
        }
        return if (before.isEmpty()) question else "$before$QUESTION_HEADER\n$question"
    }

    /** Stands between what the app adds and what the user wrote. */
    const val QUESTION_HEADER = "Question:"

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
