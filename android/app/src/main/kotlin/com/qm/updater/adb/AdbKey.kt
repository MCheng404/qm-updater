package com.qm.updater.adb

import android.content.Context
import android.util.Base64
import android.util.Log
import org.conscrypt.Conscrypt
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.net.Socket
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager

/**
 * 应用自带的 ADB 身份密钥（RSA 2048）。
 *
 * adb 的无线调试认证分两层：
 *  1. **配对阶段**（`_adb-tls-pairing._tcp`）：TLS 1.3 + 自签客户端证书，再用配对码跑 SPAKE2
 *     交换公钥，设备把我们的公钥存进 `/data/misc/adb/adb_keys`；
 *  2. **连接阶段**（`_adb-tls-connect._tcp`）：同一个 TLS 客户端证书向 adbd 证明身份。
 *
 * 所以这里生成的 RSA 密钥同时用于「自签 X.509 证书」与「adb 公钥串」
 * （`base64(RSAPublicKeyStruct) + " user@host"`），与 `adb keygen` 生成的文件同构。
 */
class AdbKey(
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
    /** 标准的 adb 公钥文本：base64(524 字节公钥结构) + " user@host"。 */
    val adbPublicKeyString: String
) {

    /** 缓存 Conscrypt 的 SSLContext；只给 TLS 客户端使用（校验关闭、证书固定为当前密钥）。 */
    val sslContext: SSLContext by lazy { createSslContext() }

    private fun createSslContext(): SSLContext {
        val keyManager = object : X509ExtendedKeyManager() {
            private val keyAlias = "qm-adb-key"
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(keyAlias)
            override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = keyAlias
            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
            override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
            override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(certificate)
            override fun getPrivateKey(alias: String?): PrivateKey = privateKey
        }
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val provider = Conscrypt.newProvider()
        val context = SSLContext.getInstance("TLSv1.3", provider)
        context.init(arrayOf(keyManager), arrayOf<TrustManager>(trustAll), SecureRandom())
        return context
    }

    companion object {
        private const val TAG = "AdbKey"
        private const val KEY_FILE = "adbkey.pk8"
        private const val CERT_FILE = "adbkey.cert"

        @Volatile
        private var cached: AdbKey? = null

        /** 读取（首次使用时生成）应用专属的 ADB 密钥。 */
        fun get(context: Context): AdbKey {
            cached?.let { return it }
            synchronized(this) {
                cached?.let { return it }
                val dir = File(context.filesDir, "adb").apply { mkdirs() }
                val keyFile = File(dir, KEY_FILE)
                val certFile = File(dir, CERT_FILE)
                val loaded = runCatching { load(keyFile, certFile) }.getOrNull()
                val key = loaded ?: generate().also { fresh ->
                    keyFile.writeBytes(fresh.privateKey.encoded)
                    certFile.writeBytes(fresh.certificate.encoded)
                }
                cached = key
                return key
            }
        }

        private fun load(keyFile: File, certFile: File): AdbKey? {
            if (!keyFile.exists() || !certFile.exists()) return null
            val privateKey = KeyFactory.getInstance("RSA")
                .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            val certificate = CertificateFactory.getInstance("X.509")
                .generateCertificate(certFile.inputStream()) as X509Certificate
            return AdbKey(privateKey, certificate, buildAdbPublicKey(privateKey as RSAPrivateKey))
                .also { Log.i(TAG, "已加载本地 ADB 密钥。") }
        }

        private fun generate(): AdbKey {
            val generator = KeyPairGenerator.getInstance("RSA")
            generator.initialize(2048, SecureRandom())
            val pair = generator.generateKeyPair()
            val rsaPublic = pair.public as RSAPublicKey
            val cert = SelfSignedCert.create(pair.private, rsaPublic)
            Log.i(TAG, "已生成新的 ADB 密钥。")
            return AdbKey(pair.private, cert, buildAdbPublicKey(rsaPublic))
        }

        /**
         * 由私钥重新推导公钥（加载已保存密钥时用，不依赖证书解析结果）。
         * RSAPrivateCrtKey 同时带有 modulus / publicExponent。
         */
        private fun buildAdbPublicKey(privateKey: RSAPrivateKey): String {
            val crt = privateKey as java.security.interfaces.RSAPrivateCrtKey
            val n = crt.modulus
            val e = crt.publicExponent
            val buffer = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(64)
            val two32 = BigInteger.ONE.shiftLeft(32)
            val low = n.and(two32.subtract(BigInteger.ONE))
            val n0inv = low.modInverse(two32).negate().mod(two32)
            buffer.putInt(n0inv.toLong().toInt())
            buffer.put(fixedLe(n, 256))
            val r = BigInteger.ONE.shiftLeft(2048)
            buffer.put(fixedLe(r.multiply(r).mod(n), 256))
            buffer.putInt(e.toInt())
            val token = Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
            return "$token qm-updater@android"
        }

        private fun buildAdbPublicKey(key: RSAPublicKey): String {
            val n = key.modulus
            val e = key.publicExponent
            val buffer = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(64)
            val two32 = BigInteger.ONE.shiftLeft(32)
            val low = n.and(two32.subtract(BigInteger.ONE))
            val n0inv = low.modInverse(two32).negate().mod(two32)
            buffer.putInt(n0inv.toLong().toInt())
            buffer.put(fixedLe(n, 256))
            val r = BigInteger.ONE.shiftLeft(2048)
            buffer.put(fixedLe(r.multiply(r).mod(n), 256))
            buffer.putInt(e.toInt())
            val token = Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
            return "$token qm-updater@android"
        }

        /** 大端 BigInteger 转为定长小端字节数组。 */
        private fun fixedLe(value: BigInteger, size: Int): ByteArray {
            val be = value.toByteArray()
            val out = ByteArray(size)
            val len = minOf(be.size, size)
            for (i in 0 until len) out[i] = be[be.size - 1 - i]
            return out
        }
    }
}

