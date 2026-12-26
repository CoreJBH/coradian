package com.corejbh.coradian.ai

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Whether the model may be made ready before there is a question.
 *
 * An answer within a second needs it: a load takes two or three. It is left out when the
 * phone is already hot or short of memory. The question then loads the model itself.
 */
object Preload {

    /** What the phone says about itself at that moment. */
    data class Phone(
        val thermalStatus: Int,
        val availableBytes: Long,
        val lowMemory: Boolean
    )

    /** Why the model was not loaded ahead, for the line under the answer. */
    enum class Reason { NO_MODEL, HOT, LOW_MEMORY, FAILED_BEFORE }

    /**
     * What speaks against loading a model of [modelBytes] now, or null.
     *
     * A phone that is only warm is no reason. A question would load the model all the same,
     * and v1.1.15 made everyone wait for it who had just asked two questions in a row.
     */
    fun against(phone: Phone, modelBytes: Long): Reason? = when {
        modelBytes <= 0L -> Reason.NO_MODEL
        !mayRead(phone) -> Reason.HOT
        phone.lowMemory || phone.availableBytes < modelBytes + ModelCatalog.ROOM_BESIDE_MODEL -> Reason.LOW_MEMORY
        else -> null
    }

    /** Reading ahead in a loaded model asks for no memory, only for work. */
    fun mayRead(phone: Phone): Boolean = phone.thermalStatus < CpuProfile.THERMAL_SEVERE

    /**
     * How long the model stays after the app is left. Long enough to look something up
     * elsewhere and come back, and no longer than that with a gigabyte.
     */
    const val KEEP_AFTER_LEAVING_MILLIS = 5L * 60 * 1000

    /** States kept on disk: for two models, the rules alone and with today under them. */
    const val KEPT_STATES = 4

    /**
     * The file the state after [rules] is kept in, or null without a directory for it.
     *
     * Everything the state depends on is in its name. After an update, with another model
     * or in another language the name is another one, and nothing old is ever read.
     */
    fun stateFile(directory: File?, model: File, rules: String, build: String): File? {
        if (directory == null || !(directory.isDirectory || directory.mkdirs())) return null
        val identity = listOf(model.name, model.length(), model.lastModified(), build, rules).joinToString("\u0000")
        val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
        return File(directory, digest.take(16).joinToString("") { "%02x".format(it) } + STATE_SUFFIX)
    }

    /** Marks [used] as the newest and deletes all but the newest [KEPT_STATES]. */
    fun tidy(directory: File?, used: File?, now: Long = System.currentTimeMillis()) {
        used?.takeIf { it.isFile }?.setLastModified(now)
        directory?.listFiles().orEmpty()
            .filter { it.isFile }
            .sortedByDescending { it.lastModified() }
            .drop(KEPT_STATES)
            .forEach { it.delete() }
    }

    private const val STATE_SUFFIX = ".state"
}

/**
 * Remembers on disk that loading ahead has begun and not ended.
 *
 * A model or a phone the engine cannot handle ends the whole app, and with loading at the
 * start of the app that would happen again at every start. So after a load ahead that never
 * ended, the model waits for a question, until an answer has shown that it works.
 */
class PreloadMark(private val file: File) {

    /** @return false when the last one never ended, or nothing can be written down. */
    fun begin(): Boolean = try {
        file.parentFile?.mkdirs()
        file.createNewFile()
    } catch (_: IOException) {
        false
    }

    fun end() {
        file.delete()
    }
}
