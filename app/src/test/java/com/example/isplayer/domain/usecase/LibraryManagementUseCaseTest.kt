package com.example.isplayer.domain.usecase

import com.example.isplayer.domain.model.DeleteFolderResult
import com.example.isplayer.domain.model.DeleteVideosResult
import com.example.isplayer.domain.model.Folder
import com.example.isplayer.domain.model.LocalVideo
import com.example.isplayer.domain.repository.VideoRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryManagementUseCaseTest {
    @Test
    fun getRecentlyPlayedVideosReturnsNewestFirstPlayedVideosOnly() = runBlocking {
        val repository = FakeVideoRepository(
            videos = listOf(
                video(id = 1, title = "Never played", lastPlayedAt = 0),
                video(id = 2, title = "Older", lastPlayedAt = 10),
                video(id = 3, title = "Newest", lastPlayedAt = 30),
            )
        )
        val useCase = GetRecentlyPlayedVideosUseCase(repository)

        val result = useCase().firstValue()

        assertEquals(listOf("Newest", "Older"), result.map { it.title })
    }

    @Test
    fun markVideoPlayedStoresTimestamp() = runBlocking {
        val repository = FakeVideoRepository(videos = listOf(video(id = 7, title = "Movie")))
        val useCase = MarkVideoPlayedUseCase(repository)

        useCase(videoId = 7, playedAt = 1234)

        assertEquals(1234, repository.videoById(7).lastPlayedAt)
    }

    @Test
    fun deleteVideosReturnsRepositoryResult() = runBlocking {
        val repository = FakeVideoRepository(videos = listOf(video(id = 1), video(id = 2)))
        repository.nextDeleteVideosResult = DeleteVideosResult(deletedCount = 1, failedCount = 1)
        val useCase = DeleteVideosUseCase(repository)

        val result = useCase(listOf(video(id = 1), video(id = 2)))

        assertEquals(DeleteVideosResult(deletedCount = 1, failedCount = 1), result)
    }

    @Test
    fun deleteVideosPreservesSourceFilesByDefault() = runBlocking {
        val repository = FakeVideoRepository()

        DeleteVideosUseCase(repository)(listOf(video(id = 1)))

        assertEquals(false, repository.lastDeleteSourceFiles)
    }

    @Test
    fun deleteVideosForwardsExplicitSourceDeletionChoice() = runBlocking {
        val repository = FakeVideoRepository()

        DeleteVideosUseCase(repository)(listOf(video(id = 1)), deleteSourceFiles = true)

        assertEquals(true, repository.lastDeleteSourceFiles)
    }

    @Test
    fun movesSelectedVideosAndPreservesMetadata() = runBlocking {
        val selected = video(id = 1, lastPlayedAt = 200).copy(playbackPosition = 500)
        val repository = FakeVideoRepository(
            videos = listOf(selected, video(id = 2), video(id = 3)),
            folders = listOf(Folder(id = 1, name = "首页"), Folder(id = 2, name = "cjb"))
        )

        val moved = MoveVideosUseCase(repository)(listOf(1, 2), targetFolderId = 2)

        assertEquals(2, moved)
        assertEquals(selected.copy(folderId = 2), repository.videoById(1))
        assertEquals(2, repository.videoById(2).folderId)
        assertEquals(1, repository.videoById(3).folderId)
    }

    @Test
    fun movingNoVideosDoesNothing() = runBlocking {
        assertEquals(0, MoveVideosUseCase(FakeVideoRepository())(emptyList(), targetFolderId = 2))
    }

    @Test(expected = IllegalArgumentException::class)
    fun movingToMissingFolderKeepsVideoUnchanged(): Unit = runBlocking {
        val repository = FakeVideoRepository(videos = listOf(video(id = 1)))
        try {
            MoveVideosUseCase(repository)(listOf(1), targetFolderId = 999)
        } finally {
            assertEquals(1, repository.videoById(1).folderId)
        }
    }

    @Test
    fun playbackProgressStartsEmptyAndIsClampedToFull() {
        assertEquals(0f, video(id = 1).playbackProgress, 0f)
        assertEquals(0.5f, video(id = 1).copy(playbackPosition = 500).playbackProgress, 0f)
        assertEquals(1f, video(id = 1).copy(playbackPosition = 2000).playbackProgress, 0f)
        assertEquals(0f, video(id = 1).copy(duration = 0, playbackPosition = 500).playbackProgress, 0f)
    }

    @Test
    fun playbackProgressIsSavedForTheMatchingVideoOnly() = runBlocking {
        val repository = FakeVideoRepository(videos = listOf(video(id = 1), video(id = 2)))
        val progress = PlaybackProgressUseCase(repository)

        progress.save("content://video/1", position = 500, duration = 1000)

        assertEquals(500, progress.getResumePosition("content://video/1"))
        assertEquals(0, progress.getResumePosition("content://video/2"))
        assertEquals(0.5f, repository.videoById(1).playbackProgress, 0f)
    }

    @Test
    fun completedVideoShowsFullProgressAndRestartsFromBeginning() = runBlocking {
        val repository = FakeVideoRepository(videos = listOf(video(id = 1)))
        val progress = PlaybackProgressUseCase(repository)

        progress.save("content://video/1", position = 1100, duration = 1000)

        assertEquals(1000, repository.videoById(1).playbackPosition)
        assertEquals(1f, repository.videoById(1).playbackProgress, 0f)
        assertEquals(0, progress.getResumePosition("content://video/1"))
    }

    @Test
    fun invalidPlaybackValuesDoNotOverwriteKnownDuration() = runBlocking {
        val repository = FakeVideoRepository(videos = listOf(video(id = 1)))

        PlaybackProgressUseCase(repository).save("content://video/1", position = -1, duration = -1)

        assertEquals(0, repository.videoById(1).playbackPosition)
        assertEquals(1000, repository.videoById(1).duration)
    }

    @Test
    fun deleteDefaultFolderIsIgnored() = runBlocking {
        val repository = FakeVideoRepository(
            folders = listOf(Folder(id = 1, name = "首页", isDefault = true))
        )
        val useCase = DeleteFolderUseCase(repository)

        val result = useCase(Folder(id = 1, name = "首页", isDefault = true))

        assertEquals(DeleteFolderResult(deleted = false, deletedVideos = 0, failedVideos = 0), result)
    }

    @Test
    fun renameDefaultFolderIsIgnored() = runBlocking {
        val repository = FakeVideoRepository(
            folders = listOf(Folder(id = 1, name = "首页", isDefault = true))
        )
        val useCase = RenameFolderUseCase(repository)

        useCase(Folder(id = 1, name = "首页", isDefault = true), "新名字")

        assertEquals("首页", repository.folderById(1).name)
    }

    private fun video(
        id: Long,
        title: String = "Video $id",
        lastPlayedAt: Long = 0,
    ) = LocalVideo(
        id = id,
        folderId = 1,
        uri = "content://video/$id",
        title = title,
        duration = 1000,
        size = 100,
        dateAdded = id,
        width = 1920,
        height = 1080,
        lastPlayedAt = lastPlayedAt,
    )
}

