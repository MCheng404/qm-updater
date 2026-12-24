package com.qm.updater.util

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Notification
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import com.qm.updater.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Collections

/**
 * 下载 / 安装期间的前台服务（`dataSync` 类型）。
 *
 * 职责：
 *  - 后台（含 MCP 远程触发）下载、安装期间保持进程不被系统回收；
 *  - 持有一条低优先级、不可清除的进度通知，任务结束后及时移除，避免通知泄漏。
 *
 * 并发：内部用 [activeIds] 记录当前在跑的安装项；全部结束后才 `stopForeground` + `stopSelf`，
 * 避免并发安装时一个任务结束就把另一个的前台身份摘掉。
 *
 * === 崩溃兜底（这些都是「别人一点下载就闪退」的真实来源）===
 *  1. **通知渠道必须先存在**：`startForeground()` 用的渠道之前只由 [UpdatesNotification] 在
 *     「发通知时」创建，而它会在通知权限被拒时提前 return —— 全新安装 + 未授通知权限的设备上，
 *     渠道根本不存在，系统直接抛 `RemoteServiceException: Bad notification for startForeground`。
 *     现在服务自己在 `onCreate` 里补建渠道。
 *  2. **`startForeground()` 不允许抛异常**：应用退到后台、服务被回收后又被拉起时，
 *     `startForeground()` 会抛 `ForegroundServiceStartNotAllowedException` /
 *     `MissingForegroundServiceTypeException` / `SecurityException`；在 `onStartCommand` 里
 *     抛异常 = 进程崩溃。现在统一 try/catch，失败就立刻 `stopSelf()` 收尾。
 *  3. **任何 `onStartCommand` 都必须先拿到前台身份**（含系统重启带来的 null Intent、未知 action）：
 *     `startForegroundService()` 拉起的服务若 5 秒内没进前台，系统会抛
 *     `ForegroundServiceDidNotStartInTimeException`。旧实现的 `else -> stopSelf()` 正好踩中。
 *  4. **进度不再用 Intent 投递**：改走进程内 [InstallProgressBus]，避免后台反复
 *     `startForegroundService()` 触发上面 2/3 两条。
 */
class InstallForegroundService : Service() {

	companion object {
		private const val TAG = "InstallForegroundService"

		const val ACTION_START = "com.qm.updater.action.INSTALL_START"
		const val ACTION_PROGRESS = "com.qm.updater.action.INSTALL_PROGRESS"
		const val ACTION_STOP = "com.qm.updater.action.INSTALL_STOP"

		const val EXTRA_ID = "id"
		const val EXTRA_NAME = "name"
		const val EXTRA_WRITTEN = "written"
		const val EXTRA_TOTAL = "total"

		private const val NOTIF_ID = 2001
	}

	private data class TaskState(
		val name: String = "",
		val written: Long = 0L,
		val total: Long = -1L
	)

	/** 并行下载多应用时按 id 跟踪每个任务，汇总成一条聚合进度通知。 */
	private val activeTasks = Collections.synchronizedMap(LinkedHashMap<Int, TaskState>())

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

	@Volatile
	private var foregroundStarted: Boolean = false

	override fun onCreate() {
		super.onCreate()
		// 渠道必须先于第一次 startForeground 存在，否则系统会判定通知非法并杀掉进程。
		ensureNotificationChannel()
		scope.launch {
			InstallProgressBus.flow().collectLatest { progress ->
				if (progress == null) return@collectLatest
				val current = activeTasks[progress.id] ?: return@collectLatest
				activeTasks[progress.id] = current.copy(
					written = progress.written,
					total = progress.total
				)
				notify(buildNotification())
			}
		}
	}

