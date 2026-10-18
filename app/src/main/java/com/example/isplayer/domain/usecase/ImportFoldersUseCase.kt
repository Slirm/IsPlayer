package com.example.isplayer.domain.usecase

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.example.isplayer.utils.VideoMetadataUtils
import com.example.isplayer.domain.model.LocalVideo
import com.example.isplayer.domain.model.VideoImportProgress
import com.example.isplayer.data.storage.LocalHlsSupport
import com.example.isplayer.data.storage.isVideoCacheDirectory
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.util.ArrayDeque
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

data class FolderImportResult(val importedCount: Int, val failedCount: Int, val failureMessage: String? = null)

class ImportFoldersUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val importVideoUseCase: ImportVideoUseCase
) {
    suspend operator fun invoke(
        sourceUris: List<Uri>,
        targetFolderId: Long,
        onProgress: (VideoImportProgress) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        onProgress(VideoImportProgress())
        val directories = ArrayDeque<Uri>()
        sourceUris.forEach { uri ->
            val documentId = if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.getDocumentId(uri)
            } else {
                DocumentsContract.getTreeDocumentId(uri)
            }
            directories.add(DocumentsContract.buildDocumentUriUsingTree(uri, documentId))
        }
        val visited = mutableSetOf<Uri>()
        val candidates = ArrayList<Candidate>()
        var importedCount = 0
        var failedCount = 0
        var failureMessage: String? = null
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        while (directories.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val directory = directories.removeFirst()
            if (!visited.add(directory)) continue
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                directory, DocumentsContract.getDocumentId(directory)
            )
            val cursor = context.contentResolver.query(childrenUri, projection, null, null, null)
                ?: throw IOException("无法读取文件夹：$directory")
            cursor.use {
                val idColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                while (it.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val mime = it.getString(mimeColumn).orEmpty()
                    val name = it.getString(nameColumn).orEmpty()
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (!isVideoCacheDirectory(name)) {
                            directories.add(DocumentsContract.buildDocumentUriUsingTree(directory, it.getString(idColumn)))
                        }
                        continue
                    }
                    val extension = name.substringAfterLast('.', "").lowercase()
                    if (extension in ignoredExtensions) continue
                    val hasVideoExtension = extension in videoExtensions
                    if (name.startsWith('.') && !hasVideoExtension) continue
                    val hasVideoMime = mime.startsWith("video/") && mime != "video/mp2ts"
                    val isPlaylist = extension == "m3u8" || mime.contains("mpegurl", ignoreCase = true)
                    val size = it.getLong(sizeColumn)
                    if ((!hasVideoExtension && !hasVideoMime && !isPlaylist) ||
                        (!isPlaylist && size < 1024 * 1024)) continue
                    val uri = DocumentsContract.buildDocumentUriUsingTree(directory, it.getString(idColumn))
                    candidates.add(Candidate(uri, name.ifEmpty { "Unknown Video" }, size, isPlaylist))
                }
            }
        }
        // A master and its child playlists/fragments represent one library video.
        val hls = LocalHlsSupport(context)
        val references = mutableSetOf<String>()
        candidates.filter { it.isPlaylist }.forEach { candidate ->
            currentCoroutineContext().ensureActive()
            try {
                hls.referencedFiles(candidate.uri).forEach { references += documentKey(it) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The normal import below reports invalid playlists with their useful error.
            }
        }
        val videos = candidates.filterNot { documentKey(it.uri) in references }.distinctBy { it.uri }
        var processedCount = 0
        onProgress(VideoImportProgress(0, videos.size))
        videos.chunked(32).forEach { batch ->
            val result = importBatch(batch, targetFolderId) { count ->
                processedCount += count
                onProgress(VideoImportProgress(processedCount, videos.size))
            }
            importedCount += result.importedCount
            failedCount += result.failedCount
            failureMessage = failureMessage ?: result.failureMessage
        }
        FolderImportResult(importedCount, failedCount, failureMessage)
    }

    private suspend fun importBatch(
        candidates: List<Candidate>,
        targetFolderId: Long,
        onProcessed: (Int) -> Unit
    ): FolderImportResult {
        if (candidates.isEmpty()) return FolderImportResult(0, 0)
        val existing = importVideoUseCase.existingUris(candidates.map { it.uri.toString() })
        val newCandidates = candidates.distinctBy { it.uri }.filterNot { it.uri.toString() in existing }
        val skippedCount = candidates.size - newCandidates.size
        if (skippedCount > 0) onProcessed(skippedCount)
        val results = newCandidates.chunked(2).flatMap { batch ->
            coroutineScope {
                batch.map { candidate ->
                    async {
                        try {
                            currentCoroutineContext().ensureActive()
                            val video = VideoMetadataUtils.extractVideoMetadata(
                                context, candidate.uri, candidate.size, candidate.name
                            )
                            currentCoroutineContext().ensureActive()
                            Result.success(video.copy(folderId = targetFolderId))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w("VideoImport", "无法读取视频：${candidate.uri}", e)
                            Result.failure<LocalVideo>(e)
                        }
                    }
                }.awaitAll().also { onProcessed(it.size) }
            }
        }
        // Recheck inside the insert transaction in case another import completed meanwhile.
        return FolderImportResult(
            importedCount = importVideoUseCase.importBatch(results.mapNotNull { it.getOrNull() }),
            failedCount = results.count { it.isFailure },
            failureMessage = results.firstOrNull { it.isFailure }?.exceptionOrNull()?.message
        )
    }

    private fun documentKey(uri: Uri): String = "${uri.authority}:${DocumentsContract.getDocumentId(uri)}"

    private data class Candidate(val uri: Uri, val name: String, val size: Long, val isPlaylist: Boolean)

    private companion object {
        val videoExtensions = setOf("mp4", "mkv", "avi", "mov", "flv", "wmv", "webm", "m3u8")
        val ignoredExtensions = setOf("ts", "m4s", "key")
    }
}
