package com.example.isplayer.domain.repository

import com.example.isplayer.domain.model.Folder
import com.example.isplayer.domain.model.DeleteFolderResult
import com.example.isplayer.domain.model.DeleteVideosResult
import com.example.isplayer.domain.model.LocalVideo
import kotlinx.coroutines.flow.Flow

interface VideoRepository {
    fun getAllVideos(): Flow<List<LocalVideo>>
    fun getVideosByFolder(folderId: Long): Flow<List<LocalVideo>>
    fun getRecentlyPlayedVideos(): Flow<List<LocalVideo>>
    suspend fun addVideo(video: LocalVideo)
    suspend fun addVideosIfAbsent(videos: List<LocalVideo>): Int
    suspend fun getExistingVideoUris(uris: List<String>): Set<String>
    suspend fun removeVideo(video: LocalVideo)
    suspend fun deleteVideos(videos: List<LocalVideo>, deleteSourceFiles: Boolean = false): DeleteVideosResult
    suspend fun moveVideos(videoIds: List<Long>, targetFolderId: Long): Int
    suspend fun renameVideo(video: LocalVideo, name: String)
    suspend fun markVideoPlayed(videoId: Long, playedAt: Long)
    suspend fun updatePlaybackProgress(uri: String, position: Long, duration: Long)
    suspend fun scanDefaultFolder()
    suspend fun getVideoByUri(uri: String): LocalVideo?
    
    fun getAllFolders(): Flow<List<Folder>>
    suspend fun addFolder(name: String): Long
    suspend fun renameFolder(folderId: Long, name: String)
    suspend fun deleteFolder(folderId: Long): DeleteFolderResult
    suspend fun getDefaultFolder(): Folder?
}