	override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
		// 先拿前台身份，再处理任何 action：startForegroundService() 拉起的服务
		// 必须在 5 秒内进入前台，否则系统抛 ForegroundServiceDidNotStartInTimeException。
		val entered = enterForeground()
		val id = intent?.getIntExtra(EXTRA_ID, 0) ?: 0
		when (intent?.action) {
			ACTION_START -> {
				val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
				activeTasks[id] = TaskState(name = name)
				if (entered) notify(buildNotification())
			}

			ACTION_PROGRESS -> {
				// 兼容旧路径（进度现在走 InstallProgressBus），仍然保证前台身份不丢。
				val current = activeTasks[id] ?: TaskState()
				activeTasks[id] = current.copy(
					written = intent.getLongExtra(EXTRA_WRITTEN, 0L),
					total = intent.getLongExtra(EXTRA_TOTAL, -1L)
				)
				if (entered) notify(buildNotification())
			}

			ACTION_STOP -> {
				activeTasks.remove(id)
				InstallProgressBus.clear(id)
				if (activeTasks.isEmpty()) {
					stopSelfAndRemoveNotification()
				} else if (entered) {
					notify(buildNotification())
				}
			}

			else -> {
				// null / 未知 action（系统重启服务等）：没有可跟踪的任务，直接收尾。
				// 前台身份已经在上面拿过，不会再触发「未按时进入前台」崩溃。
				if (activeTasks.isEmpty()) stopSelfAndRemoveNotification()
			}
		}
		return START_NOT_STICKY
	}

	/** 本服务只由内部拉起做前台保活，不提供绑定接口。 */
	override fun onBind(intent: Intent?): IBinder? = null

	/**
	 * 进入前台。失败（后台启动被拒 / ROM 限制 / 通知非法）时绝不抛异常，
	 * 而是立刻收尾，避免系统按「未按时进入前台」把进程杀掉。
	 */
	private fun enterForeground(): Boolean {
		if (foregroundStarted) return true
		val notification = runCatching { buildNotification() }
			.onFailure { Log.w(TAG, "构建前台通知失败", it) }
			.getOrNull()
		if (notification == null) {
			runCatching { stopSelf() }
			return false
		}
		val ok = runCatching {
			val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
			} else {
				0
			}
			ServiceCompat.startForeground(
				this,
				NOTIF_ID,
				notification,
				foregroundType
			)
		}.onFailure { Log.w(TAG, "startForeground 失败（后台启动被拒或 ROM 限制），本次不再保活", it) }
			.isSuccess
		foregroundStarted = ok
		if (!ok) runCatching { stopSelf() }
		return ok
	}

	/** 幂等补建通知渠道：与 [UpdatesNotification] 用同一个 id，避免重复渠道。 */
	private fun ensureNotificationChannel() {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
		runCatching {
			val manager = getSystemService(NotificationManager::class.java) ?: return
			val channelId = getString(R.string.notification_channel_id)
			if (manager.getNotificationChannel(channelId) == null) {
				manager.createNotificationChannel(
					NotificationChannel(
						channelId,
						getString(R.string.notification_channel_name),
						NotificationManager.IMPORTANCE_DEFAULT
					).apply { description = getString(R.string.notification_channel_description) }
				)
			}
		}.onFailure { Log.w(TAG, "补建通知渠道失败", it) }
	}

	private fun buildNotification(): Notification {
		val channelId = getString(R.string.notification_channel_id)
		val tasks = synchronized(activeTasks) { activeTasks.map { it.key to it.value } }
		val multi = tasks.size > 1
		// 多应用时汇总所有已知总量任务的字节进度，完全未知时走不定进度条
		val known = tasks.map { it.second }.filter { it.total > 0L }
		val sumTotal = known.sumOf { it.total }
		val sumWritten = known.sumOf { it.written.coerceIn(0L, it.total) }
		val pct = if (sumTotal > 0L) {
			((sumWritten * 100) / sumTotal).coerceIn(0L, 100L).toInt()
		} else {
			-1
		}
		val current = tasks.lastOrNull()?.second ?: TaskState()
		val text = when {
			multi -> getString(R.string.notification_multi_progress, tasks.size, current.name)
			pct >= 0 -> getString(R.string.notification_progress_pct, current.name, pct)
			else -> getString(R.string.notification_progress_unknown, current.name)
		}
		val title = getString(R.string.notification_update_title)
		val builder = NotificationCompat.Builder(this, channelId)
			.setSmallIcon(R.drawable.ic_install)
			.setContentTitle(title)
			.setContentText(text)
			.setPriority(NotificationCompat.PRIORITY_LOW)
			.setOnlyAlertOnce(true)
			.setOngoing(true)
			.apply {
				if (sumTotal > 0L) setProgress(100, pct, false) else setProgress(0, 0, true)
			}
		// HyperOS：附加焦点通知 / 超级岛载荷；普通系统或异常时保持标准进度通知。
		HyperNotificationHelper.attachProgress(
			context = this,
			builder = builder,
			title = title,
			content = text,
			appName = current.name,
			percent = if (sumTotal > 0L) pct else null
		)
		return builder.build()
	}

	private fun notify(notification: Notification) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
			checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
		) return
		runCatching { NotificationManagerCompat.from(this).notify(NOTIF_ID, notification) }
			.onFailure { Log.w(TAG, "更新前台通知失败", it) }
	}

	private fun stopSelfAndRemoveNotification() {
		runCatching {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
				stopForeground(STOP_FOREGROUND_REMOVE)
			} else {
				@Suppress("DEPRECATION")
				stopForeground(true)
			}
		}.onFailure { Log.w(TAG, "stopForeground 失败", it) }
		foregroundStarted = false
		runCatching { stopSelf() }
	}

	override fun onDestroy() {
		scope.cancel()
		activeTasks.clear()
		foregroundStarted = false
		super.onDestroy()
	}

	/**
	 * Android 15+ 的 dataSync 前台服务有 6 小时上限；超时回调里主动收尾，
	 * 避免系统按 ANR 处理。实际下载/安装不会持续这么久，这里只是生命周期兜底。
	 */
	override fun onTimeout(startId: Int) {
		stopSelfAndRemoveNotification()
	}

	override fun onTimeout(startId: Int, fgsType: Int) {
		stopSelfAndRemoveNotification()
	}
}
