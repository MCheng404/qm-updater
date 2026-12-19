package com.qm.updater.adb

import android.util.Log
import com.qm.updater.util.ExecResult
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLSocket

/**
 * 自研 ADB 传输层：与设备 adbd 的完整二进制协议实现（不依赖 Shizuku / 原生库 / pc 端 adb）。
 *
 * 连接流程：
 *  1. 明文 TCP 连接 `_adb-tls-connect._tcp` 端口，发送 `A_CNXN(version=0x01000001, maxdata, "host::")`；
 *  2. adbd 回复 `A_STLS` 后，在同一 Socket 上升级为 TLS 1.3（客户端证书为 [AdbKey] 自签证书，
 *     配对时设备已记录该证书里的 RSA 公钥）；再发送 `A_STLS(0x01000000)`；
 *  3. 读取 `A_CNXN` banner（`device::...`）后连接就绪；若收到 `A_AUTH` 说明尚未配对/未授权。
 *
 * 服务通道：
 *  - `shell:<command>`：把命令写进 OPEN 目的串，读取 adbd 通过 WRTE 推回的原始输出（不启用 shell_v2，
 *    无需 5 字节帧头）；
 *  - `sync:`：文件推送协议（SEND → DATA → DONE → OKAY/FAIL），用于把 APK 暂存到 `/data/local/tmp`。
 */
