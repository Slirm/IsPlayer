package com.example.isplayer.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.core.content.ContextCompat
import android.net.Uri
import android.os.OperationCanceledException
import android.provider.DocumentsContract
import android.provider.MediaStore
import coil.ImageLoader
import coil.annotation.ExperimentalCoilApi
import coil.decode.AssetMetadata
import coil.decode.ContentMetadata
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.fetch.DrawableResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import coil.request.Parameters
import coil.size.Scale
import coil.size.Size
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import okio.Buffer
import okio.Path.Companion.toOkioPath

data class VideoThumbnail(val uri: String, val signature: String = "", val cacheOnly: Boolean = false) {
    internal val isHls: Boolean
        get() = uri.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
    internal val cacheKey: String
        get() = "${if (isHls) "hls-midpoint-512-v1" else "midpoint-512-v1"}:${uri.length}:$uri:$signature"

    object Keyer : coil.key.Keyer<VideoThumbnail> {
        override fun key(data: VideoThumbnail, options: Options) = data.cacheKey
    }
}

@OptIn(ExperimentalCoilApi::class)
class VideoThumbnailFetcherFactory(context: Context) : Fetcher.Factory<VideoThumbnail> {
    private val diskCache = DiskCache.Builder()
        .directory(File(context.cacheDir, "video_thumbnails"))
        .maxSizeBytes(64L * 1024 * 1024)
        .build()
    private val extractionPermits = Semaphore(2)
    private val hlsExtractionPermit = Semaphore(1)
    // Fixed stripes avoid retaining a mutex for every video in a large library.
    private val requestLocks = Array(32) { Mutex() }

