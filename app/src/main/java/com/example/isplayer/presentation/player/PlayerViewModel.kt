package com.example.isplayer.presentation.player

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.isplayer.domain.model.LocalVideo
import com.example.isplayer.domain.usecase.GetVideosUseCase
import com.example.isplayer.domain.usecase.MarkVideoPlayedUseCase
import com.example.isplayer.domain.usecase.PlaybackProgressUseCase
import kotlinx.coroutines.CancellationException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val getVideosUseCase: GetVideosUseCase,
    private val markVideoPlayedUseCase: MarkVideoPlayedUseCase,
    private val playbackProgressUseCase: PlaybackProgressUseCase,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val _playlist = MutableStateFlow<List<LocalVideo>>(emptyList())
    val playlist: StateFlow<List<LocalVideo>> = _playlist.asStateFlow()
    private val progressMutex = Mutex()
    private var lastSavedProgress: Triple<String, Long, Long>? = null

    init {
        val folderId = savedStateHandle.get<String>("folderId")?.toLongOrNull() ?: 1L
        getVideosUseCase(folderId)
            .onEach { videos ->
                _playlist.value = videos
            }
            .catch { e ->
                // Handle error
            }
            .launchIn(viewModelScope)
    }

    fun markVideoPlayed(videoUri: String) {
        val video = _playlist.value.firstOrNull { it.uri == videoUri } ?: return
        viewModelScope.launch {
            markVideoPlayedUseCase(video.id)
        }
    }

    suspend fun restorePlaybackPosition(uri: String): Long {
        return try {
            progressMutex.withLock { playbackProgressUseCase.getResumePosition(uri) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("PlayerViewModel", "Failed to restore playback progress", e)
            0L
        }
    }

    suspend fun savePlaybackProgress(uri: String, position: Long, duration: Long) {
        try {
            progressMutex.withLock {
                val progress = Triple(uri, position, duration)
                if (progress != lastSavedProgress) {
                    playbackProgressUseCase.save(uri, position, duration)
                    lastSavedProgress = progress
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("PlayerViewModel", "Failed to save playback progress", e)
        }
    }

    fun recordPlaybackProgress(uri: String, position: Long, duration: Long) {
        viewModelScope.launch { savePlaybackProgress(uri, position, duration) }
    }
}
