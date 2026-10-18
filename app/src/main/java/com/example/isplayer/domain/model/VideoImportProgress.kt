package com.example.isplayer.domain.model

data class VideoImportProgress(val processedCount: Int = 0, val totalCount: Int? = null) {
    val fraction: Float?
        get() = totalCount?.let { total ->
            if (total == 0) 0f else (processedCount.toFloat() / total).coerceIn(0f, 1f)
        }
}
