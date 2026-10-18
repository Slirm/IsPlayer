package com.example.isplayer.data.storage

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.isplayer.domain.model.LocalVideo
import com.example.isplayer.domain.model.VideoFileInfo
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class VideoFileInfoReader(context: Context) {
    private val context = context.applicationContext
    private val resolver = this.context.contentResolver

    suspend fun read(video: LocalVideo): VideoFileInfo = withContext(Dispatchers.IO) {
        val uri = Uri.parse(video.uri)
        val metadataUri = if (uri.authority == "com.android.providers.media.documents" &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try { MediaStore.getMediaUri(context, uri) ?: uri } catch (_: Exception) { uri }
        } else uri
        val metadata = readMetadata(metadataUri) ?: readMetadata(uri)
        val name = metadata?.name?.takeIf { it.isNotBlank() }
            ?: documentId(uri)?.substringAfter(':')?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: video.title
        val isHls = name.endsWith(".m3u8", ignoreCase = true)
        var warning: String? = null
        val total = if (isHls) {
            try {
                readHlsSize(uri)
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                warning = "无法统计完整大小：部分播放清单、分片或密钥不可读取，或清单超过统计限制。请检查下载是否完整，并重新授权完整文件夹。"
                null
            }
        } else metadata?.size
        if (total == null && warning == null) {
            warning = "无法读取文件大小，请检查文件是否存在及访问权限。"
        }
        VideoFileInfo(
            name = name,
            totalSize = total,
            location = readableLocation(metadataUri, metadata?.relativePath, name),
            format = if (isHls) "HLS (m3u8)" else name.substringAfterLast('.', "")
                .uppercase(Locale.ROOT).ifBlank { "未知" },
            warning = warning
        )
    }

    private suspend fun readHlsSize(root: Uri): Long {
        val hls = LocalHlsSupport(context)
        val source = hls.resolve(root, root.toString())
        val files = linkedMapOf<String, Uri>()
        val pending = ArrayDeque<Pair<Uri, Int>>()
        files[fileKey(source)] = source
        pending.add(source to 0)
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (playlist, depth) = pending.removeFirst()
            if (depth > 4) throw IOException("播放清单层级过深")
            val references = hls.referencedFiles(playlist)
            if (references.isEmpty()) throw IOException("播放清单没有本地文件")
            for (reference in references) {
                currentCoroutineContext().ensureActive()
                val key = fileKey(reference)
                if (key in files) continue
                if (files.size >= 10_000) throw IOException("播放清单文件过多")
                files[key] = reference
                val name = documentId(reference)?.substringAfterLast('/') ?: reference.lastPathSegment.orEmpty()
                if (name.endsWith(".m3u8", ignoreCase = true)) pending.add(reference to depth + 1)
            }
        }

        var total = 0L
        // HLS often has hundreds of segments in one directory; fetch their sizes together.
        val groups = files.values.groupBy { uri ->
            documentId(uri)?.takeIf { uri.authority == EXTERNAL_STORAGE_AUTHORITY && DocumentsContract.isTreeUri(uri) }
                ?.substringBeforeLast('/', "")?.takeIf { it.isNotEmpty() }
        }
        for ((parentId, uris) in groups) {
            currentCoroutineContext().ensureActive()
            val sizes = if (parentId != null) readChildSizes(uris.first(), parentId) else null
            for (uri in uris) {
                currentCoroutineContext().ensureActive()
                val size = if (sizes != null) sizes[documentId(uri)] else readMetadata(uri)?.size
                if (size == null || size < 0 || Long.MAX_VALUE - total < size) {
                    throw IOException("无法读取完整文件大小")
                }
                total += size
            }
        }
        return total
    }

    private suspend fun readChildSizes(treeUri: Uri, parentId: String): Map<String, Long?>? {
        return try {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            resolver.query(
                children,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_SIZE),
                null, null, null
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val sizeIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                val sizes = mutableMapOf<String, Long?>()
                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    sizes[cursor.getString(idIndex)] = if (cursor.isNull(sizeIndex)) null else cursor.getLong(sizeIndex)
                }
                sizes
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun readMetadata(uri: Uri): Metadata? {
        currentCoroutineContext().ensureActive()
        return try {
            if (uri.scheme == "file" || uri.scheme == null) {
                val file = File(uri.path ?: uri.toString())
                return Metadata(file.name, file.takeIf { it.isFile && it.canRead() }?.length())
            }
            val includePath = uri.authority == MediaStore.AUTHORITY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            val projection = mutableListOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            if (includePath) projection += MediaStore.MediaColumns.RELATIVE_PATH
            resolver.query(uri, projection.toTypedArray(), null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                val pathIndex = if (includePath) cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
                Metadata(
                    name = if (nameIndex >= 0) cursor.getString(nameIndex) else null,
                    size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex).takeIf { it >= 0 } else null,
                    relativePath = if (pathIndex >= 0) cursor.getString(pathIndex) else null
                )
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            null
        }
    }

    private fun readableLocation(uri: Uri, relativePath: String?, name: String): String {
        if (uri.scheme == "file" || uri.scheme == null) return uri.path ?: uri.toString()
        if (uri.authority == EXTERNAL_STORAGE_AUTHORITY) {
            documentId(uri)?.let { id ->
                val volume = id.substringBefore(':')
                val path = id.substringAfter(':', "")
                return "${if (volume == "primary") "内部存储" else "存储卷 $volume"}/$path"
            }
        }
        if (relativePath != null) return "${relativePath.trimEnd('/')}/$name"
        return uri.toString()
    }

    private fun fileKey(uri: Uri): String = documentId(uri)?.let { "${uri.authority}:$it" }
        ?: uri.normalizeScheme().toString()

    private fun documentId(uri: Uri): String? = try {
        DocumentsContract.getDocumentId(uri)
    } catch (_: IllegalArgumentException) {
        null
    }

    private data class Metadata(val name: String?, val size: Long?, val relativePath: String? = null)

    private companion object {
        const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    }
}
