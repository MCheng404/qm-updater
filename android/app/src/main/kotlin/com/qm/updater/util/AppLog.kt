package com.qm.updater.util

import android.content.Context
import android.os.Build
import com.qm.updater.BuildConfig
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 进程内的轻量业务日志缓冲 + 持久化文件落盘。
 *
 * 为什么需要它：MCP 的 `get_recent_logs` 要能让远端的 Agent 自查「为什么没有更新」，
 * 开发者设置里也要能导出日志排查问题。直接读 logcat 需要 root，而本应用在未授权时
 * 读不到自己的日志，因此这里自己维护一份业务事件日志：
 *
 *  - 内存环形缓冲保留最近 [CAPACITY] 条，界面/MCP 实时读取；
 *  - 同时追加到 `files/logs/qm-updater.log`，应用重启后仍可保留；
 *  - 超过 [MAX_FILE_BYTES] 自动轮转一份 `qm-updater.log.1`，避免无限增长；
 *  - [exportText] 导出时拼接应用/设备元信息，并经 [SensitiveLogFilter] 脱敏。
 *
 * 只记录**业务事件**（扫描结果、安装动作、网络解析、MCP 请求），不记录高频内容。
 */
object AppLog {

    private const val CAPACITY = 1000
    private const val MAX_FILE_BYTES = 1_000_000L
    private const val MAX_EXPORT_LINES = 5_000
    private const val LOG_DIR_NAME = "logs"
    private const val LOG_FILE_NAME = "qm-updater.log"
    private const val OLD_LOG_FILE_NAME = "qm-updater.log.1"

    private val lock = Any()
    private val buffer = ArrayDeque<String>(CAPACITY)

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var oldLogFile: File? = null

