package com.example.isplayer.data.storage

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import androidx.annotation.WorkerThread
import java.io.IOException
import java.util.Locale

data class BrowserEntry(
    val uri: Uri,
    val name: String,
    val isDirectory: Boolean,
    val size: Long = 0
)

data class BrowserDirectory(val folder: BrowserEntry, val entries: List<BrowserEntry>)

class AuthorizedFolderStore(private val resolver: ContentResolver) {
    private val columns = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE
    )

    @WorkerThread
    fun readRoots(): List<BrowserEntry> = resolver.persistedUriPermissions
        .filter { it.isReadPermission && DocumentsContract.isTreeUri(it.uri) }
        .map { permission ->
            DocumentsContract.buildDocumentUriUsingTree(
                permission.uri, DocumentsContract.getTreeDocumentId(permission.uri)
            )
        }
        .distinct()
        .map { uri ->
            try {
                readFolder(uri)
            } catch (_: Exception) {
                BrowserEntry(uri, "暂时无法访问的文件夹", isDirectory = true)
            }
        }
        .sortedBy { it.name.lowercase(Locale.ROOT) }

    @WorkerThread
    fun readDirectory(uri: Uri): BrowserDirectory {
        val folder = readFolder(uri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            uri, DocumentsContract.getDocumentId(uri)
        )
        val entries = mutableListOf<BrowserEntry>()
        val cursor = resolver.query(childrenUri, columns, null, null, null)
            ?: throw IOException("无法读取文件夹，请重试或重新添加文件夹")
        cursor.use {
            while (it.moveToNext()) {
                val mime = it.getString(2).orEmpty()
                val name = it.getString(1).orEmpty().lowercase(Locale.ROOT)
                val isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR
                if (isDirectory && isVideoCacheDirectory(name)) continue
                val isVideo = !name.endsWith(".ts") && !name.endsWith(".m4s") &&
                    !name.endsWith(".key") && mime != "video/mp2ts" &&
                    (mime.startsWith("video/") || mime.contains("mpegurl", ignoreCase = true) ||
                        VIDEO_EXTENSIONS.any(name::endsWith))
                if (isDirectory || isVideo) entries += it.entry(uri)
            }
        }
        return BrowserDirectory(
            folder,
            entries.sortedWith(compareByDescending<BrowserEntry> { it.isDirectory }
                .thenBy { it.name.lowercase(Locale.ROOT) })
        )
    }

    private fun readFolder(uri: Uri): BrowserEntry {
        val cursor = resolver.query(uri, columns, null, null, null)
            ?: throw IOException("文件夹不可用，请重新添加文件夹")
        return cursor.use {
            if (!it.moveToFirst()) throw IOException("文件夹已移动或删除，请重新添加文件夹")
            it.entry(uri).also { entry ->
                if (!entry.isDirectory) throw IOException("所选位置不是文件夹")
            }
        }
    }

    private fun Cursor.entry(treeUri: Uri) = BrowserEntry(
        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, getString(0)),
        name = getString(1) ?: "未命名",
        isDirectory = getString(2) == DocumentsContract.Document.MIME_TYPE_DIR,
        size = if (isNull(3)) 0 else getLong(3)
    )

    private companion object {
        val VIDEO_EXTENSIONS = listOf(".mp4", ".mkv", ".avi", ".mov", ".flv", ".wmv", ".webm", ".m3u8")
    }
}
