package com.example.isplayer.domain.usecase

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import com.example.isplayer.domain.repository.VideoRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncVideosUseCase @Inject constructor(
    private val repository: VideoRepository,
    @ApplicationContext private val context: Context
) {
    private val mutex = Mutex()
    private var lastCompletedAt: Long? = null

    suspend operator fun invoke() = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) return@withContext
        try {
            val now = SystemClock.elapsedRealtime()
            if (lastCompletedAt?.let { now - it < 60_000L } == true) return@withContext
            val missing = repository.getAllVideos().first().filter { video ->
                currentCoroutineContext().ensureActive()
                isConfirmedMissing(Uri.parse(video.uri))
            }
            if (missing.isNotEmpty()) repository.deleteVideos(missing, deleteSourceFiles = false)
            lastCompletedAt = SystemClock.elapsedRealtime()
        } finally {
            mutex.unlock()
        }
    }

    private fun isConfirmedMissing(uri: Uri): Boolean {
        if (uri.toString().startsWith("file:///android_asset/")) return false
        return try {
            when (uri.scheme) {
                "content" -> context.contentResolver.query(
                    uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                )?.use { !it.moveToFirst() } ?: false
                "file" -> {
                    val file = File(uri.path ?: return false)
                    val parent = file.parentFile
                    !file.exists() && parent?.isDirectory == true && parent.canRead()
                }
                else -> false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Permission loss and unavailable providers do not prove that a video was deleted.
            false
        }
    }
}