private class FakeVideoRepository(
    videos: List<LocalVideo> = emptyList(),
    folders: List<Folder> = emptyList(),
) : VideoRepository {
    private val videos = MutableStateFlow(videos)
    private val folders = MutableStateFlow(folders)
    var nextDeleteVideosResult = DeleteVideosResult(deletedCount = 0, failedCount = 0)
    var lastDeleteSourceFiles: Boolean? = null

    override fun getAllVideos(): Flow<List<LocalVideo>> = videos

    override fun getVideosByFolder(folderId: Long): Flow<List<LocalVideo>> =
        videos.map { list -> list.filter { it.folderId == folderId } }

    override suspend fun addVideo(video: LocalVideo) {
        videos.value = videos.value + video
    }

    override suspend fun addVideosIfAbsent(videos: List<LocalVideo>): Int {
        val existing = this.videos.value.map { it.uri }.toSet()
        val additions = videos.distinctBy { it.uri }.filterNot { it.uri in existing }
        this.videos.value = this.videos.value + additions
        return additions.size
    }

    override suspend fun getExistingVideoUris(uris: List<String>): Set<String> =
        videos.value.map { it.uri }.filter { it in uris }.toSet()

    override suspend fun removeVideo(video: LocalVideo) {
        videos.value = videos.value.filterNot { it.id == video.id }
    }

    override suspend fun scanDefaultFolder() = Unit

    override suspend fun getVideoByUri(uri: String): LocalVideo? =
        videos.value.firstOrNull { it.uri == uri }

    override fun getAllFolders(): Flow<List<Folder>> = folders

    override suspend fun addFolder(name: String): Long {
        val id = (folders.value.maxOfOrNull { it.id } ?: 0L) + 1L
        folders.value = folders.value + Folder(id = id, name = name)
        return id
    }

    override suspend fun getDefaultFolder(): Folder? =
        folders.value.firstOrNull { it.isDefault }

    override fun getRecentlyPlayedVideos(): Flow<List<LocalVideo>> =
        videos.map { list -> list.filter { it.lastPlayedAt > 0 }.sortedByDescending { it.lastPlayedAt } }

    override suspend fun markVideoPlayed(videoId: Long, playedAt: Long) {
        videos.value = videos.value.map { video ->
            if (video.id == videoId) video.copy(lastPlayedAt = playedAt) else video
        }
    }

    override suspend fun updatePlaybackProgress(uri: String, position: Long, duration: Long) {
        videos.value = videos.value.map { video ->
            if (video.uri == uri) video.copy(
                playbackPosition = position,
                duration = duration.takeIf { it > 0 } ?: video.duration
            ) else video
        }
    }

    override suspend fun deleteVideos(videos: List<LocalVideo>, deleteSourceFiles: Boolean): DeleteVideosResult {
        lastDeleteSourceFiles = deleteSourceFiles
        return nextDeleteVideosResult
    }

    override suspend fun moveVideos(videoIds: List<Long>, targetFolderId: Long): Int {
        require(folders.value.any { it.id == targetFolderId })
        var moved = 0
        videos.value = videos.value.map { video ->
            if (video.id in videoIds && video.folderId != targetFolderId) {
                moved++
                video.copy(folderId = targetFolderId)
            } else video
        }
        return moved
    }

    override suspend fun renameVideo(video: LocalVideo, name: String) {
        videos.value = videos.value.map { if (it.uri == video.uri) it.copy(title = name) else it }
    }

    override suspend fun renameFolder(folderId: Long, name: String) {
        folders.value = folders.value.map { folder ->
            if (folder.id == folderId) folder.copy(name = name) else folder
        }
    }

    override suspend fun deleteFolder(folderId: Long): DeleteFolderResult =
        DeleteFolderResult(deleted = true, deletedVideos = 0, failedVideos = 0)

    fun videoById(id: Long): LocalVideo = videos.value.first { it.id == id }

    fun folderById(id: Long): Folder = folders.value.first { it.id == id }
}

private suspend fun <T> Flow<T>.firstValue(): T = first()
