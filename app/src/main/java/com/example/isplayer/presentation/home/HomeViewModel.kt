package com.example.isplayer.presentation.home

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope

import com.example.isplayer.domain.model.Folder
import com.example.isplayer.domain.model.LocalVideo
import com.example.isplayer.domain.model.VideoImportProgress
import com.example.isplayer.domain.usecase.AddFolderUseCase
import com.example.isplayer.domain.usecase.DeleteFolderUseCase
import com.example.isplayer.domain.usecase.DeleteVideosUseCase
import com.example.isplayer.domain.usecase.GetFoldersUseCase
import com.example.isplayer.domain.usecase.GetVideosUseCase
import com.example.isplayer.domain.usecase.ImportVideoUseCase
import com.example.isplayer.domain.usecase.ImportFoldersUseCase
import com.example.isplayer.domain.usecase.MoveVideosUseCase
import com.example.isplayer.domain.usecase.RenameFolderUseCase
import com.example.isplayer.domain.usecase.RenameVideoUseCase
import com.example.isplayer.domain.usecase.ScanDefaultFolderUseCase
import com.example.isplayer.domain.usecase.SyncVideosUseCase
import com.example.isplayer.utils.VideoMetadataUtils
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SortOrder {
    NAME, DATE_ADDED, DURATION
}

