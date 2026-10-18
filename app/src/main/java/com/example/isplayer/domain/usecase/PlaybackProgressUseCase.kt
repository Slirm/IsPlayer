package com.example.isplayer.domain.usecase

import com.example.isplayer.domain.repository.VideoRepository
import javax.inject.Inject

class PlaybackProgressUseCase @Inject constructor(
    private val repository: VideoRepository
) {
    suspend fun save(uri: String, position: Long, duration: Long) {
        val validDuration = duration.coerceAtLeast(0)
        val validPosition = if (validDuration > 0) position.coerceIn(0, validDuration)
            else position.coerceAtLeast(0)
        repository.updatePlaybackProgress(uri, validPosition, validDuration)
    }

    suspend fun getResumePosition(uri: String): Long {
        val video = repository.getVideoByUri(uri) ?: return 0
        return if (video.duration > 0 && video.playbackPosition >= video.duration) 0
            else video.playbackPosition.coerceAtLeast(0)
    }
}