class AdbConnection private constructor(
    private val socket: Socket,
    private var input: DataInputStream,
    private var output: DataOutputStream,
    private val initialBanner: String,
    private val initialMaxData: Int
) : Closeable {

    @Volatile
    private var closed = false
    private val lock = Any()
    private var maxData: Int = initialMaxData.coerceIn(4096, MAX_PAYLOAD)
    private val nextLocalId = AtomicInteger(1)
    private var tlsSocket: SSLSocket? = null

    val banner: String get() = initialBanner

    /** 在 shell 中执行一条命令并收集输出（不启用 shell_v2，拿不到真实退出码）。 */
    fun shell(command: String, timeoutMs: Int = DEFAULT_COMMAND_TIMEOUT_MS): ExecResult = synchronized(lock) {
        val localId = nextLocalId.getAndIncrement()
        writeMessage(output, A_OPEN, localId, 0, zeroTerminated("shell:$command"))
        var remoteId = 0
        var okay = false
        while (!okay) {
            val message = readMessage(input, timeoutMs)
            when (message.command) {
                A_OKAY -> {
                    // 只接受属于本通道的 OKAY；连接上可能残留上一条命令迟到的 CLSE/OKAY
                    if (message.arg1 == localId) {
                        remoteId = message.arg0
                        okay = true
                    }
                }
                A_CLSE -> {
                    if (message.arg1 == localId) {
                        return ExecResult(false, 1, "", "channel closed before open")
                    }
                    // 其他（旧）通道的 CLSE：忽略，继续等待本次 OPEN 的响应
                }
                A_WRTE -> {
                    if (message.arg1 == localId) {
                        writeMessage(output, A_OKAY, localId, message.arg0, ByteArray(0))
                    }
                }
                else -> Unit
            }
        }
        val collected = ByteArrayOutputStream()
        while (true) {
            val message = readMessage(input, timeoutMs)
            when (message.command) {
                A_WRTE -> {
                    if (message.arg1 == localId) {
                        message.data?.let { collected.write(it) }
                        writeMessage(output, A_OKAY, localId, message.arg0, ByteArray(0))
                    }
                }
                A_CLSE -> {
                    if (message.arg1 == localId) {
                        // 对端已关闭通道；无需再回 CLSE，否则对端可能再回一条 CLSE 留给下一通道
                        break
                    }
                }
                // 其他通道残留或延迟到达的 OKAY 等一律忽略
                else -> Unit
            }
        }
        val text = collected.toString("UTF-8")
        val trimmed = text.trimStart()
        val failed = text.contains("Failure [") ||
            trimmed.startsWith("error:") ||
            trimmed.startsWith("/system/bin/sh:") && text.contains("not found") ||
            trimmed.contains("Unknown command")
        ExecResult(!failed, if (failed) 1 else 0, text, "")
    }

    /**
     * 把本地文件推送到设备路径（`sync:` 服务）。
     * 返回 null 表示成功，否则返回错误描述。
     */
    fun push(local: File, remotePath: String, mode: String = "0644"): String? = synchronized(lock) {
        val localId = nextLocalId.getAndIncrement()
        writeMessage(output, A_OPEN, localId, 0, zeroTerminated("sync:"))
        var remoteId = 0
        var okay = false
        while (!okay) {
            val message = readMessage(input)
            when (message.command) {
                A_OKAY -> {
                    if (message.arg1 == localId) {
                        remoteId = message.arg0
                        okay = true
                    }
                }
                A_CLSE -> {
                    if (message.arg1 == localId) return "sync channel rejected"
                }
                else -> Unit
            }
        }
        val pending = ByteArrayOutputStream()

        fun ackAndBuffer(message: AdbMessage) {
            message.data?.let { pending.write(it) }
            writeMessage(output, A_OKAY, localId, message.arg0, ByteArray(0))
        }

        fun waitOkay() {
            while (true) {
                val message = readMessage(input)
                when (message.command) {
                    A_OKAY -> if (message.arg1 == localId) return
                    A_WRTE -> if (message.arg1 == localId) ackAndBuffer(message)
                    A_CLSE -> if (message.arg1 == localId) throw IOException("sync channel closed")
                    else -> Unit
                }
            }
        }

        fun sendPacket(data: ByteArray) {
            writeMessage(output, A_WRTE, localId, remoteId, data)
            waitOkay()
        }

        fun ensurePending(count: Int) {
            while (pending.size() < count) {
                val message = readMessage(input)
                when (message.command) {
                    A_WRTE -> if (message.arg1 == localId) ackAndBuffer(message)
                    A_CLSE -> if (message.arg1 == localId) throw IOException("sync channel closed")
                    else -> Unit
                }
            }
        }

        fun readStatus(): String? {
            ensurePending(8)
            val bytes = pending.toByteArray()
            val id = String(bytes, 0, 4, Charsets.US_ASCII)
            val payloadLength = leInt(bytes, 4)
            if (id == "OKAY") {
                pending.reset()
                pending.write(bytes, 8, bytes.size - 8)
                return null
            }
            if (id == "FAIL") {
                if (payloadLength < 0 || payloadLength > 64 * 1024) {
                    pending.reset()
                    return "invalid sync FAIL length $payloadLength"
                }
                ensurePending(8 + payloadLength)
                val all = pending.toByteArray()
                val message = String(all, 8, payloadLength, Charsets.UTF_8)
                pending.reset()
                if (all.size > 8 + payloadLength) pending.write(all, 8 + payloadLength, all.size - 8 - payloadLength)
                return message
            }
            pending.reset()
            return "unexpected sync response: $id"
        }

        try {
            // 1) SEND v1: "SEND" + path_length(LE) + "<path>,<mode>"
            val spec = "$remotePath,$mode".toByteArray(Charsets.UTF_8)
            sendPacket(idBytes(ID_SEND) + leInt(spec.size) + spec)

            // 2) DATA: "DATA" + size(LE) + payload（每包 ≤ 64KB，且不超过对端 maxdata 减帧头）
            val chunkSize = minOf(SYNC_DATA_MAX, maxData - 16).coerceAtLeast(4096)
            val buffer = ByteArray(chunkSize)
            FileInputStream(local).use { stream ->
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    val packet = ByteArray(8 + read)
                    idBytes(ID_DATA).copyInto(packet, 0)
                    leInt(read).copyInto(packet, 4)
                    buffer.copyInto(packet, 8, 0, read)
                    sendPacket(packet)
                }
            }

            // 3) DONE: "DONE" + 0
            sendPacket(idBytes(ID_DONE) + leInt(0))
            val error = readStatus()
            if (error != null) return "push $remotePath failed: $error"

            // 4) QUIT：sync 服务收到即关闭通道，无需等待它的 ACK；迟到包由下一通道按 id 过滤
            runCatching {
                writeMessage(output, A_WRTE, localId, remoteId, idBytes(ID_QUIT) + leInt(0))
            }
            return null
        } catch (e: IOException) {
            return e.message ?: e.javaClass.simpleName
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { tlsSocket?.close() }
        runCatching { input.close() }
        runCatching { output.close() }
        runCatching { socket.close() }
    }

    private data class AdbMessage(
        val command: Int,
        val arg0: Int,
        val arg1: Int,
        val data: ByteArray?
    )

    private fun readMessage(stream: DataInputStream, timeoutMs: Int? = null): AdbMessage {
        if (timeoutMs != null) {
            // TLS 连接后数据实际走 tlsSocket，只改明文 socket 的超时不会生效
            runCatching { socket.soTimeout = timeoutMs }
            runCatching { tlsSocket?.soTimeout = timeoutMs }
        }
        val header = ByteArray(HEADER_SIZE)
        try {
            stream.readFully(header)
        } catch (e: SocketTimeoutException) {
            throw IOException("ADB 读取超时", e)
        } catch (e: EOFException) {
            throw IOException("ADB 连接被设备关闭", e)
        }
        val command = leInt(header, 0)
        val arg0 = leInt(header, 4)
        val arg1 = leInt(header, 8)
        val dataLength = leInt(header, 12)
        // 偏移 16 是 checksum（v0x01000001 起接收端不做校验）
        val magic = leInt(header, 20)
        if (magic != command.inv()) {
            throw IOException("ADB 帧 magic 不匹配")
        }
        if (dataLength < 0 || dataLength > MAX_PAYLOAD * 2) {
            throw IOException("ADB 帧长度非法：$dataLength")
        }
        val data = ByteArray(dataLength)
        if (dataLength > 0) stream.readFully(data)
        return AdbMessage(command, arg0, arg1, data)
    }

    private fun writeMessage(
        stream: DataOutputStream,
        command: Int,
        arg0: Int,
        arg1: Int,
        data: ByteArray
    ) {
        var checksum = 0
        for (b in data) checksum += (b.toInt() and 0xFF)
        stream.write(
            headerBytes(command, arg0, arg1, data.size, checksum)
        )
        if (data.isNotEmpty()) stream.write(data)
        stream.flush()
    }

    private fun zeroTerminated(text: String): ByteArray = text.toByteArray(Charsets.UTF_8) + 0

    companion object {
        private const val TAG = "AdbConnection"
        private const val HEADER_SIZE = 24
        private const val MAX_PAYLOAD = 1024 * 1024
        private const val SYNC_DATA_MAX = 64 * 1024
        private const val DEFAULT_COMMAND_TIMEOUT_MS = 120_000

        const val A_CNXN = 0x4e584e43
        const val A_AUTH = 0x48545541
        const val A_OPEN = 0x4e45504f
        const val A_OKAY = 0x59414b4f
        const val A_CLSE = 0x45534c43
        const val A_WRTE = 0x45545257
        const val A_STLS = 0x534c5453
        const val A_VERSION = 0x01000001
        const val A_STLS_VERSION = 0x01000000

        // sync 协议里的 4 字节 ID 直接是 ASCII，按小端整型写出后字节序即为原文
        private const val ID_SEND = ('S'.code) or ('E'.code shl 8) or ('N'.code shl 16) or ('D'.code shl 24)
        private const val ID_DATA = ('D'.code) or ('A'.code shl 8) or ('T'.code shl 16) or ('A'.code shl 24)
        private const val ID_DONE = ('D'.code) or ('O'.code shl 8) or ('N'.code shl 16) or ('E'.code shl 24)
        private const val ID_QUIT = ('Q'.code) or ('U'.code shl 8) or ('I'.code shl 16) or ('T'.code shl 24)

        class UnauthorizedException(message: String) : IOException(message)

        /**
         * 连接设备 adbd 的 TLS 连接端口。阻塞调用，需在 IO 线程执行。
         *
         * @throws UnauthorizedException 设备不认可当前公钥（未配对或已撤销授权）
         */
        fun connect(host: String, port: Int, key: AdbKey, timeoutMs: Int = 8000): AdbConnection {
            val socket = Socket()
            var tls: SSLSocket? = null
            try {
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                socket.soTimeout = timeoutMs
                val plainIn = DataInputStream(socket.getInputStream())
                val plainOut = DataOutputStream(socket.getOutputStream())

                writeStatic(plainOut, A_CNXN, A_VERSION, MAX_PAYLOAD, "host::".toByteArray(Charsets.UTF_8) + 0)
                var message = readStatic(plainIn)

                var finalIn = plainIn
                var finalOut = plainOut
                if (message.command == A_STLS) {
                    writeStatic(plainOut, A_STLS, A_STLS_VERSION, 0, ByteArray(0))
                    tls = key.sslContext.socketFactory.createSocket(socket, host, port, true) as SSLSocket
                    tls.soTimeout = timeoutMs
                    tls.startHandshake()
                    finalIn = DataInputStream(tls.inputStream)
                    finalOut = DataOutputStream(tls.outputStream)
                    message = readStatic(finalIn)
                }

                if (message.command == A_AUTH) {
                    throw UnauthorizedException("设备未授权此密钥，请重新配对")
                }
                if (message.command != A_CNXN) {
                    throw IOException("意外的 ADB 响应：0x${Integer.toHexString(message.command)}")
                }
                val bannerData = message.data ?: ByteArray(0)
                val end = bannerData.indexOf(0).let { if (it < 0) bannerData.size else it }
                val banner = String(bannerData, 0, end, Charsets.UTF_8)
                val serverMax = if (message.arg1 > 0) message.arg1 else 4096
                Log.i(TAG, "已连接 adbd：$banner")
                // 握手完成：清除握手阶段设置的读取超时，后续每次命令按自己的 timeoutMs 动态设置
                runCatching { socket.soTimeout = 0 }
                runCatching { tls?.soTimeout = 0 }
                return AdbConnection(socket, finalIn, finalOut, banner, serverMax)
                    .also { it.tlsSocket = tls }
            } catch (t: Throwable) {
                // 握手任意阶段失败（连接/读取超时、TLS 握手失败、帧 magic 不匹配、未授权）都必须关闭 socket，
                // 否则每次失败的重连尝试都会泄漏一个文件描述符，多次重试后可能出现 too many open files。
                runCatching { tls?.close() }
                runCatching { socket.close() }
                throw t
            }
        }

        private fun readStatic(stream: DataInputStream): AdbMessage {
            val header = ByteArray(HEADER_SIZE)
            stream.readFully(header)
            val command = leInt(header, 0)
            val arg0 = leInt(header, 4)
            val arg1 = leInt(header, 8)
            val dataLength = leInt(header, 12)
            val magic = leInt(header, 20)
            if (magic != command.inv()) throw IOException("ADB 帧 magic 不匹配")
            if (dataLength < 0 || dataLength > MAX_PAYLOAD) throw IOException("ADB 帧长度非法")
            val data = ByteArray(dataLength)
            if (dataLength > 0) stream.readFully(data)
            return AdbMessage(command, arg0, arg1, data)
        }

        private fun writeStatic(
            stream: DataOutputStream,
            command: Int,
            arg0: Int,
            arg1: Int,
            data: ByteArray
        ) {
            var checksum = 0
            for (b in data) checksum += (b.toInt() and 0xFF)
            stream.write(headerBytes(command, arg0, arg1, data.size, checksum))
            if (data.isNotEmpty()) stream.write(data)
            stream.flush()
        }

        private fun headerBytes(command: Int, arg0: Int, arg1: Int, length: Int, checksum: Int): ByteArray {
            val out = ByteArray(HEADER_SIZE)
            leInt(command).copyInto(out, 0)
            leInt(arg0).copyInto(out, 4)
            leInt(arg1).copyInto(out, 8)
            leInt(length).copyInto(out, 12)
            leInt(checksum).copyInto(out, 16)
            leInt(command.inv()).copyInto(out, 20)
            return out
        }

        internal fun leInt(value: Int): ByteArray = byteArrayOf(
            value.toByte(),
            (value ushr 8).toByte(),
            (value ushr 16).toByte(),
            (value ushr 24).toByte()
        )

        internal fun leInt(bytes: ByteArray, offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 3].toInt() and 0xFF) shl 24)

        private fun idBytes(id: Int): ByteArray = leInt(id)
    }
}