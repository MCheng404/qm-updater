package com.qm.updater.util

import android.content.Context
import androidx.core.content.ContextCompat

/**
 * 后台下载/安装前台服务的轻量封装。
 *
 * 只负责把「开始 / 进度 / 结束」转成对 [InstallForegroundService] 的 Intent；
 * 真正的 `startForeground` / `stopForeground` 在服务内部完成，避免在 ViewModel / 桥接层
 * 直接持有 Context 与通知 API。`attach` 在 `Application.onCreate` 调用一次。
 *
 * 并发安全：内部用 `applicationContext` 引用，重复 start/stop 幂等；无上下文时静默跳过，
 * 不影响主流程（前台交互式安装本就不需要 FGS）。
 */
object InstallForegroundController {

    @Volatile
    private var context: Context? = null

    fun attach(ctx: Context) {
        context = ctx.applicationContext
    }

    fun start(id: Int, appName: String) = send {
        action = InstallForegroundService.ACTION_START
        putExtra(InstallForegroundService.EXTRA_ID, id)
        putExtra(InstallForegroundService.EXTRA_NAME, appName)
    }

    fun update(id: Int, written: Long, total: Long) = send {
        action = InstallForegroundService.ACTION_PROGRESS
        putExtra(InstallForegroundService.EXTRA_ID, id)
        putExtra(InstallForegroundService.EXTRA_WRITTEN, written)
        putExtra(InstallForegroundService.EXTRA_TOTAL, total)
    }

    fun stop(id: Int) = send {
        action = InstallForegroundService.ACTION_STOP
        putExtra(InstallForegroundService.EXTRA_ID, id)
    }

    private inline fun send(block: android.content.Intent.() -> Unit) {
        val ctx = context ?: return
        runCatching {
            val intent = android.content.Intent(ctx, InstallForegroundService::class.java).apply(block)
            ContextCompat.startForegroundService(ctx, intent)
        }
    }
}
