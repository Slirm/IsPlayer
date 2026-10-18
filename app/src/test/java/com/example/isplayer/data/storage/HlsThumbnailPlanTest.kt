package com.example.isplayer.data.storage

import java.io.ByteArrayInputStream
import java.io.IOException
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class HlsThumbnailPlanTest {
    @Test
    fun selectsMiddleByTimeInsteadOfFileCount() {
        assertEquals(HlsThumbnailPosition(0, 50), HlsThumbnailPlan.position(listOf(90, 5, 5)))
        assertEquals(HlsThumbnailPosition(2, 40), HlsThumbnailPlan.position(listOf(5, 5, 90)))
        assertEquals(HlsThumbnailPosition(82, 2_500_000), HlsThumbnailPlan.position(List(165) { 5_000_000L }))
    }

    @Test
    fun handlesBoundarySingleSegmentAndZeroLengthEntries() {
        assertEquals(HlsThumbnailPosition(1, 0), HlsThumbnailPlan.position(listOf(5, 5)))
        assertEquals(HlsThumbnailPosition(0, 3), HlsThumbnailPlan.position(listOf(7)))
        assertEquals(HlsThumbnailPosition(1, 3), HlsThumbnailPlan.position(listOf(0, 7, 0)))
    }

    @Test
    fun rejectsEmptyOrInvalidDurations() {
        for (durations in listOf(emptyList(), listOf(0L), listOf(-1L, 2L))) {
            try {
                HlsThumbnailPlan.position(durations)
                fail("Expected invalid playlist duration to be rejected")
            } catch (_: IOException) { }
        }
    }

    @Test
    fun decryptsAes128CbcWithExplicitIvAndPadding() {
        val key = hex("2b7e151628aed2a6abf7158809cf4f3c")
        val vector = hex("000102030405060708090a0b0c0d0e0f")
        val plain = hex("6bc1bee22e409f96e93d7e117393172a")
        val encrypted = encrypt(plain, key, vector)
        // The first block is the published NIST SP 800-38A CBC vector.
        assertArrayEquals(hex("7649abac8119b246cee98e9b12e9197d"), encrypted.copyOf(16))
        HlsThumbnailPlan.decrypt(ByteArrayInputStream(encrypted), key, "0x000102030405060708090a0b0c0d0e0f").use {
            assertArrayEquals(plain, it.readBytes())
        }
    }

    @Test
    fun acceptsMediaSequenceDerivedIvAndDifferentSegmentKeys() {
        val plain = ByteArray(188 * 3 + 11) { (it % 251).toByte() }
        val vector = ByteArray(16).also { it[15] = 42 }
        for (key in listOf(ByteArray(16) { it.toByte() }, ByteArray(16) { (255 - it).toByte() })) {
            HlsThumbnailPlan.decrypt(ByteArrayInputStream(encrypt(plain, key, vector)), key, "2a").use {
                assertArrayEquals(plain, it.readBytes())
            }
        }
    }

    @Test
    fun rejectsMalformedIvAndWrongKeyLength() {
        for (iv in listOf("", "-1", "0x", "xyz", "1".repeat(33))) {
            try {
                HlsThumbnailPlan.decrypt(ByteArrayInputStream(byteArrayOf()), ByteArray(16), iv)
                fail("Expected malformed IV to be rejected")
            } catch (_: IOException) { }
        }
        try {
            HlsThumbnailPlan.decrypt(ByteArrayInputStream(byteArrayOf()), ByteArray(15), "1")
            fail("Expected incorrect AES key size to be rejected")
        } catch (_: IOException) { }
    }

    @Test(expected = IOException::class)
    fun rejectsTruncatedEncryptedSegment() {
        val key = ByteArray(16)
        val encrypted = encrypt(ByteArray(32), key, ByteArray(16))
        HlsThumbnailPlan.decrypt(ByteArrayInputStream(encrypted.copyOf(encrypted.size - 1)), key, "0").use {
            it.readBytes()
        }
    }

    private fun encrypt(plain: ByteArray, key: ByteArray, vector: ByteArray): ByteArray =
        Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(vector))
        }.doFinal(plain)

    private fun hex(value: String): ByteArray = value.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
