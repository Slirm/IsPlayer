package com.example.isplayer.domain.model

data class DeleteVideosResult(
    val deletedCount: Int,
    val failedCount: Int
)

data class DeleteFolderResult(
    val deleted: Boolean,
    val deletedVideos: Int,
    val failedVideos: Int
)
