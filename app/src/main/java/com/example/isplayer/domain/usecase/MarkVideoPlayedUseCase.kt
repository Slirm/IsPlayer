package com.example.isplayer.domain.usecase

import com.example.isplayer.domain.repository.VideoRepository
import javax.inject.Inject

class MarkVideoPlayedUseCase @Inject constructor(
    private val repository: VideoRepository
) {
    suspend operator fun invoke(videoId: Long, playedAt: Long = System.currentTimeMillis()) {
        repository.markVideoPlayed(videoId, playedAt)
    }
}
