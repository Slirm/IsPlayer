package com.example.isplayer.domain.model

data class VideoFileInfo(
    val name: String,
    val totalSize: Long?,
    val location: String,
    val format: String,
    val warning: String? = null
)