    override fun create(data: VideoThumbnail, options: Options, imageLoader: ImageLoader): Fetcher {
        return Fetcher {
            val key = data.cacheKey
            requestLocks[(key.hashCode() and Int.MAX_VALUE) % requestLocks.size].withLock {
                currentCoroutineContext().ensureActive()
                val fingerprint = sourceFingerprint(data.uri, options.context)
                currentCoroutineContext().ensureActive()
                diskCache.openSnapshot(key)?.let { snapshot ->
                    val cachedFingerprint = try {
                        snapshot.metadata.toFile().readText()
                    } catch (_: IOException) {
                        null
                    }
                    if (fingerprint == null || fingerprint == cachedFingerprint) {
                        return@withLock SourceResult(
                            source = ImageSource(
                                file = snapshot.data,
                                diskCacheKey = key,
                                closeable = snapshot
                            ),
                            mimeType = "image/jpeg",
                            dataSource = DataSource.DISK
                        )
                    }
                    snapshot.close()
                    diskCache.remove(key)
                }
                if (data.cacheOnly) return@withLock null
                extractionPermits.withPermit {
                    currentCoroutineContext().ensureActive()
                    // Coil executes fetchers on its IO dispatcher. Metadata lets the decoder
                    // use content/asset descriptors without copying the entire video to disk.
                    val bitmap = try {
                        if (data.isHls) decodeHlsFrame(data.uri, options) else decodeFrame(data.uri, options)
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (exception: Exception) {
                        currentCoroutineContext().ensureActive()
                        if (!data.isHls) throw exception
                        return@withPermit DrawableResult(
                            drawable = requireNotNull(ContextCompat.getDrawable(options.context, android.R.drawable.ic_media_play)),
                            isSampled = false,
                            dataSource = DataSource.MEMORY
                        )
                    }
                    var delivered = false
                    try {
                        currentCoroutineContext().ensureActive()
                        persist(key, bitmap, fingerprint)
                        currentCoroutineContext().ensureActive()
                        DrawableResult(
                            drawable = BitmapDrawable(options.context.resources, bitmap),
                            isSampled = true,
                            dataSource = DataSource.DISK
                        ).also { delivered = true }
                    } finally {
                        if (!delivered) bitmap.recycle()
                    }
                }
            }
        }
    }

    private suspend fun decodeHlsFrame(value: String, options: Options): Bitmap = hlsExtractionPermit.withPermit {
        currentCoroutineContext().ensureActive()
        val temporary = File.createTempFile("hls-cover-", ".video", options.context.cacheDir)
        try {
            val offsetUs = LocalHlsThumbnail(options.context).writeMiddleSegment(Uri.parse(value), temporary)
            currentCoroutineContext().ensureActive()
            try {
                decodeFrame(temporary.absolutePath, options, frameMicros = offsetUs)
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                // Some TS extractors cannot seek; a keyframe in the same middle segment is still useful.
                decodeFrame(temporary.absolutePath, options, frameMicros = -1L)
            }
        } finally {
            temporary.delete()
        }
    }

    private suspend fun decodeFrame(value: String, options: Options, frameMicros: Long? = null): Bitmap =
        videoSource(value, options.context).use { source ->
            val parameters = Parameters.Builder().apply {
                if (frameMicros != null) set(VideoFrameDecoder.VIDEO_FRAME_MICROS_KEY, frameMicros)
                else set(VideoFrameDecoder.VIDEO_FRAME_PERCENT_KEY, 0.5)
            }.build()
            val frameOptions = options.copy(
                config = Bitmap.Config.ARGB_8888,
                size = Size(512, 512),
                scale = Scale.FIT,
                allowInexactSize = false,
                parameters = parameters
            )
            (VideoFrameDecoder(source, frameOptions).decode().drawable as BitmapDrawable).bitmap
        }

    private suspend fun persist(key: String, bitmap: Bitmap, fingerprint: String?) {
        val editor = diskCache.openEditor(key) ?: return
        var committed = false
        try {
            editor.data.toFile().outputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output))
            }
            editor.metadata.toFile().writeText(fingerprint.orEmpty())
            currentCoroutineContext().ensureActive()
            editor.commit()
            committed = true
        } catch (_: IOException) {
            // A full/unavailable cache should still allow this request to display its frame.
        } finally {
            if (!committed) editor.abort()
        }
    }

    private fun sourceFingerprint(value: String, context: Context): String? {
        try {
            val uri = Uri.parse(value)
            if (uri.scheme == null || uri.scheme == "file") {
                val file = File(if (uri.scheme == null) value else requireNotNull(uri.path))
                return if (file.isFile) "file:${file.length()}:${file.lastModified()}" else null
            }
            if (uri.scheme != "content") return null
            val columns = when {
                DocumentsContract.isDocumentUri(context, uri) -> arrayOf(
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED
                )
                uri.authority == MediaStore.AUTHORITY -> arrayOf(
                    MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.DATE_MODIFIED
                )
                else -> return null
            }
            return context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                fun number(column: String): Long? {
                    val index = cursor.getColumnIndex(column)
                    return if (index >= 0 && !cursor.isNull(index)) cursor.getLong(index) else null
                }
                val size = number(columns[0])?.takeIf { it >= 0 }
                val modified = number(columns[1])?.takeIf { it > 0 }
                if (size == null && modified == null) null else "${columns[1]}:$size:$modified"
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: OperationCanceledException) {
            throw exception
        } catch (_: Exception) {
            // Providers may omit metadata or reject queries; their cached frame is still useful.
            return null
        }
    }

    private fun videoSource(value: String, context: Context): ImageSource {
        val uri = Uri.parse(value)
        return when {
            uri.scheme == "content" -> ImageSource(
                source = Buffer(),
                context = context,
                metadata = ContentMetadata(uri)
            )
            uri.scheme == "file" && uri.pathSegments.firstOrNull() == "android_asset" -> ImageSource(
                source = Buffer(),
                context = context,
                metadata = AssetMetadata(uri.pathSegments.drop(1).joinToString("/"))
            )
            uri.scheme == "file" -> ImageSource(file = File(requireNotNull(uri.path)).toOkioPath())
            uri.scheme == null -> ImageSource(file = File(value).toOkioPath())
            else -> error("Unsupported video thumbnail URI: $uri")
        }
    }
}
