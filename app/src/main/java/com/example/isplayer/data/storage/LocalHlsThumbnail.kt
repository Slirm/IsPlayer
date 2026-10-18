package com.example.isplayer.data.storage

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

@OptIn(UnstableApi::class)
internal class LocalHlsThumbnail(private val context: Context) {
    suspend fun writeMiddleSegment(uri: Uri, target: File): Long {
        currentCoroutineContext().ensureActive()
        val playlist = LocalHlsSupport(context).thumbnailPlaylist(uri)
        val position = HlsThumbnailPlan.position(playlist.segments.map { it.durationUs })
        val segment = playlist.segments[position.segmentIndex]
        if (segment.hasGapTag) throw IOException("视频中间的分片不可用")
        target.outputStream().use { output ->
            var remaining = MAX_SEGMENT_BYTES
            segment.initializationSegment?.let { remaining -= append(it, output, remaining) }
            append(segment, output, remaining)
        }
        return position.offsetUs
    }

    private suspend fun append(segment: HlsMediaPlaylist.Segment, output: OutputStream, limit: Long): Long {
        currentCoroutineContext().ensureActive()
        val key = segment.fullSegmentEncryptionKeyUri?.let { readKey(Uri.parse(it)) }
        return stream(Uri.parse(segment.url), segment.byteRangeOffset, segment.byteRangeLength).use { raw ->
            val input = if (key == null) raw else HlsThumbnailPlan.decrypt(
                raw, key, segment.encryptionIV ?: throw IOException("加密分片缺少初始化向量")
            )
            input.use {
                val buffer = ByteArray(32 * 1024)
                var written = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = it.read(buffer)
                    if (count == -1) break
                    written += count
                    if (written > limit) throw IOException("封面分片过大，跳过取帧")
                    output.write(buffer, 0, count)
                }
                written
            }
        }
    }

    private suspend fun readKey(uri: Uri): ByteArray = stream(uri).use { input ->
        val bytes = ByteArray(17)
        var size = 0
        while (size < bytes.size) {
            currentCoroutineContext().ensureActive()
            val count = input.read(bytes, size, bytes.size - size)
            if (count == -1) break
            size += count
        }
        if (size != 16) throw IOException("AES-128 密钥必须是 16 字节")
        bytes.copyOf(16)
    }

    private fun stream(uri: Uri, offset: Long = 0, length: Long = -1): InputStream {
        // Playlist references have already been mapped to authorized local document URIs.
        if (uri.scheme != "content") throw IOException("只支持已授权的本地视频文件")
        return DataSourceInputStream(
            DefaultDataSource.Factory(context).createDataSource(),
            DataSpec.Builder().setUri(uri).setPosition(offset).setLength(length).build()
        )
    }

    private companion object {
        const val MAX_SEGMENT_BYTES = 32L * 1024 * 1024
    }
}
