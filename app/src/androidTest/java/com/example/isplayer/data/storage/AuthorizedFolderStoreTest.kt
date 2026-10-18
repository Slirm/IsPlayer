package com.example.isplayer.data.storage

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@SdkSuppress(minSdkVersion = 29)
class AuthorizedFolderStoreTest {
    private val tree = Uri.parse("content://browser.test/tree/root")
    private val folder = DocumentsContract.buildDocumentUriUsingTree(tree, "root/child")

    @Test
    fun listsDirectoriesAndVideosButExcludesStreamFragments() {
        val provider = BrowserProvider()
        val store = store(provider)

        val result = store.readDirectory(folder)

        assertEquals("子目录", result.folder.name)
        assertEquals(listOf("文件夹", "movie.MKV", "普通视频"), result.entries.map { it.name })
        assertTrue(result.entries.first().isDirectory)
    }

    @Test
    fun queriesSelectedSubfolderAndKeepsParentTreeGrantInChildUris() {
        val provider = BrowserProvider()
        val result = store(provider).readDirectory(folder)

        assertEquals("root/child", DocumentsContract.getDocumentId(provider.childrenQuery!!))
        assertEquals("root", DocumentsContract.getTreeDocumentId(result.entries.first().uri))
        assertEquals("root/child/nested", DocumentsContract.getDocumentId(result.entries.first().uri))
    }

    @Test
    fun emptyDirectoryIsReturnedAsAnAccessibleFolder() {
        val provider = BrowserProvider(empty = true)

        val result = store(provider).readDirectory(folder)

        assertEquals(folder, result.folder.uri)
        assertTrue(result.entries.isEmpty())
    }

    @Test(expected = SecurityException::class)
    fun deniedDirectoryDoesNotLookLikeAnEmptyDirectory() {
        store(BrowserProvider(denied = true)).readDirectory(folder)
    }

    private fun store(provider: BrowserProvider): AuthorizedFolderStore {
        provider.attachInfo(
            InstrumentationRegistry.getInstrumentation().targetContext,
            ProviderInfo().apply { authority = "browser.test" }
        )
        return AuthorizedFolderStore(ContentResolver.wrap(provider))
    }

    private class BrowserProvider(
        private val empty: Boolean = false,
        private val denied: Boolean = false
    ) : ContentProvider() {
        var childrenQuery: Uri? = null

        override fun onCreate() = true

        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?
        ): Cursor {
            if (denied) throw SecurityException("Directory grant revoked")
            val columns = projection!!
            val cursor = MatrixCursor(columns)
            fun row(id: String, name: String, mime: String) {
                val values = mapOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID to id,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME to name,
                    DocumentsContract.Document.COLUMN_MIME_TYPE to mime,
                    DocumentsContract.Document.COLUMN_SIZE to 2_000_000L
                )
                cursor.addRow(columns.map { values[it] }.toTypedArray())
            }
            if (uri.lastPathSegment == "children") {
                childrenQuery = uri
                if (!empty) {
                    row("root/child/movie", "movie.MKV", "application/octet-stream")
                    row("root/child/nested", "文件夹", DocumentsContract.Document.MIME_TYPE_DIR)
                    row("root/child/video", "普通视频", "video/mp4")
                    row("root/child/text", "readme.txt", "text/plain")
                    row("root/child/playlist", "playlist.m3u8", "video/mp4")
                    row("root/child/chunk", "chunk.ts", "video/mp2ts")
                }
            } else {
                row("root/child", "子目录", DocumentsContract.Document.MIME_TYPE_DIR)
            }
            return cursor
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }
}