/**
 * 最小化的自签 X.509 v3 证书生成器。
 *
 * adbd 只比较证书里的 RSA 公钥（与已配对公钥做 `EVP_PKEY_cmp`），并不校验证书链；
 * 但 TLS 握手要求证书结构合法，所以这里按 BoringSSL `crypto_x509_generator.cpp` 的模板生成：
 * 自签、Subject=Issuer=`C=US, O=Android, CN=Adb`、有效期 10 年、
 * 扩展 basicConstraints(CA:TRUE, critical)、keyUsage(keyCertSign,cRLSign,digitalSignature)、SKI。
 */
internal object SelfSignedCert {

    fun create(privateKey: PrivateKey, publicKey: RSAPublicKey): X509Certificate {
        val pkcs1 = Der.seq(Der.integer(publicKey.modulus), Der.integer(publicKey.publicExponent))
        val spki = Der.seq(
            Der.seq(Der.oid("2A864886F70D010101"), Der.nullValue()),
            Der.bitString(pkcs1)
        )
        val name = Der.seq(
            Der.set(Der.seq(Der.oid("550406"), Der.printableString("US"))),
            Der.set(Der.seq(Der.oid("55040A"), Der.printableString("Android"))),
            Der.set(Der.seq(Der.oid("550403"), Der.printableString("Adb")))
        )
        val notBefore = utcTime(System.currentTimeMillis() - 24 * 3600 * 1000L)
        val notAfter = utcTime(System.currentTimeMillis() + 10L * 365 * 24 * 3600 * 1000L)
        val validity = Der.seq(notBefore, notAfter)
        val algorithm = Der.seq(Der.oid("2A864886F70D01010B"), Der.nullValue())

        val basicConstraints = Der.seq(
            Der.oid("551D13"),
            Der.boolean(true),
            Der.octetString(Der.seq(Der.boolean(true)))
        )
        // keyUsage BIT STRING：digitalSignature(bit0)、keyCertSign(bit5)、cRLSign(bit6)
        // 字节 0x86 = 0b1000_0110：bit0=1(digitalSignature)、bit5=1、bit6=1，最后一位未用 → 7 位
        val keyUsage = Der.seq(
            Der.oid("551D0F"),
            Der.boolean(true),
            Der.octetString(Der.bitString(byteArrayOf(0x86.toByte()), unusedBits = 1))
        )
        val ski = Der.seq(
            Der.oid("551D0E"),
            Der.octetString(Der.octetString(MessageDigest.getInstance("SHA-1").digest(pkcs1)))
        )
        val extensions = Der.explicit(3, Der.seq(basicConstraints, keyUsage, ski))

        val tbs = Der.seq(
            Der.explicit(0, Der.integer(BigInteger.valueOf(2))),
            Der.integer(BigInteger.ONE),
            algorithm,
            name,
            validity,
            name,
            spki,
            extensions
        )
        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(privateKey)
        signer.update(tbs)
        val signature = signer.sign()
        val certDer = Der.seq(tbs, algorithm, Der.bitString(signature))
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(certDer.inputStream()) as X509Certificate
    }

    private fun utcTime(millis: Long): ByteArray {
        val format = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        val text = format.format(Date(millis))
        return Der.primitive(0x17, text.toByteArray(Charsets.US_ASCII))
    }
}

/** 极简 DER 编码器（只覆盖证书需要的类型）。 */
internal object Der {
    fun primitive(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        writeLength(out, content.size)
        out.write(content)
        return out.toByteArray()
    }

    private fun writeLength(out: ByteArrayOutputStream, length: Int) {
        when {
            length < 0x80 -> out.write(length)
            length <= 0xFF -> {
                out.write(0x81); out.write(length)
            }
            length <= 0xFFFF -> {
                out.write(0x82); out.write(length shr 8); out.write(length and 0xFF)
            }
            else -> {
                out.write(0x83); out.write(length shr 16); out.write((length shr 8) and 0xFF); out.write(length and 0xFF)
            }
        }
    }

    fun seq(vararg parts: ByteArray): ByteArray = primitive(0x30, concat(parts))
    private fun concat(parts: Array<out ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }

    fun set(vararg parts: ByteArray): ByteArray = primitive(0x31, concat(parts))
    fun integer(value: BigInteger): ByteArray = primitive(0x02, value.toByteArray())
    fun boolean(value: Boolean): ByteArray = primitive(0x01, byteArrayOf(if (value) 0xFF.toByte() else 0))
    fun nullValue(): ByteArray = primitive(0x05, ByteArray(0))
    fun oid(hex: String): ByteArray = primitive(0x06, hexToBytes(hex))
    fun printableString(text: String): ByteArray = primitive(0x13, text.toByteArray(Charsets.US_ASCII))
    fun octetString(bytes: ByteArray): ByteArray = primitive(0x04, bytes)
    fun bitString(bytes: ByteArray, unusedBits: Int = 0): ByteArray = primitive(0x03, byteArrayOf(unusedBits.toByte()) + bytes)
    fun explicit(tagNumber: Int, content: ByteArray): ByteArray = primitive(0xA0 or tagNumber, content)

    fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { !it.isWhitespace() }
        return ByteArray(clean.length / 2) { i -> clean.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
}