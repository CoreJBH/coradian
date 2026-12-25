package com.corejbh.coradian.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The one loaded model, and the rule about who may free it.
 *
 * A turn uses the native context from its first token count to its last token.
 * Freeing the context during that time is a use after free, which ends the
 * process. So a turn owns the slot ([turn]) and [release] only asks: when
 * nothing is running the model goes at once, and otherwise the turn is told to
 * stop and the model goes the moment it has.
 *
 * [cancel] and [free] are the two native calls, passed in so that the order of
 * things can be tested without the native library.
 */
internal class ModelSlot(
    private val cancel: (Long) -> Unit,
    private val free: (Long) -> Unit
) {

    private val lock = Mutex()

    /** Guards [current] and [path], so a cancel never reaches a freed handle. */
    private val handleLock = Any()
    private var current: Long = 0L
    private var path: String? = null

    @Volatile
    private var releaseAsked = false

    /** How often a stop was asked for; a turn that was waiting then has been stopped too. */
    @Volatile
    private var stops = 0

    /** True from [interrupt] or [release] until the next turn that was asked for later. */
    @Volatile
    var interrupted = false
        private set

    /** The loaded handle, or 0 when there is none or it is on its way out. */
    val handle: Long
        get() = synchronized(handleLock) { if (releaseAsked) 0L else current }

    val loadedPath: String?
        get() = synchronized(handleLock) { if (releaseAsked) null else path }

    /** Runs one turn, alone, and frees the model after it when that was asked for. */
    suspend fun <T> turn(block: suspend () -> T): T {
        val asked = stops
        return try {
            lock.withLock {
                // Stopped while it waited for the turn before it, like one that is running.
                interrupted = stops != asked
                // Asked for before this turn began: the old model goes first.
                if (releaseAsked) offMain { freeIfAsked() }
                block()
            }
        } finally {
            if (releaseAsked) offMain { settle() }
        }
    }

    /** Runs [block] on the loaded handle, or not at all while a turn is running. */
    fun whenIdle(block: (Long) -> Unit) {
        if (!lock.tryLock()) return
        try {
            freeIfAsked()
            val active = handle
            if (active != 0L) block(active)
        } finally {
            lock.unlock()
        }
        settle()
    }

    /** Called inside [turn] once a model is in memory. */
    fun fill(handle: Long, path: String) {
        val old = synchronized(handleLock) {
            val before = current
            current = handle
            this.path = path
            before
        }
        if (old != 0L && old != handle) free(old)
    }

    /** Stops the running turn, if there is one. */
    fun interrupt() {
        interrupted = true
        synchronized(handleLock) {
            stops++
            if (current != 0L) cancel(current)
        }
    }

    /** Frees the model now, or as soon as the turn that is using it has stopped. */
    fun release() {
        releaseAsked = true
        interrupt()
        settle()
    }

    /**
     * Frees what was asked for, unless someone holds the slot. That holder then
     * calls this itself after letting go, so a request is never lost between the
     * two.
     */
    private fun settle() {
        if (!releaseAsked || !lock.tryLock()) return
        try {
            freeIfAsked()
        } finally {
            lock.unlock()
        }
    }

    /** A turn may run on the main thread, and handing back a gigabyte takes a moment. */
    private suspend fun offMain(block: () -> Unit) =
        withContext(NonCancellable + Dispatchers.IO) { block() }

    private fun freeIfAsked() {
        if (!releaseAsked) return
        val old = synchronized(handleLock) {
            val handle = current
            current = 0L
            path = null
            releaseAsked = false
            handle
        }
        if (old != 0L) free(old)
    }
}
