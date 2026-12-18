package com.qm.updater.adb

import android.util.Log
import org.conscrypt.Conscrypt
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket

/**
 * ADB 无线调试「配对码配对」客户端。
 *
 * 与系统/Shizuku 完全同构的握手流程（TLS 1.3 + SPAKE2 + AES-128-GCM）：
 *  1. 直接对 `_adb-tls-pairing._tcp` 的端口建立 TLS 1.3 连接（客户端证书用 [AdbKey] 的自签证书）；
 *  2. 从 TLS 连接导出 64 字节 keying material，与 6 位配对码 ASCII 拼接作为 SPAKE2 密码；
 *  3. 交换 SPAKE2 消息（帧头：version=1 + type + 4 字节大端 payload 长度）；
 *  4. 用 SPAKE2 输出经 HKDF-SHA256 派生 AES-128-GCM 密钥，加解密交换 8192 字节 PeerInfo：
 *     客户端发送自己的 adb 公钥（type=0），服务端返回设备 GUID（type=1）。
 *
 * 全程不依赖 Shizuku / 原生库，纯 Kotlin + JCA + Conscrypt。
 */
object AdbPairing {

    private const val TAG = "AdbPairing"
    private const val HEADER_SIZE = 6
    private const val MAX_PAYLOAD = 8192 * 2
    private const val EXPORTED_KEY_LABEL = "adb-label\u0000"
    private const val EXPORTED_KEY_SIZE = 64
    private const val PEER_INFO_SIZE = 8192
    private const val TYPE_SPAKE2_MSG = 0
    private const val TYPE_PEER_INFO = 1
    private const val PEER_TYPE_DEVICE_GUID = 1

    data class Result(val success: Boolean, val deviceGuid: String = "", val error: String = "")

    /** 发起配对；阻塞调用，需在 IO 线程执行。 */
    fun pair(host: String, port: Int, pairingCode: String, key: AdbKey, timeoutMs: Int = 10_000): Result {
        var socket: Socket? = null
        var sslSocket: SSLSocket? = null
        try {
            socket = Socket()
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            sslSocket = key.sslContext.socketFactory.createSocket(socket, host, port, true) as SSLSocket
            sslSocket.soTimeout = timeoutMs
            sslSocket.startHandshake()

            val keyMaterial = Conscrypt.exportKeyingMaterial(sslSocket, EXPORTED_KEY_LABEL, null, EXPORTED_KEY_SIZE)
                ?: return Result(false, error = "exportKeyingMaterial failed")
            val codeBytes = pairingCode.toByteArray(Charsets.UTF_8)
            val password = ByteArray(codeBytes.size + keyMaterial.size)
            codeBytes.copyInto(password, 0)
            keyMaterial.copyInto(password, codeBytes.size)

            val spake = Spake2(password, client = true)
            val input = DataInputStream(sslSocket.inputStream)
            val output = DataOutputStream(sslSocket.outputStream)

            // 1) 交换 SPAKE2 消息
            writeFrame(output, TYPE_SPAKE2_MSG, spake.message)
            val theirMsg = readFrame(input, TYPE_SPAKE2_MSG)
                ?: return Result(false, error = "设备返回了非法的 SPAKE2 消息")
            val sessionKey = try {
                spake.process(theirMsg)
            } catch (e: Exception) {
                return Result(false, error = "SPAKE2 握手失败：${e.message}")
            }

            // 2) 派生 AES-128-GCM 密钥并交换 PeerInfo
            val aesKey = hkdfSha256(
                ikm = sessionKey,
                salt = ByteArray(32),
                info = "adb pairing_auth aes-128-gcm key".toByteArray(Charsets.US_ASCII),
                length = 16
            )
            val cipher = PairingCipher(aesKey)

            val peerInfo = ByteArray(PEER_INFO_SIZE)
            peerInfo[0] = 0 // ADB_RSA_PUB_KEY
            val publicKeyBytes = key.adbPublicKeyString.toByteArray(Charsets.UTF_8)
            publicKeyBytes.copyInto(peerInfo, 1, 0, minOf(publicKeyBytes.size, PEER_INFO_SIZE - 1))

            writeFrame(output, TYPE_PEER_INFO, cipher.encrypt(peerInfo))
            val encryptedReply = readFrame(input, TYPE_PEER_INFO)
                ?: return Result(false, error = "设备返回了非法的配对信息")

            val decrypted = try {
                cipher.decrypt(encryptedReply)
            } catch (e: Exception) {
                // GCM 校验失败几乎总是配对码不对
                return Result(false, error = "配对码错误或配对已超时")
            }
            if (decrypted.size != PEER_INFO_SIZE) {
                return Result(false, error = "PeerInfo 长度异常 (${decrypted.size})")
            }
            val guid = if (decrypted[0].toInt() == PEER_TYPE_DEVICE_GUID) {
                val raw = decrypted.copyOfRange(1, decrypted.size)
                val end = raw.indexOf(0).let { if (it < 0) raw.size else it }
                String(raw, 0, end, Charsets.UTF_8)
            } else {
                ""
            }
            Log.i(TAG, "配对成功：$host:$port guid=${guid.take(16)}")
            return Result(true, deviceGuid = guid)
        } catch (e: IOException) {
            Log.w(TAG, "配对连接失败：$host:$port", e)
            return Result(false, error = e.message ?: e.javaClass.simpleName)
        } catch (t: Throwable) {
            Log.e(TAG, "配对异常", t)
            return Result(false, error = t.message ?: t.javaClass.simpleName)
        } finally {
            runCatching { sslSocket?.close() }
            runCatching { socket?.close() }
        }
    }

