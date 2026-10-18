package com.example.isplayer.domain.usecase

import com.example.isplayer.domain.model.DeleteFolderResult
import com.example.isplayer.domain.model.Folder
import com.example.isplayer.domain.repository.VideoRepository
import javax.inject.Inject

class DeleteFolderUseCase @Inject constructor(
    private val repository: VideoRepository
) {
    suspend operator fun invoke(folder: Folder): DeleteFolderResult {
        if (folder.isDefault) {
            return DeleteFolderResult(deleted = false, deletedVideos = 0, failedVideos = 0)
        }
        return repository.deleteFolder(folder.id)
    }
}
