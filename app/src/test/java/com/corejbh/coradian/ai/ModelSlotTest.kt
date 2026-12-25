package com.corejbh.coradian.ai

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ModelSlotTest {

    private val calls = java.util.Collections.synchronizedList(ArrayList<String>())
    private val slot = ModelSlot(cancel = { calls += "cancel $it" }, free = { calls += "free $it" })

    @Test
    fun `an idle model is freed at once`() = runBlocking {
        slot.turn { slot.fill(7, "/m/a.gguf") }
        assertEquals("/m/a.gguf", slot.loadedPath)
        slot.release()
        assertEquals(listOf("cancel 7", "free 7"), calls)
        assertEquals(0L, slot.handle)
        assertNull(slot.loadedPath)
    }

    @Test
    fun `a model in use is freed only after its turn has ended`() = runBlocking {
        val running = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val turn = async(Dispatchers.Default) {
            slot.turn {
                slot.fill(7, "/m/a.gguf")
                running.complete(Unit)
                finish.await()
                calls += "turn ends"
            }
        }
        running.await()
        slot.release()
        assertTrue(slot.interrupted)
        // Gone for everyone who asks, and still there for the turn.
        assertEquals(0L, slot.handle)
        assertEquals(listOf("cancel 7"), calls)
        finish.complete(Unit)
        turn.await()
        assertEquals(listOf("cancel 7", "turn ends", "free 7"), calls)
    }

    @Test
    fun `turning the model off while it is still loading frees it as well`() = runBlocking {
        slot.turn {
            slot.release()
            slot.fill(7, "/m/a.gguf")
            assertTrue(slot.interrupted)
            assertEquals(0L, slot.handle)
        }
        assertEquals(listOf("free 7"), calls)
    }

    @Test
    fun `a stop does not free the model and the next turn starts clean`() = runBlocking {
        slot.turn {
            slot.fill(7, "/m/a.gguf")
            slot.interrupt()
        }
        assertEquals(listOf("cancel 7"), calls)
        slot.turn {
            assertFalse(slot.interrupted)
            assertEquals(7L, slot.handle)
        }
    }

    @Test
    fun `a stop reaches the turn that is still waiting, and not the one after`() = runBlocking {
        val running = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val ahead = async(Dispatchers.Default) {
            slot.turn {
                slot.fill(7, "/m/a.gguf")
                running.complete(Unit)
                finish.await()
            }
        }
        running.await()
        val question = async(Dispatchers.Unconfined) { slot.turn { slot.interrupted } }
        slot.interrupt()
        finish.complete(Unit)
        ahead.await()
        assertTrue(question.await())
        assertFalse(slot.turn { slot.interrupted })
    }

    @Test
    fun `filling a slot twice does not leak the first model`() = runBlocking {
        slot.turn {
            slot.fill(7, "/m/a.gguf")
            slot.fill(8, "/m/b.gguf")
        }
        assertEquals(listOf("free 7"), calls)
        assertEquals(8L, slot.handle)
    }

    @Test
    fun `a thread change waits for no one and never touches a running turn`() = runBlocking {
        slot.turn {
            slot.fill(7, "/m/a.gguf")
            slot.whenIdle { calls += "threads $it" }
        }
        assertEquals(emptyList<String>(), calls)
        slot.whenIdle { calls += "threads $it" }
        assertEquals(listOf("threads 7"), calls)
    }

    @Test
    fun `releases from everywhere never free a model under a turn or twice`() = runBlocking {
        val inUse = AtomicBoolean()
        val next = AtomicInteger()
        val freed = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
        val wrong = AtomicInteger()
        lateinit var busy: ModelSlot
        busy = ModelSlot(cancel = { if (it in freed) wrong.incrementAndGet() }, free = {
            if (inUse.get() || !freed.add(it)) wrong.incrementAndGet()
        })
        val turns = (1..4).map {
            async(Dispatchers.Default) {
                repeat(500) {
                    busy.turn {
                        if (busy.handle == 0L) busy.fill(next.incrementAndGet().toLong(), "m")
                        inUse.set(true)
                        if (it % 50 == 0) delay(1)
                        inUse.set(false)
                    }
                }
            }
        }
        val releases = (1..3).map { async(Dispatchers.Default) { repeat(3000) { busy.release(); busy.whenIdle { } } } }
        turns.forEach { it.await() }
        releases.forEach { it.await() }
        busy.release()
        assertEquals(0, wrong.get())
        assertEquals(next.get(), freed.size)
    }
}