    private fun writeFrame(output: DataOutputStream, type: Int, payload: ByteArray) {
        val header = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.BIG_ENDIAN)
        header.put(1) // version
        header.put(type.toByte())
        header.putInt(payload.size)
        output.write(header.array())
        output.write(payload)
        output.flush()
    }

    private fun readFrame(input: DataInputStream, expectedType: Int): ByteArray? {
        val header = ByteArray(HEADER_SIZE)
        input.readFully(header)
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        val version = buffer.get().toInt() and 0xFF
        val type = buffer.get().toInt() and 0xFF
        val length = buffer.int
        if (version != 1 || type != expectedType || length <= 0 || length > MAX_PAYLOAD) {
            Log.w(TAG, "非法配对帧 version=$version type=$type length=$length")
            return null
        }
        val payload = ByteArray(length)
        input.readFully(payload)
        return payload
    }

    /** HKDF-SHA256（RFC 5869），单段输出足够这里的 16 字节需求。 */
    internal fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = mac.doFinal(ikm)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val output = ByteArray(length)
        var previous = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.reset()
            mac.update(previous)
            mac.update(info)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            val take = minOf(previous.size, length - offset)
            previous.copyInto(output, offset, 0, take)
            offset += take
            counter++
        }
        return output
    }

    /** AES-128-GCM，nonce = 8 字节小端序号 + 4 字节 0；收发各自独立计数（与 AOSP Aes128Gcm 一致）。 */
    internal class PairingCipher(key: ByteArray) {
        private val keySpec = SecretKeySpec(key, "AES")
        private var encryptSequence = 0L
        private var decryptSequence = 0L

        fun encrypt(plain: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(128, nonce(encryptSequence)))
            encryptSequence++
            return cipher.doFinal(plain)
        }

        fun decrypt(data: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(128, nonce(decryptSequence)))
            decryptSequence++
            return cipher.doFinal(data)
        }

        private fun nonce(sequence: Long): ByteArray {
            val nonce = ByteArray(12)
            val buffer = ByteBuffer.wrap(nonce).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putLong(sequence)
            return nonce
        }
    }
}