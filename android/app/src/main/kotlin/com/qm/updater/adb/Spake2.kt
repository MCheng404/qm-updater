package com.qm.updater.adb

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * 与 AOSP / BoringSSL 兼容的 SPAKE2（Ed25519 群）实现。
 *
 * adb 的配对协议用的是 BoringSSL `crypto/curve25519/spake25519.cc` 的定制版本，
 * 与 RFC 9382 的标准 SPAKE2 有若干细节差异，必须逐项对齐才能和设备算出同一个密钥：
 *  - 群是 Ed25519（扭曲爱德华兹曲线，基点 B），密码映射为 `scalar = reduce(SHA512(password))`，
 *    并对低 3 位做「加 l / 2l / 4l」修正（BoringSSL 的历史兼容 hack）；
 *  - 两侧各自加掩码：Alice(client) 加 M，Bob(server) 加 N；
 *  - 会话私钥 = `(随机 64 字节 mod l) * 8`；
 *  - 共享点 = `私钥 * (对方消息点 - 密码标量 * 对方掩码点)`；
 *  - 会话密钥 = SHA512(逐字段「8 字节小端长度 + 数据」拼接的 transcript)，字段顺序：
 *    Alice 视角 my_name, their_name, my_msg, their_msg, dh, password_hash；
 *    Bob   视角 their_name, my_name, their_msg, my_msg, dh, password_hash；
 *  - 身份名含结尾 NUL：`"adb pair client\0"` / `"adb pair server\0"`（各 16 字节）。
 */
internal object Ed25519 {
    val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    val L: BigInteger = BigInteger.ONE.shiftLeft(252).add(BigInteger("27742317777372353535851937790883648493"))
    private val D: BigInteger = BigInteger.valueOf(-121665)
        .multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)
    private val SQRT_M1: BigInteger = BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)

    /** 扩展坐标 (X, Y, Z, T)，满足 x=X/Z, y=Y/Z, xy=T/Z。 */
    data class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger) {
        val isIdentity: Boolean get() = x.signum() == 0 && y == z
    }

    val IDENTITY = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

    /** 标准基点 B（y = 4/5 的正 x 分支），其编码为 0x586666...66。 */
    val BASE: Point = decode(hex("5866666666666666666666666666666666666666666666666666666666666666"))!!

    fun add(a: Point, b: Point): Point {
        val aa = (a.y - a.x).multiply(b.y - b.x).mod(P)
        val bb = (a.y + a.x).multiply(b.y + b.x).mod(P)
        val cc = D.multiply(BigInteger.valueOf(2)).multiply(a.t).multiply(b.t).mod(P)
        val dd = a.z.multiply(b.z).multiply(BigInteger.valueOf(2)).mod(P)
        val e = bb.subtract(aa).mod(P)
        val f = dd.subtract(cc).mod(P)
        val g = dd.add(cc).mod(P)
        val h = bb.add(aa).mod(P)
        return Point(
            x = e.multiply(f).mod(P),
            y = g.multiply(h).mod(P),
            z = f.multiply(g).mod(P),
            t = e.multiply(h).mod(P)
        )
    }

    fun neg(a: Point): Point = Point(P.subtract(a.x).mod(P), a.y, a.z, P.subtract(a.t).mod(P))

    fun sub(a: Point, b: Point): Point = add(a, neg(b))

    /** 标量乘法（非负标量，二进制 double-and-add）。 */
    fun mul(point: Point, scalar: BigInteger): Point {
        var k = scalar
        var base = point
        var result = IDENTITY
        while (k.signum() > 0) {
            if (k.testBit(0)) result = add(result, base)
            base = add(base, base)
            k = k.shiftRight(1)
        }
        return result
    }

    /** 按 RFC 8032 规则把 32 字节编码解码为曲线上的点；非法编码返回 null。 */
    fun decode(bytes: ByteArray): Point? {
        if (bytes.size != 32) return null
        val copy = bytes.copyOf()
        val signBit = (copy[31].toInt() shr 7) and 1
        copy[31] = (copy[31].toInt() and 0x7F).toByte()
        val y = leToBigInt(copy)
        if (y >= P) return null
        val y2 = y.multiply(y).mod(P)
        val numerator = y2.subtract(BigInteger.ONE).mod(P)
        val denominator = D.multiply(y2).add(BigInteger.ONE).mod(P)
        if (denominator.signum() == 0) return null
        val x2 = numerator.multiply(denominator.modInverse(P)).mod(P)
        var x = x2.modPow(P.add(BigInteger.valueOf(3)).shiftRight(3), P)
        if (x.multiply(x).mod(P) != x2) {
            x = x.multiply(SQRT_M1).mod(P)
        }
        if (x.multiply(x).mod(P) != x2) return null
        if (x.signum() == 0 && signBit == 1) return null
        if ((if (x.testBit(0)) 1 else 0) != signBit) x = P.subtract(x)
        return Point(x, y, BigInteger.ONE, x.multiply(y).mod(P))
    }

    /** 压缩编码：32 字节小端 y，最高位存放 x 的最低位。 */
    fun encode(point: Point): ByteArray {
        val zInv = point.z.modInverse(P)
        val x = point.x.multiply(zInv).mod(P)
        val y = point.y.multiply(zInv).mod(P)
        val out = bigIntToLe(y, 32)
        if (x.testBit(0)) {
            out[31] = (out[31].toInt() or 0x80).toByte()
        }
        return out
    }

    fun isOnCurve(point: Point): Boolean {
        val zInv = point.z.modInverse(P)
        val x = point.x.multiply(zInv).mod(P)
        val y = point.y.multiply(zInv).mod(P)
        val left = y.multiply(y).subtract(x.multiply(x)).mod(P)
        val right = BigInteger.ONE.add(D.multiply(x.multiply(x).mod(P)).multiply(y.multiply(y).mod(P))).mod(P)
        return left == right
    }

    fun leToBigInt(bytes: ByteArray): BigInteger = BigInteger(1, bytes.reversedArray())

    fun bigIntToLe(value: BigInteger, size: Int): ByteArray {
        val be = value.toByteArray()
        val out = ByteArray(size)
        val len = minOf(be.size, size)
        for (i in 0 until len) out[i] = be[be.size - 1 - i]
        return out
    }

    fun hex(text: String): ByteArray = Der.hexToBytes(text)
}

