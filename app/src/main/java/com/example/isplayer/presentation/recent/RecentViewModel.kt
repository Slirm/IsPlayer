package com.example.isplayer.presentation.recent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.isplayer.domain.model.LocalVideo
import com.example.isplayer.domain.usecase.GetRecentlyPlayedVideosUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class RecentViewModel @Inject constructor(
    getRecentlyPlayedVideosUseCase: GetRecentlyPlayedVideosUseCase
) : ViewModel() {
    val videos: StateFlow<List<LocalVideo>> = getRecentlyPlayedVideosUseCase()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}
