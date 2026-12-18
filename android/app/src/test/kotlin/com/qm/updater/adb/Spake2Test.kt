package com.qm.updater.adb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class Spake2Test {

    @Test
    fun `base point decode and encode round trip`() {
        val base = Ed25519.BASE
        assertTrue(Ed25519.isOnCurve(base))
        val encoded = Ed25519.encode(base)
        assertEquals(
            "5866666666666666666666666666666666666666666666666666666666666666",
            encoded.joinToString("") { "%02x".format(it) }
        )
        // 2B 应等于 B+B，且仍在曲线上
        val twice = Ed25519.add(base, base)
        assertTrue(Ed25519.isOnCurve(twice))
        assertEquals(Ed25519.encode(twice).joinToString("") { "%02x".format(it) },
            Ed25519.encode(Ed25519.mul(base, BigInteger.valueOf(2))).joinToString("") { "%02x".format(it) })
        // 阶为 L：L*B 应为无穷远点
        assertTrue(Ed25519.mul(base, Ed25519.L).isIdentity)
    }

    @Test
    fun `spake2 constants are valid curve points`() {
        val m = Ed25519.decode(Ed25519.hex("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e"))
        val n = Ed25519.decode(Ed25519.hex("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778"))
        assertNotNull(m)
        assertNotNull(n)
        assertTrue(Ed25519.isOnCurve(m!!))
        assertTrue(Ed25519.isOnCurve(n!!))
        assertFalse(m.isIdentity)
        assertFalse(n.isIdentity)
    }

    @Test
    fun `client and server derive the same key`() {
        val password = "123456".toByteArray() + ByteArray(64) { (it * 7 + 3).toByte() }
        val client = Spake2(password, client = true)
        val server = Spake2(password, client = false)
        assertEquals(32, client.message.size)
        assertEquals(32, server.message.size)
        val clientKey = client.process(server.message)
        val serverKey = server.process(client.message)
        assertEquals(64, clientKey.size)
        assertArrayEquals(clientKey, serverKey)
    }

    @Test
    fun `different password derives different key`() {
        val client = Spake2("111111".toByteArray() + ByteArray(64) { 1 })
        val server = Spake2("222222".toByteArray() + ByteArray(64) { 1 }, client = false)
        val clientKey = client.process(server.message)
        val serverKey = server.process(client.message)
        assertFalse(clientKey.contentEquals(serverKey))
    }

    @Test
    fun `hkdf sha256 matches rfc5869 test case 1`() {
        val ikm = ByteArray(22) { 0x0b }
        val salt = ByteArray(13) { it.toByte() }
        val info = ByteArray(10) { (0xf0 + it).toByte() }
        val okm = AdbPairing.hkdfSha256(ikm, salt, info, 42)
        val expected = "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
        assertEquals(expected, okm.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun `pairing cipher round trip with independent counters`() {
        val key = ByteArray(16) { it.toByte() }
        val aes = AdbPairing.PairingCipher(key)
        val plain = ByteArray(8192) { (it % 251).toByte() }
        val encrypted = aes.encrypt(plain)
        assertEquals(8192 + 16, encrypted.size)
        // 接收端序号独立：新建一个同样的 cipher 解第一帧
        val decoder = AdbPairing.PairingCipher(key)
        assertArrayEquals(plain, decoder.decrypt(encrypted))
    }
}