package com.corejbh.coradian.ai

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.corejbh.coradian.BuildConfig
import com.corejbh.coradian.data.AppLanguage
import com.corejbh.coradian.data.Note
import com.corejbh.coradian.data.NoteHit
import com.corejbh.coradian.data.NoteSearch
import com.corejbh.coradian.data.SettingsStore
import com.corejbh.coradian.data.VaultRepository
import com.corejbh.coradian.data.VaultSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/** What the UI is told while an answer is being produced. */
sealed interface AiEvent {
    /** The model is being read off disk and put into memory. */
    data object LoadingModel : AiEvent

    /** The model is there, and reads the question. */
    data object Reading : AiEvent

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

    data class Done(
        val text: String,
        val elapsedMillis: Long,
        val tools: List<String>,
        val cost: AnswerCost? = null,
        val timing: AnswerTiming? = null
    ) : AiEvent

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
 * else: [load] is called by a question, or ahead of it by [prepare], and [unload]
 * frees it. A generation
 * runs on the io dispatcher, one at a time ([ModelSlot.turn]), and every tool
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

    private val slot = ModelSlot(cancel = LlamaBridge::cancel, free = LlamaBridge::free)

    /** The architecture the last inspected model file declares, when it had one. */
    @Volatile
    private var inspectedArch: String? = null

    /** True while [prepare] has the model, so that only it is stopped by [stopPreparing]. */
    @Volatile
    private var preparing = false

    /** How long the last load took, until an answer has said so, and who asked for it. */
    private var loadMillis: Long? = null
    private var loadedAhead = false

    private val mark = PreloadMark(File(context.noBackupFilesDir, PRELOAD_MARK))

    fun isLoaded(): Boolean = slot.handle != 0L

    fun loadedModelName(): String? = slot.loadedPath?.let { File(it).name }

    /**
     * Frees the model, now when it is idle. A running turn is stopped and the
     * model goes when that turn has let go of it, so this never waits.
     */
    fun unload() = slot.release()

    fun cancel() = slot.interrupt()

    /** How hot Android says the phone is: 0 for not at all, 3 and up for severe. */
    private fun thermalStatus(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return CpuProfile.THERMAL_NONE
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return power?.currentThermalStatus ?: CpuProfile.THERMAL_NONE
    }

    private fun memory(): ActivityManager.MemoryInfo {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.getMemoryInfo(info)
        return info
    }

    private fun phone(): Preload.Phone {
        val memory = memory()
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return Preload.Phone(
            thermalStatus = thermalStatus(),
            powerSave = power?.isPowerSaveMode == true,
            availableBytes = memory.availMem,
            lowMemory = memory.lowMemory
        )
    }

    private fun activeModel(): File? = models.file(settings.llamaModel) ?: models.firstModel()

    /**
     * Loads the model and reads the rules before there is a question, if the phone can
     * spare it ([Preload]). A question that comes meanwhile waits for the rest of it, which
     * it would have had to do itself.
     *
     * A failure is not reported: the question that needs the model reports it.
     */
    suspend fun prepare(language: AppLanguage, webEnabled: Boolean, fast: Boolean) = slot.turn {
        if (slot.interrupted) return@turn
        if (!withContext(Dispatchers.IO) { mark.begin() }) return@turn
        preparing = true
        try {
            val phone = phone()
            if (!isLoaded()) {
                val size = withContext(Dispatchers.IO) { activeModel()?.length() ?: 0L }
                if (!Preload.allowed(phone, size) || load(ahead = true) != null) return@turn
            }
            if (!slot.interrupted && Preload.mayRead(phone)) readRules(language, webAllowed(webEnabled, fast), fast)
        } finally {
            preparing = false
            mark.end()
        }
    }

    /** Stops a [prepare] that is under way. It never touches an answer. */
    fun stopPreparing() {
        if (preparing) slot.interrupt()
    }

