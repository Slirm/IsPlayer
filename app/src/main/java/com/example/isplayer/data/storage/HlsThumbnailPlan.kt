package com.example.isplayer.data.storage

import java.io.IOException
import java.io.InputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal data class HlsThumbnailPosition(val segmentIndex: Int, val offsetUs: Long)

internal object HlsThumbnailPlan {
    fun position(durationsUs: List<Long>): HlsThumbnailPosition {
        if (durationsUs.isEmpty() || durationsUs.any { it < 0 }) throw IOException("清单没有有效的视频分片")
        val total = durationsUs.fold(0L, Math::addExact)
        if (total <= 0) throw IOException("清单没有有效的视频时长")
        var remaining = total / 2
        durationsUs.forEachIndexed { index, duration ->
            if (remaining < duration) return HlsThumbnailPosition(index, remaining)
            remaining -= duration
        }
        throw IOException("无法定位视频中点")
    }

    fun decrypt(input: InputStream, key: ByteArray, iv: String): InputStream {
        if (key.size != 16) throw IOException("AES-128 密钥必须是 16 字节")
        val hex = if (iv.startsWith("0x", ignoreCase = true)) iv.substring(2) else iv
        if (!hex.matches(Regex("[0-9a-fA-F]{1,32}"))) throw IOException("AES-128 初始化向量无效")
        val padded = hex.padStart(32, '0')
        val vector = ByteArray(16) { padded.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(vector))
        return CipherInputStream(input, cipher)
    }
}
