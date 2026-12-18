package com.qm.updater.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

/**
 * 应用内提示消息总线。
 *
 * 上游基于 material3 的 `SnackbarVisuals`；改用 Miuix 后 UI 层只需要一个字符串，
 * 因此这里退化为最简单的字符串事件流，由 MainScreen 负责用 Miuix 的 Snackbar 呈现。
 *
 * 生命周期：不再为每次调用新建 `CoroutineScope(Dispatchers.IO)`（原实现会创建大量
 * 永不取消的独立作用域）。总线带缓冲，正常情况下直接 `tryEmit` 零协程开销；
 * 仅在极少数缓冲满且无法立即投递时才退回共享的进程级作用域。
 */
class SnackBar {

    private val messages = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /** 进程级兜底作用域：随进程存活，不随调用方销毁而泄漏。 */
    private val fallbackScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun flow(): SharedFlow<String> = messages

    fun snackBar(
        scope: CoroutineScope = fallbackScope,
        message: String
    ) {
        if (messages.tryEmit(message)) return
        scope.launch { messages.emit(message) }
    }
}