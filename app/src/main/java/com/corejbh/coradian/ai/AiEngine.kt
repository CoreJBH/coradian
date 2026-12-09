package com.corejbh.coradian.ai

import android.content.Context
import com.corejbh.coradian.data.AppLanguage
import com.corejbh.coradian.data.NoteHit
import com.corejbh.coradian.data.SettingsStore
import com.corejbh.coradian.data.VaultRepository
import com.corejbh.coradian.data.VaultSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the UI is told while an answer is being produced. */
sealed interface AiEvent {
    /** The model is being read off disk and put into memory. */
    data object LoadingModel : AiEvent

    /** Visible text arrived. */
    data class Token(val text: String) : AiEvent

    /**
     * The model went into (or came out of) its reasoning block. No text is
     * shown for that part of the turn; the screen draws the turning mark
     * instead, so the user sees the phone thinking rather than a wall of
     * reasoning.
     */
    data class Thinking(val active: Boolean) : AiEvent

    data class ToolStarted(val tool: String) : AiEvent

    data class ToolFinished(val tool: String, val ok: Boolean, val notePath: String? = null) : AiEvent

    data class NoteChanged(val path: String) : AiEvent

    data class Done(val text: String, val elapsedMillis: Long, val tools: List<String>) : AiEvent

    data class Failed(val reason: Reason, val detail: String? = null) : AiEvent

    data object Unloaded : AiEvent

    enum class Reason {
        ENGINE_MISSING,
        MODEL_MISSING,
        MODEL_EMPTY,
        MODEL_NOT_GGUF,

        /** The file is a GGUF, but this engine has no reader for its architecture. */
        ARCH_UNSUPPORTED,
        OUT_OF_MEMORY,
        MODEL_LOAD_FAILED,
        CONTEXT_FULL,
        GENERATION_FAILED
    }
}

/** One turn of a conversation, as the model sees it. */
data class AiMessage(val role: String, val content: String)

/**
 * The on-device agent.
 *
 * Ownership is deliberately narrow. The model handle lives here and nowhere
 * else: [load] is called the first time a question needs it, [unload] frees it,
 * and between those moments the app holds no model memory at all. A generation
 * runs on the io dispatcher, one at a time ([generationLock]), and every tool
 * call goes through [AgentTools], so the only effects an answer can have are
 * the five tools' effects on the vault.
 *
 * The loop mirrors what a hosted agent does, with a phone-sized budget: format
 * the conversation with the model's own chat template, stream a turn, and if
 * the turn ends in a tool tag, run the tool and continue — at most
 * [MAX_TOOL_ROUNDS] times before answering with whatever is there.
 */
