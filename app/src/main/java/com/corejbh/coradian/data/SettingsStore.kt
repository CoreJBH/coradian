package com.corejbh.coradian.data

import android.content.Context
import java.util.Locale

/** The three languages the app speaks. Chinese is deliberately not offered. */
enum class AppLanguage(val code: String) {
    EN("en"),
    KO("ko"),
    JA("ja");

    companion object {
        fun from(code: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: EN

        /** First launch picks the device's language when it is one of the three. */
        fun forDevice(tag: String): AppLanguage = when {
            tag.startsWith("ko") -> KO
            tag.startsWith("ja") -> JA
            else -> EN
        }
    }
}

/**
 * What the app remembers about the user's choices.
 *
 * Plain [android.content.SharedPreferences]: a handful of small values, no
 * database, nothing that needs migrating. Everything here is a choice the user
 * made — the language, whether AI starts on, whether `Web` may be used, which
 * model files are active — so none of it is inferred or reset behind their back.
 */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("coradian.settings", Context.MODE_PRIVATE)

    var language: AppLanguage
        get() = AppLanguage.from(prefs.getString(KEY_LANGUAGE, null))
        set(value) = prefs.edit().putString(KEY_LANGUAGE, value.code).apply()

    /** True until the first launch has chosen a language from the device locale. */
    var languageChosen: Boolean
        get() = prefs.getBoolean(KEY_LANGUAGE_CHOSEN, false)
        set(value) = prefs.edit().putBoolean(KEY_LANGUAGE_CHOSEN, value).apply()

    var aiEnabled: Boolean
        get() = prefs.getBoolean(KEY_AI_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_AI_ENABLED, value).apply()

    /**
     * Whether the agent may look things up. Off until the user turns it on: the
     * model writes the query itself, right after reading the user's notes, and
     * no code can tell whether a word in it came from one of them.
     */
    var webEnabled: Boolean
        get() = prefs.getBoolean(KEY_WEB_ENABLED, WEB_ENABLED_DEFAULT)
        set(value) = prefs.edit().putBoolean(KEY_WEB_ENABLED, value).apply()

    /**
     * The chat's `Fast` mode: shorter answers, a lighter vault excerpt, no web
     * lookup, and one core's worth of threads more. Off by default — the full
     * answer is what a question gets until the user asks for speed.
     */
    var fastMode: Boolean
        get() = prefs.getBoolean(KEY_FAST_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_FAST_MODE, value).apply()

    /**
     * Whether the notes may be looked through while the phone charges and lies idle. It only
     * prepares suggestions: no note changes until the person picks one.
     */
    var tidyWhileCharging: Boolean
        get() = prefs.getBoolean(KEY_TIDY_CHARGING, true)
        set(value) = prefs.edit().putBoolean(KEY_TIDY_CHARGING, value).apply()

    /** File name inside `files/models`, not a path. */
    var llamaModel: String?
        get() = prefs.getString(KEY_LLAMA_MODEL, null)
        set(value) = prefs.edit().putString(KEY_LLAMA_MODEL, value).apply()

    var whisperModel: String?
        get() = prefs.getString(KEY_WHISPER_MODEL, null)
        set(value) = prefs.edit().putString(KEY_WHISPER_MODEL, value).apply()

    /** Whisper language code, or "" to detect it per file. */
    var whisperLanguage: String
        get() = prefs.getString(KEY_WHISPER_LANGUAGE, "") ?: ""
        set(value) = prefs.edit().putString(KEY_WHISPER_LANGUAGE, value).apply()

    fun languageOrDefault(): AppLanguage {
        if (languageChosen) return language
        val picked = AppLanguage.forDevice(Locale.getDefault().toString())
        language = picked
        languageChosen = true
        return picked
    }

    companion object {
        const val WEB_ENABLED_DEFAULT = false

        private const val KEY_LANGUAGE = "language"
        private const val KEY_LANGUAGE_CHOSEN = "language_chosen"
        private const val KEY_AI_ENABLED = "ai_enabled"
        private const val KEY_WEB_ENABLED = "web_enabled"
        private const val KEY_FAST_MODE = "fast_mode"
        private const val KEY_TIDY_CHARGING = "tidy_while_charging"
        private const val KEY_LLAMA_MODEL = "llama_model"
        private const val KEY_WHISPER_MODEL = "whisper_model"
        private const val KEY_WHISPER_LANGUAGE = "whisper_language"
    }
}
