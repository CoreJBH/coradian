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

    var webEnabled: Boolean
        get() = prefs.getBoolean(KEY_WEB_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_WEB_ENABLED, value).apply()

    /**
     * Whether the engine may put the model's weights on the phone's GPU.
     *
     * On by default: the Vulkan backend is compiled in, and when the device has
     * no Vulkan GPU — or the offload fails — the engine falls back to the CPU
     * by itself. The choice is remembered because a GPU that computes a
     * quantised model badly is still a GPU the user may want to keep off.
     */
    var gpuEnabled: Boolean
        get() = prefs.getBoolean(KEY_GPU_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_GPU_ENABLED, value).apply()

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

    private companion object {
        const val KEY_LANGUAGE = "language"
        const val KEY_LANGUAGE_CHOSEN = "language_chosen"
        const val KEY_AI_ENABLED = "ai_enabled"
        const val KEY_WEB_ENABLED = "web_enabled"
        const val KEY_GPU_ENABLED = "gpu_enabled"
        const val KEY_LLAMA_MODEL = "llama_model"
        const val KEY_WHISPER_MODEL = "whisper_model"
        const val KEY_WHISPER_LANGUAGE = "whisper_language"
    }
}
