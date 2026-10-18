package com.example.isplayer.domain.usecase

import com.example.isplayer.domain.model.Folder
import com.example.isplayer.domain.repository.VideoRepository
import javax.inject.Inject

class RenameFolderUseCase @Inject constructor(
    private val repository: VideoRepository
) {
    suspend operator fun invoke(folder: Folder, name: String) {
        if (!folder.isDefault && name.isNotBlank()) {
            repository.renameFolder(folder.id, name.trim())
        }
    }
}
