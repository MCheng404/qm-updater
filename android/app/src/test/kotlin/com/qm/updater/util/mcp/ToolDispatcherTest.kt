package com.qm.updater.util.mcp

import com.google.gson.JsonObject
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

/**
 * 覆盖 [ToolDispatcher]：正常返回、闸门满并发快速失败、cancelAll 中断在途调用。
 *
 * 注意：调度器在生产中由阻塞的 HTTP 线程调用，因此这里也用裸线程承载 dispatch，
 * 不在协程 worker 线程里嵌套 runBlocking（避免共享 IO 池被阻塞导致的假死锁）。
 */
class ToolDispatcherTest {

    @Test
    fun `dispatch returns runner result`() {
        val dispatcher = ToolDispatcher(1, 5_000) { _, _ -> "ok" }
        assertEquals("ok", dispatcher.dispatch("x", JsonObject()))
    }

    @Test
    fun `second concurrent dispatch rejected when gate full`() {
        val entered = CountDownLatch(1)
        val released = CountDownLatch(1)
        val dispatcher = ToolDispatcher(1, 5_000) { _, _ ->
            entered.countDown()
            released.await()
            "ok"
        }

        val first = Thread {
            runCatching { dispatcher.dispatch("a", JsonObject()) }
        }.apply { isDaemon = true; start() }
        entered.await()

        assertThrows(IllegalStateException::class.java) {
            dispatcher.dispatch("b", JsonObject())
        }

        released.countDown()
        first.join(2_000)
    }

    @Test
    fun `cancelAll aborts in-flight dispatch`() {
        val entered = CountDownLatch(1)
        val gate = CompletableDeferred<Unit>()
        val dispatcher = ToolDispatcher(1, 5_000) { _, _ ->
            entered.countDown()
            gate.await()
            "ok"
        }

        val outcome = AtomicReference<Result<String>>()
        val thread = Thread {
            outcome.set(runCatching { dispatcher.dispatch("a", JsonObject()) })
        }.apply { isDaemon = true; start() }
        entered.await()

        dispatcher.cancelAll()
        gate.complete(Unit)
        thread.join(2_000)

        assertNotNull(outcome.get())
        assertTrue(outcome.get().isFailure)
    }
}
