package com.example.isplayer.data.local.dao

import androidx.room.*
import com.example.isplayer.data.local.entity.VideoEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoDao {
    @Query("SELECT * FROM videos WHERE folderId = :folderId ORDER BY dateAdded DESC")
    fun getVideosByFolder(folderId: Long): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE folderId = :folderId ORDER BY dateAdded DESC")
    suspend fun getVideoListByFolder(folderId: Long): List<VideoEntity>

    @Query("SELECT * FROM videos ORDER BY dateAdded DESC")
    fun getAllVideos(): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC")
    fun getRecentlyPlayedVideos(): Flow<List<VideoEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertVideo(video: VideoEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertVideos(videos: List<VideoEntity>)

    @Query("SELECT uri FROM videos WHERE uri IN (:uris)")
    suspend fun getExistingVideoUris(uris: List<String>): List<String>

    @Transaction
    suspend fun insertVideosIfAbsent(videos: List<VideoEntity>): Int {
        val candidates = videos.distinctBy { it.uri }
        val existingUris = candidates.chunked(500)
            .flatMap { batch -> getExistingVideoUris(batch.map { it.uri }) }.toHashSet()
        val newVideos = candidates.filterNot { it.uri in existingUris }
        if (newVideos.isNotEmpty()) insertVideos(newVideos)
        return newVideos.size
    }

    @Delete
    suspend fun deleteVideo(video: VideoEntity)

    @Query("DELETE FROM videos WHERE id IN (:ids)")
    suspend fun deleteVideosByIds(ids: List<Long>)

    @Query("DELETE FROM videos WHERE id IN (:ids) AND uri IN (:uris)")
    suspend fun deleteVideosBySources(ids: List<Long>, uris: List<String>): Int

    @Query("UPDATE videos SET uri = :newUri, title = :name WHERE uri = :oldUri")
    suspend fun renameSource(oldUri: String, newUri: String, name: String): Int

    @Query("UPDATE videos SET folderId = :targetFolderId WHERE id IN (:ids) AND folderId != :targetFolderId AND EXISTS (SELECT 1 FROM folders WHERE id = :targetFolderId)")
    suspend fun moveVideosByIds(ids: List<Long>, targetFolderId: Long): Int

    @Query("UPDATE videos SET lastPlayedAt = :playedAt WHERE id = :videoId")
    suspend fun updateLastPlayedAt(videoId: Long, playedAt: Long)

    @Query("UPDATE videos SET playbackPosition = :position, duration = CASE WHEN :duration > 0 THEN :duration ELSE duration END WHERE uri = :uri AND (playbackPosition != :position OR (:duration > 0 AND duration != :duration))")
    suspend fun updatePlaybackProgress(uri: String, position: Long, duration: Long)

    @Query("SELECT * FROM videos WHERE uri = :uri LIMIT 1")
    suspend fun getVideoByUri(uri: String): VideoEntity?
}
