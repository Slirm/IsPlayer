package com.example.isplayer.data.storage

import android.app.PendingIntent
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.annotation.WorkerThread
import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files

data class RenamedVideoSource(val uri: String, val name: String)

class VideoRenameAccessException(
    message: String,
    val treeUri: Uri? = null,
    val consentIntent: PendingIntent? = null,
    cause: Throwable? = null
) : IOException(message, cause)

class VideoSourceRenamer(private val context: Context) {
    private val resolver = context.contentResolver

    @WorkerThread
    fun currentName(uri: String): String {
        val source = Uri.parse(uri)
        if (source.scheme == "file" || source.scheme == null) return localFile(source).name
        return resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }?.takeIf(String::isNotBlank) ?: throw IOException("无法读取源文件名")
    }

    @WorkerThread
    fun rename(uri: String, requestedName: String): RenamedVideoSource {
        val source = Uri.parse(uri)
        val oldName = currentName(uri)
        val name = VideoFileName.rename(oldName, requestedName)
        if (name == oldName) return RenamedVideoSource(uri, oldName)
        return when {
            source.scheme == "file" || source.scheme == null -> renameFile(source, name)
            DocumentsContract.isDocumentUri(context, source) -> renameDocument(source, name)
            source.scheme == "content" && source.authority == MediaStore.AUTHORITY -> renameMedia(source, name)
            else -> throw IOException("此文件提供方不支持修改源文件名")
        }
    }

    private fun localFile(uri: Uri): File {
        val path = if (uri.scheme == null) uri.toString() else uri.path.orEmpty()
        if (path.startsWith("/android_asset/") || path.isBlank()) {
            throw IOException("内置示例视频无法重命名")
        }
        return File(path)
    }

    private fun renameFile(uri: Uri, name: String): RenamedVideoSource {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            throw IOException("当前系统不支持安全重命名本地文件，请通过文件夹导入后重试")
        }
        val source = localFile(uri)
        if (!source.isFile) throw IOException("源文件不存在")
        val target = File(source.parentFile ?: throw IOException("无法读取源文件夹"), name)
        try {
            Files.move(source.toPath(), target.toPath())
        } catch (_: FileAlreadyExistsException) {
            collision()
        }
        return RenamedVideoSource(Uri.fromFile(target).toString(), target.name)
    }

    private fun renameDocument(source: Uri, name: String): RenamedVideoSource {
        if (source.authority == "com.android.providers.media.documents" &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val media = MediaStore.getMediaUri(context, source)
                ?: throw IOException("无法定位图库中的源文件，请通过文件夹导入后重试")
            val renamed = renameMedia(media, name)
            // Media document IDs stay stable; retain the original persisted read grant.
            return RenamedVideoSource(source.toString(), renamed.name)
        }
        if (source.authority == "com.android.providers.downloads.documents") {
            val id = DocumentsContract.getDocumentId(source)
            if (id.startsWith("raw:")) {
                val path = LocalHlsPaths.storage(id.removePrefix("raw:"))
                val document = DocumentsContract.buildDocumentUri(
                    EXTERNAL_STORAGE_AUTHORITY, "${path.volume}:${path.parts.joinToString("/")}"
                )
                return renameDocument(document, name)
            }
        }
        if (source.authority != EXTERNAL_STORAGE_AUTHORITY) {
            throw IOException("此文件来源无法安全重命名，请通过文件夹重新导入后重试")
        }
        val documentId = DocumentsContract.getDocumentId(source)
        val path = LocalHlsPaths.document(documentId)
        if (path.parts.isEmpty()) throw IOException("无法重命名存储根目录")
        val parentId = path.volume + ":" + path.parts.dropLast(1).joinToString("/")
        val parentTree = DocumentsContract.buildTreeDocumentUri(source.authority, parentId)
        val grant = resolver.persistedUriPermissions.firstOrNull { permission ->
            if (!permission.isWritePermission || permission.uri.authority != source.authority ||
                !DocumentsContract.isTreeUri(permission.uri)) return@firstOrNull false
            val root = LocalHlsPaths.document(DocumentsContract.getTreeDocumentId(permission.uri))
            LocalHlsPaths.contains(root, path) && root.parts.size < path.parts.size
        }?.uri ?: throw VideoRenameAccessException("请授权源文件所在文件夹的写入权限", treeUri = parentTree)
        val target = DocumentsContract.buildDocumentUriUsingTree(grant, documentId)
        try {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(grant, parentId)
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, OpenableColumns.DISPLAY_NAME)
            val cursor = resolver.query(children, columns, null, null, null)
                ?: throw IOException("无法检查源文件夹中的同名文件")
            cursor.use {
                while (it.moveToNext()) {
                    if (it.getString(0) != documentId && name.equals(it.getString(1), ignoreCase = true)) collision()
                }
            }
            val renamed = DocumentsContract.renameDocument(resolver, target, name)
                ?: throw IOException("文件提供方未完成重命名")
            val fallbackName = renamed.lastPathSegment?.substringAfter(':')?.substringAfterLast('/')
                ?.takeIf(String::isNotBlank) ?: name
            return renamedSource(renamed, fallbackName)
        } catch (error: SecurityException) {
            throw VideoRenameAccessException("请重新授权源文件所在文件夹的写入权限", parentTree, cause = error)
        } catch (error: UnsupportedOperationException) {
            throw IOException("此文件提供方不支持修改源文件名", error)
        }
    }

    private fun renameMedia(source: Uri, name: String): RenamedVideoSource {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            throw IOException("当前系统的媒体库不支持安全重命名，请通过文件夹导入后重试")
        }
        try {
            val folder = resolver.query(source, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?: throw IOException("无法读取源文件夹")
            val collection = source.buildUpon().path(source.path?.substringBeforeLast('/')).build()
            val sourceId = ContentUris.parseId(source)
            val cursor = resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ?", arrayOf(folder), null
            ) ?: throw IOException("无法检查源文件夹中的同名文件")
            cursor.use {
                while (it.moveToNext()) {
                    if (it.getLong(0) != sourceId && name.equals(it.getString(1), ignoreCase = true)) collision()
                }
            }
            val values = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }
            if (resolver.update(source, values, null, null) != 1) throw IOException("媒体库未完成重命名")
            return renamedSource(source, name)
        } catch (error: SecurityException) {
            val consent = when {
                error is RecoverableSecurityException -> error.userAction.actionIntent
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> MediaStore.createWriteRequest(resolver, listOf(source))
                else -> null
            }
            throw VideoRenameAccessException("请允许修改此视频的源文件", consentIntent = consent, cause = error)
        }
    }

    private fun renamedSource(uri: Uri, fallbackName: String): RenamedVideoSource {
        // The source has already changed; a metadata query failure must not prevent database synchronization.
        val name = try {
            currentName(uri.toString())
        } catch (_: Exception) {
            fallbackName
        }
        return RenamedVideoSource(uri.toString(), name)
    }

    private fun collision(): Nothing = throw IOException("同一文件夹已有同名文件，请换一个名称")

    private companion object {
        const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    }
}
