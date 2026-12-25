package com.corejbh.coradian.ai

/**
 * How the next word is chosen from what the model proposes.
 *
 * The right numbers belong to the model, not to the app. Qwen publishes them for Qwen3.5
 * without reasoning, and they differ from what the app used in one way that matters: no
 * penalty for repeating a word. That penalty also fell on Korean particles and on a number
 * the answer had to say twice. Against loops, which small models do fall into, Qwen relies
 * on the presence penalty, which counts a word once however often it was used.
 */
data class Sampling(
    val temperature: Float,
    val topP: Float,
    val topK: Int,
    val repeatPenalty: Float,
    val presencePenalty: Float
) {
    companion object {
        /**
         * Qwen3.5 in non-thinking mode, general tasks, as its model card gives them, but for
         * one: the card has a presence penalty of 1.5 and warns that a high one can mix
         * languages. Chinese characters in Korean answers are what this app has fought
         * before, so it is lower here.
         */
        val QWEN35 = Sampling(temperature = 0.7f, topP = 0.8f, topK = 20, repeatPenalty = 1.0f, presencePenalty = 1.0f)

        /** Any other model: what the app has used since v1.1.3. */
        val DEFAULT = Sampling(temperature = 0.6f, topP = 0.95f, topK = 40, repeatPenalty = 1.1f, presencePenalty = 0.0f)

        fun forModel(architecture: String?): Sampling =
            if (architecture?.trim()?.lowercase()?.startsWith("qwen35") == true) QWEN35 else DEFAULT
    }
}
