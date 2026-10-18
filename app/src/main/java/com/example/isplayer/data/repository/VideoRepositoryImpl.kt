package com.example.isplayer.data.repository

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.isplayer.data.local.dao.FolderDao
import com.example.isplayer.data.local.dao.VideoDao
import com.example.isplayer.data.local.entity.FolderEntity
import com.example.isplayer.data.local.entity.toDomain
import com.example.isplayer.data.local.entity.toEntity
import com.example.isplayer.domain.model.DeleteFolderResult
import com.example.isplayer.domain.model.DeleteVideosResult
import com.example.isplayer.domain.model.Folder
import com.example.isplayer.domain.model.LocalVideo
import com.example.isplayer.domain.repository.VideoRepository
import com.example.isplayer.utils.VideoMetadataUtils
import com.example.isplayer.data.storage.VideoSourceRenamer
import java.io.IOException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class VideoRepositoryImpl(
    private val videoDao: VideoDao,
    private val folderDao: FolderDao,
    private val context: Context
) : VideoRepository {

    override fun getAllVideos(): Flow<List<LocalVideo>> {
        return videoDao.getAllVideos().map { entities ->
            entities.map { it.toDomain() }
        }.flowOn(Dispatchers.Default)
    }

    override fun getVideosByFolder(folderId: Long): Flow<List<LocalVideo>> {
        return videoDao.getVideosByFolder(folderId).map { entities ->
            entities.map { it.toDomain() }
        }.flowOn(Dispatchers.Default)
    }

    override fun getRecentlyPlayedVideos(): Flow<List<LocalVideo>> {
        return videoDao.getRecentlyPlayedVideos().map { entities ->
            entities.map { it.toDomain() }
        }.flowOn(Dispatchers.Default)
    }

    override suspend fun addVideo(video: LocalVideo) {
        withContext(Dispatchers.IO) {
            videoDao.insertVideo(video.toEntity())
        }
    }

    override suspend fun addVideosIfAbsent(videos: List<LocalVideo>): Int = withContext(Dispatchers.IO) {
        videos.chunked(100).sumOf { batch -> videoDao.insertVideosIfAbsent(batch.map { it.toEntity() }) }
    }

    override suspend fun getExistingVideoUris(uris: List<String>): Set<String> = withContext(Dispatchers.IO) {
        uris.chunked(500).flatMap { videoDao.getExistingVideoUris(it) }.toSet()
    }

    override suspend fun removeVideo(video: LocalVideo) {
        withContext(Dispatchers.IO) {
            videoDao.deleteVideo(video.toEntity())
        }
    }

    override suspend fun deleteVideos(videos: List<LocalVideo>, deleteSourceFiles: Boolean): DeleteVideosResult {
        return withContext(Dispatchers.IO) {
            val deletedIds = mutableListOf<Long>()
            var failedCount = 0

            videos.forEach { video ->
                if (!deleteSourceFiles || deletePhysicalVideo(video.uri)) {
                    deletedIds += video.id
                } else {
                    failedCount++
                }
            }

            val sources = videos.associateBy { it.id }
            val removed = deletedIds.chunked(400).sumOf { ids ->
                // A sync started before renaming must not delete the video's updated record.
                videoDao.deleteVideosBySources(ids, ids.mapNotNull { sources[it]?.uri })
            }
            DeleteVideosResult(deletedCount = removed, failedCount = failedCount + deletedIds.size - removed)
        }
    }

    override suspend fun markVideoPlayed(videoId: Long, playedAt: Long) {
        withContext(Dispatchers.IO) {
            videoDao.updateLastPlayedAt(videoId, playedAt)
        }
    }

    override suspend fun moveVideos(videoIds: List<Long>, targetFolderId: Long): Int {
        return withContext(Dispatchers.IO) {
            requireNotNull(folderDao.getFolderById(targetFolderId)) { "目标文件夹已不存在，请重新选择" }
            videoDao.moveVideosByIds(videoIds, targetFolderId)
        }
    }

    override suspend fun renameVideo(video: LocalVideo, name: String) = withContext(Dispatchers.IO) {
        val current = videoDao.getVideoByUri(video.uri) ?: throw IOException("视频记录已变化，请重新选择")
        val renamer = VideoSourceRenamer(context)
        val oldName = renamer.currentName(video.uri)
        currentCoroutineContext().ensureActive()
        // Once the source changes, finish updating its URI even if the dialog leaves composition.
        withContext(NonCancellable) {
            val renamed = renamer.rename(video.uri, name)
            try {
                if (videoDao.renameSource(video.uri, renamed.uri, renamed.name) == 0) {
                    videoDao.insertVideo(current.copy(uri = renamed.uri, title = renamed.name))
                }
            } catch (error: Exception) {
                try {
                    val restored = renamer.rename(renamed.uri, oldName)
                    videoDao.renameSource(renamed.uri, restored.uri, restored.name)
                    videoDao.renameSource(video.uri, restored.uri, restored.name)
                } catch (rollback: Exception) {
                    error.addSuppressed(rollback)
                    throw IOException("源文件已改名为“${renamed.name}”，应用记录更新失败，请重新导入该文件", error)
                }
                throw IOException("重命名未完成，已恢复原文件名，请重试", error)
            }
        }
    }

    override suspend fun updatePlaybackProgress(uri: String, position: Long, duration: Long) {
        withContext(Dispatchers.IO) {
            videoDao.updatePlaybackProgress(uri, position, duration)
        }
    }

    override suspend fun getVideoByUri(uri: String): LocalVideo? {
        return withContext(Dispatchers.IO) {
            videoDao.getVideoByUri(uri)?.toDomain()
        }
    }

    override fun getAllFolders(): Flow<List<Folder>> {
        return folderDao.getAllFolders().map { entities ->
            entities.map { it.toDomain() }
        }.flowOn(Dispatchers.Default)
    }

    override suspend fun addFolder(name: String): Long {
        return withContext(Dispatchers.IO) {
            val existing = folderDao.getFolderByName(name)
            if (existing != null) {
                existing.id
            } else {
                folderDao.insertFolder(FolderEntity(name = name))
            }
        }
    }

    override suspend fun renameFolder(folderId: Long, name: String) {
        withContext(Dispatchers.IO) {
            folderDao.renameFolder(folderId, name)
        }
    }

    override suspend fun deleteFolder(folderId: Long): DeleteFolderResult {
        return withContext(Dispatchers.IO) {
            val folder = folderDao.getFolderById(folderId)
            if (folder == null || folder.isDefault) {
                return@withContext DeleteFolderResult(deleted = false, deletedVideos = 0, failedVideos = 0)
            }

            val videos = videoDao.getVideoListByFolder(folderId).map { it.toDomain() }
            val result = deleteVideos(videos, deleteSourceFiles = true)
            if (result.failedCount > 0) {
                DeleteFolderResult(
                    deleted = false,
                    deletedVideos = result.deletedCount,
                    failedVideos = result.failedCount
                )
            } else {
                folderDao.deleteFolder(folderId)
                DeleteFolderResult(
                    deleted = true,
                    deletedVideos = result.deletedCount,
                    failedVideos = 0
                )
            }
        }
    }

    override suspend fun getDefaultFolder(): Folder? {
        return withContext(Dispatchers.IO) {
            folderDao.getDefaultFolder()?.toDomain()
        }
    }

    private fun deletePhysicalVideo(uriString: String): Boolean {
        if (uriString.startsWith("file:///android_asset/")) {
            return false
        }

        return try {
            val uri = Uri.parse(uriString)
            when (uri.scheme) {
                "content" -> {
                    val documentDeleted = try {
                        DocumentFile.fromSingleUri(context, uri)?.delete() == true
                    } catch (e: Exception) {
                        false
                    }
                    documentDeleted || context.contentResolver.delete(uri, null, null) > 0
                }
                "file" -> {
                    val path = uri.path ?: return false
                    java.io.File(path).delete()
                }
                else -> false
            }
        } catch (e: Exception) {
            false
        }
    }

    //扫描默认文件夹
    override suspend fun scanDefaultFolder() {
        withContext(Dispatchers.IO) {
            // 确保首页（默认文件夹）存在
            var defaultFolder = folderDao.getDefaultFolder()
            if (defaultFolder == null) {
                folderDao.insertFolder(FolderEntity(name = "首页", isDefault = true))
                defaultFolder = folderDao.getFolderByName("首页")
            }
            val defaultFolderId = defaultFolder?.id ?: 1L

            // 我们以系统标准的 "Movies" 文件夹和 "DCIM" (相机拍摄视频) 为默认加载目录
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT
            )
            
            // Limit to Movies and DCIM folder
            val selection = "${MediaStore.Video.Media.DATA} LIKE ? OR ${MediaStore.Video.Media.DATA} LIKE ?"
            val selectionArgs = arrayOf("%Movies%", "%DCIM%")

            var count = 0
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val durationColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val widthColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val heightColumn = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val batch = ArrayList<LocalVideo>(100)
                
                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    count++
                    val id = cursor.getLong(idColumn)
                    val name = cursor.getString(nameColumn)
                    val size = cursor.getLong(sizeColumn)
                    val duration = cursor.getLong(durationColumn)
                    val contentUri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id.toString())

                    batch.add(LocalVideo(
                        folderId = defaultFolderId,
                        uri = contentUri.toString(),
                        title = name ?: "Unknown Video",
                        duration = duration,
                        size = size,
                        dateAdded = System.currentTimeMillis(),
                        width = cursor.getInt(widthColumn),
                        height = cursor.getInt(heightColumn)
                    ))
                    if (batch.size == 100) {
                        addVideosIfAbsent(batch)
                        batch.clear()
                    }
                }
                addVideosIfAbsent(batch)
            }

            // 如果手机里真的一部视频都没有，我们自动扫描 assets 文件夹下的所有视频并加载进来
            if (count == 0) {
                try {
                    val assetsFiles = context.assets.list("") ?: emptyArray()
                    val videoExtensions = listOf("mp4", "mkv", "avi", "webm", "ts")
                    val videoAssets = assetsFiles.filter {
                        it.substringAfterLast('.', "").lowercase() in videoExtensions
                    }
                    val existingUris = getExistingVideoUris(videoAssets.map { "file:///android_asset/$it" })
                    val batch = ArrayList<LocalVideo>(100)
                    
                    for (fileName in videoAssets) {
                        currentCoroutineContext().ensureActive()
                        val assetUri = "file:///android_asset/$fileName"
                        if (assetUri in existingUris) continue
                        val video = VideoMetadataUtils.extractVideoMetadata(context, Uri.parse(assetUri), 0, fileName)
                        batch.add(video.copy(folderId = defaultFolderId, title = fileName))
                        if (batch.size == 100) {
                            addVideosIfAbsent(batch)
                            batch.clear()
                        }
                    }
                    addVideosIfAbsent(batch)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }
}