    /**
     * 落盘用的单线程执行器：既保证写入顺序，又不阻塞调用线程。
     *
     * 业务日志会在扫描、安装、网络解析等路径上被调用，其中不少发生在主线程；
     * 原实现每次 `appendText` 都要同步「打开-写入-关闭」文件，连续打日志时会造成明显卡顿。
     */
    private val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "qm-log-io").apply { isDaemon = true }
    }

    /** 每次 [clear] 自增，用于丢弃清空之前就已经排队的写入任务。 */
    private val generation = AtomicInteger(0)

    /** 时间格式化器是线程安全的不可变对象，没必要每条日志都新建一个。 */
    private val timeFormatter: DateTimeFormatter by lazy {
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withLocale(Locale.getDefault())
    }

    private fun stamp(): String = LocalDateTime.now().format(timeFormatter)

    /**
     * 在 Application.onCreate 中调用一次，开启持久化日志。
     *
     * 上次会话的日志文件最大 1 MB，同步 `readLines()` 会拖慢冷启动首帧；
     * 这里只同步设置文件路径，历史日志读取放到后台单线程执行器里。
     * 读取任务先于任何 `log()` 的落盘任务提交，完成后再把启动期间新产生的日志接在历史之后。
     */
    fun init(context: Context) {
        val dir = File(context.filesDir, LOG_DIR_NAME)
        logFile = File(dir, LOG_FILE_NAME)
        oldLogFile = File(dir, OLD_LOG_FILE_NAME)
        val gen = generation.get()
        runCatching {
            ioExecutor.execute {
                if (generation.get() != gen) return@execute
                val loaded = runCatching {
                    val file = logFile
                    if (file?.exists() == true) file.readLines() else emptyList()
                }.getOrDefault(emptyList())
                if (loaded.isEmpty()) return@execute
                synchronized(lock) {
                    if (generation.get() != gen) return@synchronized
                    val pending = buffer.toList()
                    buffer.clear()
                    val room = (CAPACITY - pending.size).coerceAtLeast(0)
                    if (room > 0) loaded.takeLast(room).forEach { buffer.addLast(it) }
                    pending.forEach { buffer.addLast(it) }
                    while (buffer.size > CAPACITY) buffer.removeFirst()
                }
            }
        }
    }

    fun log(tag: String, message: String) {
        val normalized = message.replace("\r\n", "\n").replace('\r', '\n').trimEnd()
        val line = "${stamp()} [$tag] $normalized"
        val gen = generation.get()
        synchronized(lock) {
            if (buffer.size >= CAPACITY) buffer.removeFirst()
            buffer.addLast(line)
        }
        runCatching {
            ioExecutor.execute {
                if (generation.get() == gen) appendToFile(line)
            }
        }
    }

    private fun appendToFile(line: String) {
        val file = logFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            if (file.exists() && file.length() >= MAX_FILE_BYTES) {
                val old = oldLogFile ?: File(file.parentFile, OLD_LOG_FILE_NAME)
                if (old.exists()) old.delete()
                file.renameTo(old)
            }
            file.appendText(line + "\n")
        }
    }

    /** 等待已排队的落盘任务完成（导出日志前调用，保证导出的文件内容是最新的）。 */
    fun flush() {
        runCatching { ioExecutor.submit { }.get(500, TimeUnit.MILLISECONDS) }
    }

    /** 取最近 [limit] 条，按时间正序（最旧的在前）。 */
    fun recent(limit: Int): List<String> = synchronized(lock) {
        if (limit <= 0 || limit >= buffer.size) buffer.toList() else buffer.toList().takeLast(limit)
    }

    /** 读取持久化日志（含轮转文件末尾）作为导出数据源；文件不可用时回退内存缓冲。 */
    private fun exportLinesLocked(): List<String> {
        val current = runCatching {
            val file = logFile
            if (file?.exists() == true) file.readLines() else emptyList()
        }.getOrDefault(emptyList())
        val previous = runCatching {
            val old = oldLogFile
            if (old?.exists() == true && current.size < MAX_EXPORT_LINES) {
                old.readLines().takeLast(MAX_EXPORT_LINES - current.size)
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())
        val combined = previous + current
        return when {
            combined.isNotEmpty() -> combined.takeLast(MAX_EXPORT_LINES)
            else -> buffer.toList()
        }
    }

    /**
     * 生成可导出的日志全文：带应用/设备信息的文件头 + 历史日志，并自动做敏感过滤。
     *
     * @param extraSecrets 额外按原值替换的凭据（用户设置中的 GitHub Token、MCP Token、网盘 Cookie 等）。
     */
    fun exportText(extraSecrets: List<String> = emptyList()): String {
        flush()
        val lines = synchronized(lock) { exportLinesLocked() }
        val now = LocalDateTime.now().atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX"))
        val device = listOfNotNull(
            Build.MANUFACTURER?.takeIf { it.isNotBlank() },
            Build.MODEL?.takeIf { it.isNotBlank() }
        ).joinToString(" ").trim().ifBlank { "Unknown" }
        val abis = runCatching { Build.SUPPORTED_ABIS.joinToString("/") }.getOrDefault("")
        val header = buildString {
            appendLine("QM Updater 调试日志")
            appendLine("导出时间: $now")
            appendLine("应用版本: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("设备信息: $device · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})" +
                if (abis.isNotBlank()) " · ABI $abis" else "")
            appendLine("日志行数: ${lines.size}")
            appendLine("敏感信息过滤: 已自动脱敏 Token / Cookie / 签名参数")
            appendLine("----")
        }
        val raw = header + lines.joinToString("\n")
        return SensitiveLogFilter.redact(raw, extraSecrets)
    }

    fun clear() {
        synchronized(lock) { buffer.clear() }
        // 自增代数：清空之前排队的写入任务在执行时会发现代数已变而直接丢弃，
        // 删除动作本身也放到同一个单线程里，保证「先丢弃、再删除」的顺序。
        generation.incrementAndGet()
        runCatching {
            ioExecutor.execute {
                runCatching { logFile?.takeIf { it.exists() }?.delete() }
                runCatching { oldLogFile?.takeIf { it.exists() }?.delete() }
            }
        }
    }
}