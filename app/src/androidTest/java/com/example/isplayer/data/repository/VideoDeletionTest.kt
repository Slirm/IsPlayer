package com.example.isplayer.data.repository

import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.isplayer.data.local.database.AppDatabase
import com.example.isplayer.domain.model.DeleteVideosResult
import com.example.isplayer.domain.model.LocalVideo
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class VideoDeletionTest {
    private lateinit var database: AppDatabase
    private lateinit var repository: VideoRepositoryImpl
    private lateinit var sourceFile: File

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repository = VideoRepositoryImpl(database.videoDao, database.folderDao, context)
        sourceFile = File.createTempFile("isplayer-delete-", ".mp4", context.cacheDir)
        sourceFile.writeText("Independent deletion test fixture")
    }

    @After
    fun tearDown() {
        database.close()
        sourceFile.delete()
    }

    @Test
    fun defaultDeletionRemovesLibraryRecordAndPreservesSourceFile() = runBlocking {
        val video = video()
        repository.addVideo(video)

        val result = repository.deleteVideos(listOf(video))

        assertEquals(DeleteVideosResult(1, 0), result)
        assertTrue("Default deletion must preserve the source file", sourceFile.exists())
        assertNull(repository.getVideoByUri(video.uri))
    }

    @Test
    fun explicitSourceDeletionRemovesFileAndLibraryRecord() = runBlocking {
        val video = video()
        repository.addVideo(video)

        val result = repository.deleteVideos(listOf(video), deleteSourceFiles = true)

        assertEquals(DeleteVideosResult(1, 0), result)
        assertFalse(sourceFile.exists())
        assertNull(repository.getVideoByUri(video.uri))
    }

    @Test
    fun failedSourceDeletionPreservesLibraryRecord() = runBlocking {
        val video = video("file:///android_asset/undeletable.mp4")
        repository.addVideo(video)

        val result = repository.deleteVideos(listOf(video), deleteSourceFiles = true)

        assertEquals(DeleteVideosResult(0, 1), result)
        assertNotNull(repository.getVideoByUri(video.uri))
    }

    @Test
    fun libraryOnlyDeletionDoesNotRequireSourceAccess() = runBlocking {
        val video = video("content://unavailable.provider/video")
        repository.addVideo(video)

        val result = repository.deleteVideos(listOf(video))

        assertEquals(DeleteVideosResult(1, 0), result)
        assertNull(repository.getVideoByUri(video.uri))
    }

    @Test
    fun folderDeletionKeepsExistingSourceDeletionBehavior() = runBlocking {
        val folderId = repository.addFolder("Deletion test folder")
        val video = video().copy(folderId = folderId)
        repository.addVideo(video)

        val result = repository.deleteFolder(folderId)

        assertTrue(result.deleted)
        assertFalse(sourceFile.exists())
        assertNull(repository.getVideoByUri(video.uri))
    }

    private fun video(uri: String = Uri.fromFile(sourceFile).toString()) = LocalVideo(
        id = 1, folderId = 1, uri = uri, title = "Deletion fixture", duration = 1000,
        size = sourceFile.length(), dateAdded = 1, width = 720, height = 1280
    )
}
