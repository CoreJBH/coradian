package com.corejbh.coradian.ai

import java.io.File

/**
 * What this phone's processor can do, and how much of it an answer may use.
 *
 * Until v1.1.13 the engine was one build for every arm64 phone since Android 8, and so
 * it used none of the matrix instructions newer phones have. Every multiplication was
 * done the long way, which is slow and, worse on a phone, warm. The engine is now built
 * three times and the right one is chosen here, while the app runs: a phone that lacks
 * an instruction never gets a library that contains it.
 *
 * Everything is a pure function of two system files, so the choice for a given phone is
 * covered by unit tests and not only by owning the phone.
 */
object CpuProfile {

    /** The builds of the engine, best first. The last one runs everywhere. */
    enum class Engine(val library: String, val label: String, val needs: Set<String>) {
        I8MM("coradian_llama_i8mm", "i8mm", setOf("asimddp", "i8mm", "fphp", "asimdhp")),
        DOTPROD("coradian_llama_dotprod", "dotprod", setOf("asimddp")),
        BASE("coradian_llama", "base", emptySet())
    }

    /** Threads for reading the prompt and for writing the answer. */
    data class ThreadPlan(val read: Int, val write: Int)

    /**
     * The instruction names every core has, from `/proc/cpuinfo`.
     *
     * A phone mixes core types and a thread may be moved between them, so a feature
     * counts only when each `Features` line names it.
     */
    fun features(cpuinfo: String): Set<String> =
        cpuinfo.lineSequence()
            .filter { it.substringBefore(':').trim().equals("Features", ignoreCase = true) }
            .map { line -> line.substringAfter(':').trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toSet() }
            .reduceOrNull { all, core -> all intersect core }
            .orEmpty()

    /** The engines this processor can run, best first; [Engine.BASE] is always there. */
    fun engines(features: Set<String>): List<Engine> =
        Engine.entries.filter { features.containsAll(it.needs) }

    /**
     * The cores worth using, by number, from each core's top frequency.
     *
     * The threads of a step finish together, so one of them on a slow core makes the
     * others wait at full clock. Cores below [SLOW_CORE_SHARE] of the fastest one are
     * left to the rest of the phone. With no readable frequencies the answer is empty,
     * which means "do not choose".
     */
    fun fastCores(maxFrequencies: List<Long>): List<Int> {
        val top = maxFrequencies.maxOrNull() ?: return emptyList()
        if (top <= 0L || maxFrequencies.any { it <= 0L }) return emptyList()
        val fast = maxFrequencies.indices.filter { maxFrequencies[it] >= top * SLOW_CORE_SHARE }
        return if (fast.size >= MIN_THREADS) fast else emptyList()
    }

    /** [cores] as the bit mask the engine takes; 0 leaves the placing to the system. */
    fun mask(cores: List<Int>): Long =
        cores.filter { it in 0..62 }.fold(0L) { mask, core -> mask or (1L shl core) }

    /**
     * How many threads a turn may use.
     *
     * Reading a prompt is arithmetic and gains from each fast core, and since the rules
     * and the chat are kept it is short: a cool phone reads with all of them. Writing
     * waits for memory most of the time: the fourth core adds heat and hardly any words. One core always
     * stays with the screen. When Android reports that the phone is getting hot
     * ([thermalStatus], 0 none to 6 shutdown), both numbers go down before the system
     * takes the clock away itself.
     */
    fun threads(cores: Int, fastCores: Int, thermalStatus: Int = THERMAL_NONE): ThreadPlan {
        val usable = minOf(cores - 1, if (fastCores > 0) fastCores else cores - 1)
        val (read, write) = when {
            thermalStatus >= THERMAL_SEVERE -> 2 to 2
            thermalStatus >= THERMAL_MODERATE -> 3 to 2
            thermalStatus >= THERMAL_LIGHT -> READ_THREADS_WARM to WRITE_THREADS_MAX
            else -> READ_THREADS_MAX to WRITE_THREADS_MAX
        }
        return ThreadPlan(
            read = usable.coerceIn(MIN_THREADS, read),
            write = usable.coerceIn(MIN_THREADS, write)
        )
    }

    /**
     * Whether the weights may be laid out again for the matrix instructions.
     *
     * The copy is what makes them fast, but it is memory the system cannot take back
     * the way it can drop a mapped file. Without clear room for it the file is used as
     * it is: slower, and still faster than the old build.
     */
    fun mayRepack(availableBytes: Long, modelBytes: Long): Boolean =
        modelBytes > 0L && availableBytes >= modelBytes + modelBytes / 4 + REPACK_HEADROOM_BYTES

    // ------------------------------------------------------------ this phone

    val engines: List<Engine> by lazy { engines(features(read("/proc/cpuinfo"))) }

    val fastCores: List<Int> by lazy {
        val count = Runtime.getRuntime().availableProcessors()
        fastCores((0 until count).map { core ->
            read("/sys/devices/system/cpu/cpu$core/cpufreq/cpuinfo_max_freq").trim().toLongOrNull() ?: 0L
        })
    }

    fun threadsNow(thermalStatus: Int): ThreadPlan =
        threads(Runtime.getRuntime().availableProcessors(), fastCores.size, thermalStatus)

    private fun read(path: String): String = try {
        File(path).readText()
    } catch (_: Exception) {
        ""
    }

    const val MIN_THREADS = 2
    const val READ_THREADS_MAX = 6
    const val READ_THREADS_WARM = 4
    const val WRITE_THREADS_MAX = 3
    const val SLOW_CORE_SHARE = 0.7

    const val THERMAL_NONE = 0
    const val THERMAL_LIGHT = 1
    const val THERMAL_MODERATE = 2
    const val THERMAL_SEVERE = 3

    private const val REPACK_HEADROOM_BYTES = 512L * 1024 * 1024
}