class AiEngine(
    private val context: Context,
    private val vault: VaultRepository,
    private val settings: SettingsStore,
    private val models: ModelStore
) {

    private val loadLock = Mutex()
    private val generationLock = Mutex()
    private var handle: Long = 0L
    private var loadedPath: String? = null

    /** The architecture the last inspected model file declares, when it had one. */
    @Volatile
    private var inspectedArch: String? = null

    @Volatile
    private var cancelled = false

    fun isLoaded(): Boolean = handle != 0L

    fun loadedModelName(): String? = loadedPath?.let { File(it).name }

    /** Frees the model immediately. Calls are safe while idle. */
    fun unload() {
        cancelled = true
        if (handle != 0L) {
            LlamaBridge.free(handle)
            handle = 0L
            loadedPath = null
        }
    }

    fun cancel() {
        cancelled = true
        if (handle != 0L) LlamaBridge.cancel(handle)
    }

    /**
     * Moves the loaded engine to the thread count [fast] asks for.
     *
     * The count is set when a context starts, so the choice is pushed into the
     * context that is already in memory instead of reloading a gigabyte of
     * weights to change one number. A turn in flight owns the context and
     * applies its own mode at its next round, so this stands aside rather than
     * waiting behind it.
     */
    suspend fun applyFastMode(fast: Boolean) {
        if (!generationLock.tryLock()) return
        try {
            val active = handle
            if (active != 0L) {
                LlamaBridge.setThreads(
                    active,
                    threadsFor(Runtime.getRuntime().availableProcessors(), fast)
                )
            }
        } finally {
            generationLock.unlock()
        }
    }

    /**
     * Loads the active model if it is not loaded yet.
     *
     * @param fast whether this load starts on `Fast` mode's thread ceiling; a
     *   loaded context can be moved to the other count with [applyFastMode].
     * @return null on success, or the reason it could not be loaded.
     */
    suspend fun load(fast: Boolean = false): AiEvent.Reason? = loadLock.withLock {
        if (handle != 0L) return null
        if (!LlamaBridge.available()) return AiEvent.Reason.ENGINE_MISSING
        val file = models.file(settings.llamaModel) ?: models.firstModel()
            ?: return AiEvent.Reason.MODEL_MISSING

        // Read the header before committing a gigabyte to memory: a saved web
        // page and a truncated file are told apart here, and the architecture
        // is named when the engine is the thing that is too old.
        val probe = withContext(Dispatchers.IO) { LlamaBridge.inspect(file.absolutePath) }
        when (probe) {
            LlamaBridge.FILE_MISSING -> return AiEvent.Reason.MODEL_MISSING
            LlamaBridge.FILE_EMPTY -> return AiEvent.Reason.MODEL_EMPTY
            LlamaBridge.NOT_GGUF -> return AiEvent.Reason.MODEL_NOT_GGUF
        }
        inspectedArch = probe.takeIf { it.isNotBlank() }

        val threads = threadsFor(Runtime.getRuntime().availableProcessors(), fast)
        val newHandle = withContext(Dispatchers.IO) {
            LlamaBridge.load(file.absolutePath, CONTEXT_SIZE, threads, 512)
        }
        if (newHandle == 0L) {
            val reason = LlamaBridge.lastError()
            return when {
                reason.contains("unknown model architecture", true) ||
                    reason.contains("unsupported model architecture", true) ->
                    AiEvent.Reason.ARCH_UNSUPPORTED
                reason.contains("allocate", true) || reason.contains("out of memory", true) ||
                    reason.contains("outofdevicememory", true) ||
                    reason.contains("outofhostmemory", true) ->
                    AiEvent.Reason.OUT_OF_MEMORY
                else -> AiEvent.Reason.MODEL_LOAD_FAILED
            }
        }
        handle = newHandle
        loadedPath = file.absolutePath
        if (settings.llamaModel != file.name) settings.llamaModel = file.name
        cancelled = false
        null
    }

    /**
     * The engine's own message for the failure [load] just reported, for the
     * cases where it is the only thing that knows what went wrong.
     */
    fun lastLoadDetail(): String? = LlamaBridge.lastError().takeIf { it.isNotBlank() }

    /** What to show beside a load failure: an architecture name, or the engine's words. */
    fun detailFor(reason: AiEvent.Reason): String? = when (reason) {
        AiEvent.Reason.ARCH_UNSUPPORTED -> inspectedArch ?: lastLoadDetail()
        AiEvent.Reason.MODEL_LOAD_FAILED, AiEvent.Reason.OUT_OF_MEMORY -> lastLoadDetail()
        else -> null
    }

    /**
     * Answers [history] (the last message being the user's) by streaming events.
     *
     * @param history alternating user/assistant messages, already trimmed by the
     *   caller to what it wants to show; this method trims further to fit the
     *   context and never mutates the list.
     */
    suspend fun answer(
        history: List<AiMessage>,
        language: AppLanguage,
        webEnabled: Boolean,
        fast: Boolean = false,
        onEvent: (AiEvent) -> Unit
    ) = generationLock.withLock {
        cancelled = false
        // Say "loading the model" only when there is a model to load: after the
        // first question the wait is prefill, and the chat line says thinking.
        if (!isLoaded()) onEvent(AiEvent.LoadingModel)
        val loadFailure = load(fast)
        if (loadFailure != null) {
            onEvent(AiEvent.Failed(loadFailure, detailFor(loadFailure)))
            return@withLock
        }

        var activeHandle = handle
        if (activeHandle == 0L) {
            onEvent(AiEvent.Failed(AiEvent.Reason.GENERATION_FAILED))
            return@withLock
        }

        // The mode is also the thread count: a turn that switched on `Fast`
        // mid-chat gets the boost now, and one that switched it off loses it.
        LlamaBridge.setThreads(
            activeHandle,
            threadsFor(Runtime.getRuntime().availableProcessors(), fast)
        )

        // Fast also takes the network out of the turn: the web tool is the only
        // thing that waits on a lookup, so it is refused at the tool and named
        // as unavailable in the prompt instead of being offered and timing out.
        val webAllowed = webAllowed(webEnabled, fast)
        val tools = AgentTools(vault, webEnabled = { webAllowed })
        val turns = history.filter { it.role == "user" || it.role == "assistant" }
        // Read the vault before the model writes anything. A 2B model on a phone
        // does not reliably decide to call search_notes, and when it does not it
        // answers from nowhere; the search that fills this turn's context is the
        // same one the tool would run, so the note is already in front of it.
        val question = turns.lastOrNull { it.role == "user" }?.content.orEmpty()
        // Both the snapshot and the ranked search walk every note on disk and
        // score it; on a phone with a few hundred notes that is tens of
        // milliseconds on the main thread, exactly while the answer is being
        // asked for. They are pure reads, so they run on the default pool.
        val (snapshot, hits) = withContext(Dispatchers.Default) {
            val snapshot = vault.snapshot()
            snapshot to if (question.isBlank()) emptyList()
            else vault.rankedSearch(question, snapshot.notes, limit = 12)
        }
        val conversation = buildConversation(
            handle = activeHandle,
            language = language,
            snapshot = snapshot,
            webEnabled = webAllowed,
            fast = fast,
            turns = turns,
            hits = hits
        ).toMutableList()

        val usedTools = ArrayList<String>()
        val startedAt = System.currentTimeMillis()
        val answerBudget = tokenBudget(fast)
        var final = ""
        // A reasoning model is told to start its answer, not a thought: the
        // prompt closes the block before the first token (see [ThinkingMode]).
        val reasoningModel = ThinkingMode.reasons(inspectedArch, loadedPath?.let { File(it).name })

        withContext(Dispatchers.IO) {
            repeat(MAX_TOOL_ROUNDS + 1) { round ->
                if (cancelled) return@withContext
                val fitted = fitConversation(activeHandle, conversation, reservedTokens = answerBudget)
                val prompt = ThinkingMode.prepare(
                    LlamaBridge.formatChat(
                        activeHandle,
                        fitted.map { it.role to it.content },
                        addAssistant = true
                    ),
                    reasoningModel
                )
                if (prompt.isBlank()) {
                    onEvent(AiEvent.Failed(AiEvent.Reason.GENERATION_FAILED))
                    return@withContext
                }

                val gate = TagStreamFilter()
                // A thinking template may already have opened the reasoning
                // block in the prompt; the answer then starts mid-block.
                val startInsideThink = prompt.trimEnd().endsWith(ThinkFilter.OPEN)
                val think = ThinkFilter(startInsideThink)
                val raw = StringBuilder()
                val streamed = StringBuilder()
                var thinking = think.thinking
                if (thinking) onEvent(AiEvent.Thinking(true))
                val sink = object : LlamaBridge.TokenSink {
                    override fun onToken(piece: String): Boolean {
                        if (cancelled) return false
                        raw.append(piece)
                        val outsideThink = think.push(piece)
                        if (think.thinking != thinking) {
                            thinking = think.thinking
                            onEvent(AiEvent.Thinking(thinking))
                        }
                        val visible = gate.push(outsideThink)
                        if (visible.isNotEmpty()) {
                            streamed.append(visible)
                            onEvent(AiEvent.Token(visible))
                        }
                        return !gate.complete
                    }
                }

                val result = LlamaBridge.generate(
                    activeHandle, prompt, answerBudget, TEMPERATURE, TOP_P, sink
                )
                val tail = gate.push(think.flush()) + gate.flush()
                if (tail.isNotEmpty()) {
                    streamed.append(tail)
                    onEvent(AiEvent.Token(tail))
                }

                if (cancelled) return@withContext
                when (result) {
                    LlamaBridge.CONTEXT_FULL -> {
                        onEvent(AiEvent.Failed(AiEvent.Reason.CONTEXT_FULL))
                        return@withContext
                    }
                    LlamaBridge.DECODE_FAILED -> {
                        // The engine caught the failure and ended the turn
                        // rather than the process.
                        onEvent(AiEvent.Failed(AiEvent.Reason.GENERATION_FAILED))
                        return@withContext
                    }
                }

                val text = raw.toString()
                // The transcript keeps the reasoning for the model's own
                // context; everything the user sees is the answer outside it.
                val visibleAll = ThinkFilter.strip(text, startInsideThink)
                val call = ToolCallParser.parse(text)
                val visibleText = ToolCallParser.textBeforeTool(visibleAll).trim()

                if (call == null) {
                    final = visibleText
                    val leftoverCall = text.contains(ToolCallParser.OPEN)
                    if (leftoverCall) {
                        // Malformed call: tell the model what was wrong and let
                        // it try once more without it becoming a dead end.
                        if (round < MAX_TOOL_ROUNDS) {
                            conversation += AiMessage("assistant", text)
                            conversation += AiMessage(
                                "user",
                                "That tool call was not valid. Use exactly <tool>{\"name\":\"...\",\"args\":{...}}</tool>, or answer directly."
                            )
                            return@repeat
                        }
                    }
                    return@withContext
                }

                usedTools += call.name
                onEvent(AiEvent.ToolStarted(call.name))
                val toolResult = tools.execute(call)
                onEvent(
                    AiEvent.ToolFinished(
                        call.name,
                        toolResult.ok,
                        toolResult.createdNote ?: toolResult.openedNote
                    )
                )
                (toolResult.createdNote ?: toolResult.openedNote)?.let { onEvent(AiEvent.NoteChanged(it)) }

                if (visibleText.isNotEmpty() && streamed.isBlank()) onEvent(AiEvent.Token(visibleText))
                conversation += AiMessage("assistant", text)
                conversation += AiMessage("tool", toolResult.text)
                final = visibleText
            }
        }

        if (cancelled) {
            onEvent(AiEvent.Done(final, System.currentTimeMillis() - startedAt, usedTools))
            return@withLock
        }
        onEvent(AiEvent.Done(final, System.currentTimeMillis() - startedAt, usedTools))
    }

    /**
     * The system message plus the turns, fitted to the context window.
     *
     * The vault context is the one part that grows with the answer's budget, so
     * it is the part that gives way: sizes from a page of notes down to none are
     * tried with the model's own tokenizer, and the largest that leaves room for
     * the answer and a tool result wins. A 4096-token window with 1024 reserved
     * for the reply cannot hold a page of notes and a chat at once, and in `Fast`
     * mode the same window keeps only 384 for the reply and a lighter page.
     */
    private fun buildConversation(
        handle: Long,
        language: AppLanguage,
        snapshot: VaultSnapshot,
        webEnabled: Boolean,
        fast: Boolean,
        turns: List<AiMessage>,
        hits: List<NoteHit>
    ): List<AiMessage> {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val room = contextLimit(handle, tokenBudget(fast)) - toolReserve(fast)
        var smallest = emptyList<AiMessage>()
        for (budget in contextBudgets(fast)) {
            val system = Prompt.system(
                language = language,
                today = today,
                noteCount = snapshot.notes.size,
                folderCount = snapshot.folders.size,
                webEnabled = webEnabled,
                fast = fast,
                vaultContext = VaultContext.build(hits, snapshot.notes, budget)
            )
            val candidate = fitConversation(
                handle,
                listOf(AiMessage("system", system)) + turns,
                reservedTokens = tokenBudget(fast)
            )
            smallest = candidate
            val tokens = LlamaBridge.countTokens(handle, renderForCounting(handle, candidate))
            if (tokens in 0..room) return candidate
        }
        return smallest
    }

    private fun contextLimit(handle: Long, reservedTokens: Int = MAX_NEW_TOKENS): Int =
        (LlamaBridge.contextSize(handle) - reservedTokens - 16).coerceAtLeast(512)

    /**
     * Drops the oldest turns until the prompt fits, keeping the system message
     * and the newest exchange. A model with a 4k context and a long chat would
     * otherwise fail in the middle of an answer.
     */
    fun fitConversation(handle: Long, conversation: List<AiMessage>, reservedTokens: Int): List<AiMessage> {
        if (conversation.isEmpty()) return conversation
        val limit = contextLimit(handle, reservedTokens)
        var working = conversation
        var prompt = renderForCounting(handle, working)
        var tokens = LlamaBridge.countTokens(handle, prompt)
        var attempts = 0
        while (tokens > limit && working.size > 2 && attempts < 40) {
            val system = working.first()
            val rest = working.drop(1)
            // Drop from the front, but keep the newest two turns.
            val dropCount = if (rest.size > 2) 1 else break
            working = listOf(system) + rest.drop(dropCount)
            prompt = renderForCounting(handle, working)
            tokens = LlamaBridge.countTokens(handle, prompt)
            attempts++
        }
        return working
    }

    private fun renderForCounting(handle: Long, messages: List<AiMessage>): String =
        messages.joinToString("\n") { "${it.role}: ${it.content}" }

    companion object {
        const val CONTEXT_SIZE = 4096

        /**
         * The most CPU threads one turn may use.
         *
         * One core is always left to the UI (the `- 1` above). The ceiling is
         * the heat control: v1.1.7 let a turn take six threads, which pinned
         * every big core, and the phone got hot enough to throttle in the
         * middle of an answer — which makes the turn slower, not faster. Four
         * keeps prefill quick and leaves the throttling to longer sessions
         * instead of every question.
         */
        const val CPU_THREADS_MAX = 4

        /**
         * The `Fast` mode ceiling: every core but one, up to six.
         *
         * Four stays the default because heat, not arithmetic, is what ends a
         * long session on a phone. A user who asks for Fast is choosing that
         * trade for the turns they ask for, and can switch it off again.
         */
        const val FAST_CPU_THREADS_MAX = 6

        /**
         * Room for an answer that uses a tool and then writes the reply in the
         * same turn. At 512 a long answer was cut off mid-sentence, and before
         * thinking was closed it was spent entirely on reasoning.
         */
        const val MAX_NEW_TOKENS = 1024

        /**
         * `Fast` mode's answer ceiling. The prompt asks for one or two
         * sentences; 384 tokens is well past that and still cuts the prefill and
         * decode that a 1024-token answer would have paid for.
         */
        const val FAST_MAX_NEW_TOKENS = 384
        const val MAX_TOOL_ROUNDS = 3
        const val TEMPERATURE = 0.6f
        const val TOP_P = 0.95f

        /**
         * Vault-context sizes tried, largest first: a page of notes, a shorter
         * excerpt, a hint, and finally none. The first that fits wins.
         */
        val CONTEXT_BUDGETS = intArrayOf(
            VaultContext.DEFAULT_BUDGET,
            1600,
            800,
            0
        )

        /**
         * `Fast` mode's vault excerpts, largest first. The local search still
         * runs — it is how the answer stays grounded — but a page of notes is
         * what costs prefill time, so Fast carries two short excerpts and then
         * falls back to names the model can read itself.
         */
        val FAST_CONTEXT_BUDGETS = intArrayOf(1200, 600, 0)

        /**
         * Tokens kept free for the result of a tool call made in this turn: a
         * `read_note` of a long note is added to the same window the answer is
         * being written from.
         */
        const val TOOL_RESULT_RESERVE = 400

        /** `Fast` mode's tool result reserve, half a long note instead of one. */
        const val FAST_TOOL_RESULT_RESERVE = 280

        /** Tokens one answer may take in the mode asked for. */
        fun tokenBudget(fast: Boolean): Int = if (fast) FAST_MAX_NEW_TOKENS else MAX_NEW_TOKENS

        /** Tokens held back for a tool result in the mode asked for. */
        fun toolReserve(fast: Boolean): Int =
            if (fast) FAST_TOOL_RESULT_RESERVE else TOOL_RESULT_RESERVE

        /**
         * Vault-context sizes for the mode asked for. A copy is not handed out:
         * the caller only reads it, and these are constants.
         */
        fun contextBudgets(fast: Boolean): IntArray =
            if (fast) FAST_CONTEXT_BUDGETS else CONTEXT_BUDGETS

        /**
         * Threads one turn may take: one core always stays with the UI, and the
         * ceiling is the mode's.
         */
        fun threadsFor(cores: Int, fast: Boolean): Int =
            (cores - 1).coerceIn(2, if (fast) FAST_CPU_THREADS_MAX else CPU_THREADS_MAX)

        /**
         * Whether this turn may reach the network at all. Fast never does: the
         * `Web` switch is a standing choice, and Fast is a choice about this
         * turn being quick, so a lookup that would wait is not offered.
         */
        fun webAllowed(webEnabled: Boolean, fast: Boolean): Boolean = webEnabled && !fast
    }
}