    /** Has the engine read the system message, or put back what it had read of it before. */
    private suspend fun readRules(language: AppLanguage, webAllowed: Boolean, fast: Boolean) {
        val handle = slot.handle
        val model = slot.loadedPath?.let(::File) ?: return
        if (handle == 0L) return
        LlamaBridge.setThreads(handle, CpuProfile.threadsNow(thermalStatus()))
        withContext(Dispatchers.IO) {
            val system = Prompt.system(language, webAllowed, fast, ToolFormat.forModel(inspectedArch))
            val rules = LlamaBridge.formatChat(handle, listOf("system" to system), addAssistant = false)
            // The cache directory: the system may empty it, and then the rules are read again.
            val directory = File(context.cacheDir, STATE_DIRECTORY)
            val build = "${BuildConfig.VERSION_CODE} ${NativeLoader.COARDIAN_ABI} ${NativeLoader.engine} $CONTEXT_SIZE"
            val file = Preload.stateFile(directory, model, rules, build)
            when (LlamaBridge.warm(handle, rules, file)) {
                LlamaBridge.Warmth.READ, LlamaBridge.Warmth.RESTORED -> Preload.tidy(directory, file)
                else -> Unit
            }
        }
    }

    /**
     * Loads the active model if it is not loaded yet. Only a turn calls this.
     *
     * @return null on success, or the reason it could not be loaded.
     */
    private suspend fun load(ahead: Boolean = false): AiEvent.Reason? {
        if (isLoaded()) return null
        if (!LlamaBridge.available()) return AiEvent.Reason.ENGINE_MISSING
        val file = activeModel() ?: return AiEvent.Reason.MODEL_MISSING
        val startedAt = System.nanoTime()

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

        // Not to be cancelled: the engine finishes the load either way, and a coroutine that
        // had gone by then would leave the model in memory with nobody to free it.
        val newHandle = withContext(NonCancellable + Dispatchers.IO) {
            LlamaBridge.load(
                path = file.absolutePath,
                contextSize = CONTEXT_SIZE,
                // The model is loaded with the most threads it may ever use; each turn
                // then asks for what the phone's temperature allows.
                threads = CpuProfile.threadsNow(CpuProfile.THERMAL_NONE),
                cores = CpuProfile.mask(CpuProfile.fastCores),
                repack = CpuProfile.mayRepack(memory().availMem, file.length())
            ).also { if (it != 0L) slot.fill(it, file.absolutePath) }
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
        loadMillis = (System.nanoTime() - startedAt) / 1_000_000
        loadedAhead = ahead
        if (settings.llamaModel != file.name) settings.llamaModel = file.name
        return null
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
    ) {
        val askedAt = System.nanoTime()
        // Say "loading the model" only when there is a model to load: once it is there
        // the wait is reading, and the chat line says thinking. Said before the turn
        // begins, because a load that [prepare] has begun is what it may be waiting for.
        if (!isLoaded()) onEvent(AiEvent.LoadingModel)
        slot.turn { answerNow(askedAt, history, language, webEnabled, fast, onEvent) }
    }

    private suspend fun answerNow(
        askedAt: Long,
        history: List<AiMessage>,
        language: AppLanguage,
        webEnabled: Boolean,
        fast: Boolean,
        onEvent: (AiEvent) -> Unit
    ) {
        // Stopped while it was waiting for the turn.
        if (slot.interrupted) {
            onEvent(AiEvent.Done("", 0L, emptyList()))
            return
        }
        val loadFailure = load()
        if (loadFailure != null) {
            onEvent(AiEvent.Failed(loadFailure, detailFor(loadFailure)))
            return
        }
        val loaded = loadMillis
        loadMillis = null

        // Stopped, or the model turned off, while it was still loading.
        val activeHandle = slot.handle
        if (slot.interrupted || activeHandle == 0L) {
            onEvent(AiEvent.Done("", 0L, emptyList()))
            return
        }
        onEvent(AiEvent.Reading)

        var threads = CpuProfile.threadsNow(thermalStatus())
        LlamaBridge.setThreads(activeHandle, threads)

        // Fast also takes the network out of the turn: the web tool is the only
        // thing that waits on a lookup, so it is refused at the tool and named
        // as unavailable in the prompt instead of being offered and timing out.
        val webAllowed = webAllowed(webEnabled, fast)
        // Mostly there already. After a load it comes from the file in a moment.
        readRules(language, webAllowed, fast)
        val turns = history.filter { it.role == "user" || it.role == "assistant" }
        // Read the vault before the model writes anything. A 2B model on a phone
        // does not reliably decide to call search_notes, and when it does not it
        // answers from nowhere; the search that fills this turn's context is the
        // same one the tool would run, so the note is already in front of it.
        val questions = turns.filter { it.role == "user" }.map { Attachment.split(it.content).question }
        val tools = AgentTools(vault, webEnabled = { webAllowed }, question = questions.lastOrNull().orEmpty())
        // Both the snapshot and the ranked search walk every note on disk and
        // score it; on a phone with a few hundred notes that is tens of
        // milliseconds on the main thread, exactly while the answer is being
        // asked for. They are pure reads, so they run on the default pool.
        val (snapshot, lookup) = withContext(Dispatchers.Default) {
            val snapshot = vault.snapshot()
            snapshot to search(questions, snapshot.notes)
        }
        val sampling = Sampling.forModel(inspectedArch)
        val format = ToolFormat.forModel(inspectedArch)
        val built = buildConversation(
            handle = activeHandle,
            language = language,
            snapshot = snapshot,
            webEnabled = webAllowed,
            fast = fast,
            format = format,
            turns = turns,
            lookup = lookup
        )
        val conversation = built.toMutableList()
        // The question as the model gets it, with the notes in front of it. Everything
        // before it will stand in the next prompt unchanged; it will not, because the
        // notes belong to this question only.
        val asked = built.lastOrNull { it.role == "user" }

        val usedTools = ArrayList<String>()
        var firstWordAt = 0L
        val answerBudget = tokenBudget(fast)
        var final = ""
        var cost: AnswerCost? = null
        // A reasoning model is told to start its answer, not a thought: the
        // prompt closes the block before the first token (see [ThinkingMode]).
        val reasoningModel = ThinkingMode.reasons(inspectedArch, loadedModelName())

        withContext(Dispatchers.IO) {
            repeat(MAX_TOOL_ROUNDS + 1) { round ->
                if (slot.interrupted) return@withContext
                val fitted = fitConversation(activeHandle, conversation, asked, answerBudget)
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

                val gate = TagStreamFilter(format.open, format.close)
                // A thinking template may already have opened the reasoning
                // block in the prompt; the answer then starts mid-block.
                val startInsideThink = prompt.trimEnd().endsWith(ThinkFilter.OPEN)
                val think = ThinkFilter(startInsideThink)
                val raw = StringBuilder()
                val streamed = StringBuilder()
                var pieces = 0
                var thinking = think.thinking
                if (thinking) onEvent(AiEvent.Thinking(true))
                val sink = object : LlamaBridge.TokenSink {
                    override fun onToken(piece: String): Boolean {
                        if (slot.interrupted) return false
                        if (++pieces % THERMAL_CHECK_EVERY == 0) {
                            val allowed = CpuProfile.threadsNow(thermalStatus())
                            if (allowed != threads) {
                                threads = allowed
                                LlamaBridge.setThreads(activeHandle, allowed)
                            }
                        }
                        raw.append(piece)
                        val outsideThink = think.push(piece)
                        if (think.thinking != thinking) {
                            thinking = think.thinking
                            onEvent(AiEvent.Thinking(thinking))
                        }
                        val visible = gate.push(outsideThink)
                        if (visible.isNotEmpty()) {
                            if (firstWordAt == 0L && visible.isNotBlank()) firstWordAt = System.nanoTime()
                            streamed.append(visible)
                            onEvent(AiEvent.Token(visible))
                        }
                        return !gate.complete
                    }
                }

                val result = LlamaBridge.generate(
                    activeHandle, prompt, asked?.let { fitted.indexOf(it) }?.coerceAtLeast(0) ?: 0,
                    answerBudget, sampling, format.grammar(webAllowed), sink
                )
                LlamaBridge.lastCost(activeHandle)?.let { round -> cost = cost?.plus(round) ?: round }
                val tail = gate.push(think.flush()) + gate.flush()
                if (tail.isNotEmpty()) {
                    streamed.append(tail)
                    onEvent(AiEvent.Token(tail))
                }

                if (slot.interrupted) return@withContext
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
                    val leftoverCall = ToolCallParser.opening(text) >= 0
                    if (leftoverCall) {
                        // Malformed call: tell the model what was wrong and let
                        // it try once more without it becoming a dead end.
                        if (round < MAX_TOOL_ROUNDS) {
                            conversation += AiMessage("assistant", ThinkingMode.asWritten(text, reasoningModel))
                            conversation += AiMessage("user", format.correction)
                            return@repeat
                        }
                    }
                    return@withContext
                }

                // The last round is for the answer. A tool run now would have nobody to read
                // its result, and the user would be shown an empty answer.
                if (round == MAX_TOOL_ROUNDS) {
                    final = visibleText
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
                conversation += AiMessage("assistant", ThinkingMode.asWritten(text, reasoningModel))
                // A long note is cut to the room that is left: the question and the notes
                // already found stay, and so does the space for the answer.
                val room = contextLimit(activeHandle, answerBudget) -
                    LlamaBridge.countTokens(activeHandle, PromptFit.render(conversation)) - TOOL_WRAPPING
                conversation += format.result(
                    PromptFit.shorten(
                        if (round == MAX_TOOL_ROUNDS - 1) toolResult.text + ANSWER_NOW else toolResult.text,
                        room.coerceIn(MIN_TOOL_RESULT, MAX_TOOL_RESULT)
                    ) {
                        LlamaBridge.countTokens(activeHandle, it)
                    }
                )
                final = visibleText
            }
        }

        // The model loads and writes on this phone, so it may be loaded ahead (again).
        if (final.isNotBlank()) mark.end()
        val timing = AnswerTiming(
            loadMillis = loaded,
            loadedAhead = loadedAhead,
            firstWordMillis = firstWordAt.takeIf { it != 0L }?.let { (it - askedAt) / 1_000_000 }
        )
        onEvent(AiEvent.Done(final, (System.nanoTime() - askedAt) / 1_000_000, usedTools, cost, timing))
    }

    /**
     * The system message plus the turns, fitted to the context window.
     *
     * What changes with each question (the notes, the date, the size of the vault) goes
     * into the newest question and not into the system message. The rules and the older
     * turns then read the same every time, and the engine does not read them again.
     *
     * The vault context is the one part that grows with the answer's budget, so
     * it is the part that gives way: sizes from a page of notes down to none are
     * tried with the model's own tokenizer, and the largest that leaves room for
     * the answer and a tool result wins. A long chat with an attached document can
     * fill the window even so, and `Fast` mode starts from a lighter page.
     */
    private fun buildConversation(
        handle: Long,
        language: AppLanguage,
        snapshot: VaultSnapshot,
        webEnabled: Boolean,
        fast: Boolean,
        format: ToolFormat,
        turns: List<AiMessage>,
        lookup: Lookup
    ): List<AiMessage> {
        val now = LocalDateTime.now()
        val today = now.toLocalDate()
        val zone = ZoneId.systemDefault()
        val asked = turns.lastOrNull { it.role == "user" }?.let { Attachment.split(it.content) }
        val time = listOf(Clock.line(now), Clock.calendar(asked?.question.orEmpty(), today)).filter { it.isNotEmpty() }.joinToString("\n")
        val smallTalk = asked != null && asked.document == null && NoteSearch.smallTalk(asked.question)
        val room = contextLimit(handle, tokenBudget(fast)) - toolReserve(fast)
        val system = AiMessage("system", Prompt.system(language, webEnabled, fast, format))
        val newest = turns.indexOfLast { it.role == "user" }
        var smallest = emptyList<AiMessage>()
        for (budget in contextBudgets(fast)) {
            val withNotes = turns.mapIndexed { index, turn ->
                val parts = Attachment.split(turn.content)
                val document = parts.document?.let { text ->
                    PromptFit.shorten(text, if (index == newest) documentTokens(fast) else OLD_DOCUMENT_TOKENS) {
                        LlamaBridge.countTokens(handle, it)
                    }
                }
                if (index != newest) turn.copy(content = Attachment.join(parts.question, document))
                else turn.copy(
                    content = Prompt.question(
                        question = parts.question,
                        now = time,
                        noteCount = snapshot.notes.size,
                        folderCount = snapshot.folders.size,
                        vault = if (smallTalk) VaultContext.SmallTalk
                        else VaultContext.build(lookup.query, lookup.hits, snapshot.notes, budget) {
                            Clock.ago(it.modifiedAt, today, zone)
                        },
                        document = document
                    )
                )
            }
            val candidate = fitConversation(
                handle,
                listOf(system) + withNotes,
                question = withNotes.getOrNull(newest),
                reservedTokens = tokenBudget(fast)
            )
            smallest = candidate
            val tokens = LlamaBridge.countTokens(handle, PromptFit.render(candidate))
            if (tokens in 0..room) return candidate
        }
        return smallest
    }

    /**
     * The notes for the newest of [questions].
     *
     * "그럼 그건 언제야?" names nothing, so a question that goes on from the one before is
     * looked up with that one's words when its own find nothing.
     */
    private fun search(questions: List<String>, notes: List<Note>): Lookup {
        val question = questions.lastOrNull().orEmpty()
        if (question.isBlank()) return Lookup(question, emptyList())
        val own = Lookup(question, vault.rankedSearch(question, notes, limit = SEARCH_LIMIT))
        if (VaultContext.evidence(own.hits).isNotEmpty() || !NoteSearch.goesOn(question)) return own
        val before = questions.dropLast(1).lastOrNull { it.isNotBlank() && !NoteSearch.goesOn(it) } ?: return own
        return Lookup("$before $question", vault.rankedSearch(before, notes, limit = SEARCH_LIMIT))
    }

    /** What the search found, and the words that say which part of a note to show. */
    private class Lookup(val query: String, val hits: List<NoteHit>)

    private fun contextLimit(handle: Long, reservedTokens: Int = MAX_NEW_TOKENS): Int =
        (LlamaBridge.contextSize(handle) - reservedTokens - 16).coerceAtLeast(512)

    /** [conversation] fitted to the window with [reservedTokens] left for the answer. */
    private fun fitConversation(
        handle: Long,
        conversation: List<AiMessage>,
        question: AiMessage?,
        reservedTokens: Int
    ): List<AiMessage> = PromptFit.dropOldest(
        conversation, question, contextLimit(handle, reservedTokens)
    ) { LlamaBridge.countTokens(handle, it) }

    companion object {
        /**
         * The window. For Qwen3.5-2B the second 4096 tokens cost about 48 MB, because only
         * a quarter of its layers keep a cache. They are room for a chat to go on in, not a
         * reason to read more: the budgets below stay what they were.
         */
        const val CONTEXT_SIZE = 8192

        /** Below the cache directory. It holds what was read of the app's own rules, never a note. */
        const val STATE_DIRECTORY = "rules"
        const val PRELOAD_MARK = "loading-ahead"

        /** Hits the search hands over; at most [VaultContext.MAX_NOTES] are shown. */
        const val SEARCH_LIMIT = 12

        /** Tokens of an attached document that are read, for the question it came with. */
        const val DOCUMENT_TOKENS = 3500

        /** The same in `Fast` mode, where a long read is what was asked not to happen. */
        const val FAST_DOCUMENT_TOKENS = 1500

        fun documentTokens(fast: Boolean): Int = if (fast) FAST_DOCUMENT_TOKENS else DOCUMENT_TOKENS

        /** Tokens of it that stay in the chat for the questions after. */
        const val OLD_DOCUMENT_TOKENS = 1200

        /** Written pieces between two looks at the phone's temperature: about a second. */
        const val THERMAL_CHECK_EVERY = 16

        /** A tool result is never cut below this many tokens. */
        const val MIN_TOOL_RESULT = 200

        /** Nor longer than this: a note is read by the phone before it can answer. */
        const val MAX_TOOL_RESULT = 1500

        /** Tokens the chat template puts around a tool result, with some to spare. */
        const val TOOL_WRAPPING = 32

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

        /** Under the last tool result a turn may have. */
        const val ANSWER_NOW = "\n\nAnswer the question now, without calling another function."

        /**
         * Vault-context sizes tried, largest first: a page of notes, a shorter
         * excerpt, a hint, and finally none. The first that fits wins.
         */
        val CONTEXT_BUDGETS = intArrayOf(
            VaultContext.DEFAULT_BUDGET,
            1200,
            600,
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
         * Whether this turn may reach the network at all. Fast never does: the
         * `Web` switch is a standing choice, and Fast is a choice about this
         * turn being quick, so a lookup that would wait is not offered.
         */
        fun webAllowed(webEnabled: Boolean, fast: Boolean): Boolean = webEnabled && !fast
    }
}