/**
 * SPAKE2 单侧状态机（client = Alice，server = Bob；server 角色仅用于单元测试自洽性校验）。
 */
class Spake2(password: ByteArray, val client: Boolean = true) {

    private val privateKey: BigInteger
    private val passwordScalar: BigInteger
    private val passwordHash: ByteArray

    /** 本侧要发给对方的 32 字节 SPAKE2 消息。 */
    val message: ByteArray

    init {
        val seed = ByteArray(64).also { SecureRandom().nextBytes(it) }
        privateKey = Ed25519.leToBigInt(seed).mod(Ed25519.L).shiftLeft(3)
        passwordHash = MessageDigest.getInstance("SHA-512").digest(password)
        var scalar = Ed25519.leToBigInt(passwordHash).mod(Ed25519.L)
        // BoringSSL 兼容修正：低 3 位补齐为 0（通过加 l / 2l / 4l 实现，不改变群元素语义）
        if (scalar.testBit(0)) scalar = scalar.add(Ed25519.L)
        if (scalar.testBit(1)) scalar = scalar.add(Ed25519.L.shiftLeft(1))
        if (scalar.testBit(2)) scalar = scalar.add(Ed25519.L.shiftLeft(2))
        passwordScalar = scalar
        val p = Ed25519.mul(Ed25519.BASE, privateKey)
        val mask = Ed25519.mul(if (client) M_POINT else N_POINT, passwordScalar)
        message = Ed25519.encode(Ed25519.add(p, mask))
    }

    /**
     * 收到对方消息后推导 64 字节会话密钥。消息非法（不在曲线上 / 长度不对）时抛异常。
     */
    fun process(theirMessage: ByteArray): ByteArray {
        require(theirMessage.size == 32) { "SPAKE2 message must be 32 bytes" }
        val qStar = Ed25519.decode(theirMessage) ?: throw IllegalArgumentException("SPAKE2 message is not a valid point")
        val peerMaskPoint = if (client) N_POINT else M_POINT
        val peerMask = Ed25519.mul(peerMaskPoint, passwordScalar)
        val qExt = Ed25519.sub(qStar, peerMask)
        val dh = Ed25519.encode(Ed25519.mul(qExt, privateKey))

        val myName = if (client) CLIENT_NAME else SERVER_NAME
        val theirName = if (client) SERVER_NAME else CLIENT_NAME
        val digest = MessageDigest.getInstance("SHA-512")
        fun field(data: ByteArray) {
            val len = Ed25519.bigIntToLe(BigInteger.valueOf(data.size.toLong()), 8)
            digest.update(len)
            digest.update(data)
        }
        if (client) {
            field(myName); field(theirName); field(message); field(theirMessage)
        } else {
            field(theirName); field(myName); field(theirMessage); field(message)
        }
        field(dh)
        field(passwordHash)
        return digest.digest()
    }

    companion object {
        /** `"adb pair client\0"`，16 字节（包含结尾 NUL，与 AOSP 的 sizeof(kClientName) 对齐）。 */
        private val CLIENT_NAME = "adb pair client".toByteArray(Charsets.US_ASCII) + 0
        private val SERVER_NAME = "adb pair server".toByteArray(Charsets.US_ASCII) + 0

        /** BoringSSL spake25519.cc 中固定点的压缩编码（M 用于 Alice，N 用于 Bob）。 */
        private val M_POINT: Ed25519.Point = Ed25519.decode(
            Ed25519.hex("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e")
        ) ?: error("invalid SPAKE2 M point")
        private val N_POINT: Ed25519.Point = Ed25519.decode(
            Ed25519.hex("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778")
        ) ?: error("invalid SPAKE2 N point")
        val CLIENT_NAME_SIZE: Int = CLIENT_NAME.size
    }
}