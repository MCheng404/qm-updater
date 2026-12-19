package com.qm.updater.util

import android.content.Context
import androidx.core.content.ContextCompat
import java.util.concurrent.ConcurrentHashMap

/**
 * 后台下载/安装前台服务的轻量封装。
 *
 * 只负责把「开始 / 结束」转成对 [InstallForegroundService] 的 Intent；
 * 真正的 `startForeground` / `stopForeground` 在服务内部完成，避免在 ViewModel / 桥接层
 * 直接持有 Context 与通知 API。`attach` 在 `Application.onCreate` 调用一次。
 *
 * **进度不再发 Intent**：改写 [InstallProgressBus]，由服务自己订阅。
 * 旧实现每个进度帧都调一次 `startForegroundService()`，应用退到后台后这条调用会被系统拒绝，
 * 服务被回收后再被进度 Intent 拉起时 `startForeground()` 抛异常 → 进程闪退。
 *
 * 并发安全：内部用 `applicationContext` 引用，重复 start/stop 幂等；无上下文时静默跳过，
 * 不影响主流程（前台交互式安装本就不需要 FGS）。
 *
 * 对 STOP 做了去重：只有本进程确实 start 过的 id 才发送停止指令，避免暂停态取消或重复
 * 收尾时用 `startForegroundService()` 拉起一个只收到 STOP 的空服务（旧版正是在这里崩溃）。
 */
object InstallForegroundController {

	@Volatile
	private var context: Context? = null

	private val runningIds = ConcurrentHashMap.newKeySet<Int>()

	fun attach(ctx: Context) {
		context = ctx.applicationContext
	}

	fun start(id: Int, appName: String) {
		runningIds.add(id)
		send {
			action = InstallForegroundService.ACTION_START
			putExtra(InstallForegroundService.EXTRA_ID, id)
			putExtra(InstallForegroundService.EXTRA_NAME, appName)
		}
	}

	/**
	 * 刷新进度：只写进程内总线，不发 Intent。
	 * 服务没起来时什么都不会发生，绝不会因为「发个进度」触发前台服务相关的崩溃。
	 */
	fun update(id: Int, written: Long, total: Long) {
		if (!runningIds.contains(id)) return
		InstallProgressBus.update(id, written, total)
	}

	fun stop(id: Int) {
		InstallProgressBus.clear(id)
		if (!runningIds.remove(id)) return
		send {
			action = InstallForegroundService.ACTION_STOP
			putExtra(InstallForegroundService.EXTRA_ID, id)
		}
	}

	private inline fun send(block: android.content.Intent.() -> Unit) {
		val ctx = context ?: return
		runCatching {
			val intent = android.content.Intent(ctx, InstallForegroundService::class.java).apply(block)
			ContextCompat.startForegroundService(ctx, intent)
		}
	}
}