data class HomeUiState(
    val folders: List<Folder> = emptyList(),
    val currentFolderId: Long = 1L,
    val videos: List<LocalVideo> = emptyList(),
    val selectedVideoIds: Set<Long> = emptySet(),
    val isLoading: Boolean = false,
    val importProgress: VideoImportProgress? = null,
    val error: String? = null,
    val userMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val getVideosUseCase: GetVideosUseCase,
    private val getFoldersUseCase: GetFoldersUseCase,
    private val addFolderUseCase: AddFolderUseCase,
    private val renameFolderUseCase: RenameFolderUseCase,
    private val renameVideoUseCase: RenameVideoUseCase,
    private val deleteFolderUseCase: DeleteFolderUseCase,
    private val importVideoUseCase: ImportVideoUseCase,
    private val importFoldersUseCase: ImportFoldersUseCase,
    private val deleteVideosUseCase: DeleteVideosUseCase,
    private val moveVideosUseCase: MoveVideosUseCase,
    private val scanDefaultFolderUseCase: ScanDefaultFolderUseCase,
    private val syncVideosUseCase: SyncVideosUseCase,
    @ApplicationContext private val context: Context
) : ViewModel() {

    private val displayPreferences = context.getSharedPreferences("home_display", Context.MODE_PRIVATE)
    private val savedSortOrder = displayPreferences.getString("sort_order", null)

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery = _searchQuery.asStateFlow()
    
    private val _currentFolderId = MutableStateFlow(1L)
    private val _screenActive = MutableStateFlow(false)
    
    private val _sortOrder = MutableStateFlow(
        SortOrder.entries.firstOrNull { it.name == savedSortOrder } ?: SortOrder.DATE_ADDED
    )
    val sortOrder = _sortOrder.asStateFlow()

    private val _isGridView = MutableStateFlow(displayPreferences.getBoolean("grid_view", false))
    val isGridView = _isGridView.asStateFlow()

    init {
        viewModelScope.launch {
            // 确保应用第一次启动时，存在默认的"首页"文件夹
            try {
                addFolderUseCase("首页")
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        observeFolders()
        observeVideos()
    }

    fun syncVideos() {
        viewModelScope.launch {
            try {
                syncVideosUseCase()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun setScreenActive(active: Boolean) {
        _screenActive.value = active
    }

    private fun observeFolders() {
        _screenActive.flatMapLatest { active ->
            if (active) getFoldersUseCase() else emptyFlow()
        }
            .onEach { folders ->
                _uiState.update { it.copy(folders = folders) }
                if (folders.isNotEmpty() && !folders.any { it.id == _currentFolderId.value }) {
                    selectFolder(folders.first().id)
                }
            }
            .launchIn(viewModelScope)
    }

    private fun observeVideos() {
        _screenActive.flatMapLatest { active ->
            if (!active) return@flatMapLatest emptyFlow()
            combine(
                _currentFolderId.flatMapLatest { folderId -> getVideosUseCase(folderId) },
                _searchQuery,
                _sortOrder
            ) { videos, query, sortOrder ->
                val filtered = if (query.isBlank()) videos else {
                    videos.filter { it.title.contains(query, ignoreCase = true) }
                }
                when (sortOrder) {
                    SortOrder.NAME -> filtered.sortedBy { it.title }
                    SortOrder.DATE_ADDED -> filtered
                    SortOrder.DURATION -> filtered.sortedByDescending { it.duration }
                }
            }
        }
        .flowOn(Dispatchers.Default)
        .distinctUntilChanged()
        .onEach { filteredAndSortedVideos ->
            _uiState.update { it.copy(videos = filteredAndSortedVideos, isLoading = it.importProgress != null) }
        }
        .catch { e ->
            _uiState.update { it.copy(error = e.message ?: "Unknown Error", isLoading = it.importProgress != null) }
        }
        .launchIn(viewModelScope)
    }

    fun selectFolder(folderId: Long) {
        _currentFolderId.value = folderId
        _uiState.update { it.copy(currentFolderId = folderId) }
    }

    fun addNewFolder(name: String) {
        viewModelScope.launch {
            try {
                val id = addFolderUseCase(name)
                selectFolder(id)
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    fun renameFolder(folder: Folder, name: String) {
        viewModelScope.launch {
            try {
                renameFolderUseCase(folder, name)
                _uiState.update { it.copy(userMessage = "文件夹已重命名") }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            }
        }
    }

    suspend fun createMoveFolder(name: String): Long {
        require(name.isNotBlank()) { "请输入文件夹名称" }
        val id = addFolderUseCase(name.trim())
        require(id != _currentFolderId.value) { "视频已在此文件夹，请选择其他名称" }
        return id
    }

    suspend fun renameVideo(video: LocalVideo, name: String) {
        renameVideoUseCase(video, name)
        _uiState.update { it.copy(userMessage = "视频及源文件已重命名") }
    }

    fun deleteFolder(folder: Folder) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val result = deleteFolderUseCase(folder)
                val message = when {
                    folder.isDefault -> "默认文件夹不能删除"
                    result.deleted -> "已删除文件夹，删除 ${result.deletedVideos} 个视频"
                    result.failedVideos > 0 -> "有 ${result.failedVideos} 个视频删除失败，文件夹已保留"
                    else -> "文件夹未删除"
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        selectedVideoIds = emptySet(),
                        userMessage = message
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message, isLoading = false) }
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun onSortOrderChange(order: SortOrder) {
        _sortOrder.value = order
        displayPreferences.edit().putString("sort_order", order.name).apply()
    }

    fun onGridViewChange(isGridView: Boolean) {
        _isGridView.value = isGridView
        displayPreferences.edit().putBoolean("grid_view", isGridView).apply()
    }

    fun enterSelection(videoId: Long) {
        _uiState.update { it.copy(selectedVideoIds = setOf(videoId)) }
    }

    fun toggleVideoSelection(videoId: Long) {
        _uiState.update { state ->
            val nextSelection = if (videoId in state.selectedVideoIds) {
                state.selectedVideoIds - videoId
            } else {
                state.selectedVideoIds + videoId
            }
            state.copy(selectedVideoIds = nextSelection)
        }
    }

    fun clearVideoSelection() {
        _uiState.update { it.copy(selectedVideoIds = emptySet()) }
    }

    fun deleteVideo(video: LocalVideo) {
        deleteVideos(listOf(video))
    }

    fun deleteSelectedVideos(deleteSourceFiles: Boolean = false) {
        val selected = _uiState.value.videos.filter { it.id in _uiState.value.selectedVideoIds }
        deleteVideos(selected, deleteSourceFiles)
    }

    fun moveSelectedVideos(targetFolderId: Long) {
        val state = _uiState.value
        val selectedIds = state.videos.filter { it.id in state.selectedVideoIds }.map { it.id }
        if (selectedIds.isEmpty() || state.isLoading) return
        val targetName = state.folders.firstOrNull { it.id == targetFolderId }?.name ?: "目标文件夹"
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val moved = moveVideosUseCase(selectedIds, targetFolderId)
                _uiState.update {
                    it.copy(
                        selectedVideoIds = emptySet(),
                        isLoading = false,
                        userMessage = if (moved > 0) "已将 $moved 个视频移动到“$targetName”"
                            else "未找到可移动的视频，请重新选择"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, userMessage = e.message ?: "移动失败，请重试") }
            }
        }
    }

    private fun deleteVideos(videos: List<LocalVideo>, deleteSourceFiles: Boolean = false) {
        if (videos.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val result = deleteVideosUseCase(videos, deleteSourceFiles)
                val message = when {
                    !deleteSourceFiles -> "已从应用中移除 ${result.deletedCount} 个视频，源文件已保留"
                    result.failedCount > 0 -> "已删除 ${result.deletedCount} 个视频，${result.failedCount} 个源文件删除失败，已保留在列表中"
                    else -> "已删除 ${result.deletedCount} 个视频及源文件"
                }
                _uiState.update {
                    it.copy(
                        selectedVideoIds = emptySet(),
                        isLoading = false,
                        userMessage = message
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message, isLoading = false) }
            }
        }
    }

    fun consumeUserMessage() {
        _uiState.update { it.copy(userMessage = null) }
    }

    fun scanDefaultFolder() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                scanDefaultFolderUseCase()
                _uiState.update { it.copy(isLoading = false) } // 确保扫描成功后取消加载状态
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message, isLoading = false) }
            }
        }
    }

    fun importVideo(uri: Uri) {
        if (_uiState.value.importProgress != null) return
        val targetFolderId = _currentFolderId.value
        _uiState.update { it.copy(isLoading = true, error = null, importProgress = VideoImportProgress(0, 1)) }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                // Get video metadata and import it
                val fileInfo = getFileInfo(uri)
                Log.d("VideoImport", "Single file imported: uri=$uri, name=${fileInfo.first}, size=${fileInfo.second}")
                val video = VideoMetadataUtils.extractVideoMetadata(context, uri, fileInfo.second, fileInfo.first)
                val videoWithFolder = video.copy(folderId = targetFolderId)
                importVideoUseCase(videoWithFolder)
                _uiState.update { it.copy(importProgress = VideoImportProgress(1, 1)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isLoading = false, importProgress = null) }
            }
        }
    }

    fun importVideosFromFolders(sourceUris: List<Uri>, targetFolderId: Long) {
        if (sourceUris.isEmpty() || _uiState.value.importProgress != null) return
        _uiState.update { it.copy(isLoading = true, error = null, importProgress = VideoImportProgress()) }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val result = importFoldersUseCase(sourceUris, targetFolderId) { progress ->
                    _uiState.update { it.copy(importProgress = progress) }
                }
                _uiState.update {
                    it.copy(userMessage = if (result.failedCount > 0) {
                        "已导入 ${result.importedCount} 个视频，${result.failedCount} 个导入失败。" +
                            (result.failureMessage ?: "请检查文件和文件夹授权。")
                    } else "已导入 ${result.importedCount} 个视频")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message) }
            } finally {
                _uiState.update { it.copy(isLoading = false, importProgress = null) }
                // switch to target folder to see the imported videos
                selectFolder(targetFolderId)
            }
        }
    }

    private fun getFileInfo(uri: Uri): Pair<String, Long> {
        var name = "Unknown Video"
        var size = 0L
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (nameIndex != -1) {
                        name = cursor.getString(nameIndex)
                    }
                    val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (sizeIndex != -1) {
                        size = cursor.getLong(sizeIndex)
                    }
                }
            }
        }
        if (name == "Unknown Video") {
            name = uri.path?.substringAfterLast('/') ?: name
        }
        return Pair(name, size)
    }
}
