package com.example.isplayer.domain.usecase

import com.example.isplayer.domain.model.DeleteVideosResult
import com.example.isplayer.domain.model.LocalVideo
import com.example.isplayer.domain.repository.VideoRepository
import javax.inject.Inject

class DeleteVideosUseCase @Inject constructor(
    private val repository: VideoRepository
) {
    suspend operator fun invoke(videos: List<LocalVideo>, deleteSourceFiles: Boolean = false): DeleteVideosResult {
        return repository.deleteVideos(videos, deleteSourceFiles)
    }
}
