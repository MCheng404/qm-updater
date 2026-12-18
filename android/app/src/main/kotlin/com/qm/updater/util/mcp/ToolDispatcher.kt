package com.qm.updater.util.mcp

import com.google.gson.JsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

/**
 * MCP 工具调用的调度器：并发闸门 + 可取消的协程执行。
 *
 * 为什么单独抽出来：
 *  - 原实现直接在 HTTP 线程池线程里 `runBlocking { withTimeout { runTool(...) } }`，
 *    服务停止 / 关闭时正在跑的工具（一次扫描最长 120s）无法被主动取消，会一直占住线程直到超时。
 *  - 现在每个工具跑在独立的可取消 [Job] 上，[cancelAll] 能在服务停止时统一中断在途调用，
 *    取消会沿协程上下文传播到工具的 suspend 流程。
 *
 * 纯调度、不依赖 Android 框架，便于在 JVM 单测里用假 runner 验证闸门与取消行为。
 *
 * @param maxConcurrent 同时执行的耗时工具数上限；超出立即抛忙错，不排队
 * @param timeoutMs 单个工具执行超时（毫秒）
 * @param runner 真正执行工具的 suspend 函数，由 McpServer 注入
 */
internal class ToolDispatcher(
    private val maxConcurrent: Int,
    private val timeoutMs: Long,
    private val runner: suspend (name: String, args: JsonObject) -> String
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(maxConcurrent)
    private val active = ConcurrentHashMap<Job, Job>()

    /**
     * 执行一次工具调用，阻塞直到工具返回或失败。
     *
     * 闸门许可在 `finally` 归还，确保工具抛异常时不会把闸门永久占住；
     * 在途 Job 在结束后从注册表移除。
     */
    fun dispatch(name: String, args: JsonObject): String {
        if (!gate.tryAcquire()) {
            throw IllegalStateException(
                "服务器正忙（最多并发 $maxConcurrent 个耗时操作），请稍后重试"
            )
        }

        val deferred = CompletableDeferred<String>()
        val job = scope.launch {
            try {
                withTimeout(timeoutMs) {
                    deferred.complete(runner(name, args))
                }
            } catch (t: Throwable) {
                if (!deferred.isCompleted) deferred.completeExceptionally(t)
            }
        }
        // 兜底：若作用域已取消导致协程体从未执行，invokeOnCompletion 会立刻触发，
        // 防止 runBlocking 永久等待而占住 HTTP 线程与并发闸门。
        job.invokeOnCompletion { cause ->
            if (!deferred.isCompleted) {
                deferred.completeExceptionally(
                    cause ?: CancellationException("MCP 工具调度器已停止")
                )
            }
        }
        active[job] = job

        return try {
            runBlocking { deferred.await() }
        } finally {
            active.remove(job)
            gate.release()
        }
    }

    /** 取消所有在途工具（服务停止时调用）。 */
    fun cancelAll() {
        active.values.forEach { it.cancel(CancellationException("MCP 服务停止")) }
    }

    /** 释放调度器协程作用域（应用退出时调用）。 */
    fun shutdown() {
        scope.cancel()
    }
}
