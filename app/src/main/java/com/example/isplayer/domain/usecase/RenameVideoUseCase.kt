package com.example.isplayer.domain.usecase

import com.example.isplayer.domain.model.LocalVideo
import com.example.isplayer.domain.repository.VideoRepository
import javax.inject.Inject

class RenameVideoUseCase @Inject constructor(private val repository: VideoRepository) {
    suspend operator fun invoke(video: LocalVideo, name: String) {
        require(name.isNotBlank()) { "请输入视频名称" }
        repository.renameVideo(video, name.trim())
    }
}
