package com.example.isplayer.data.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class VideoThumbnailCacheKeyTest {
    @Test
    fun playbackPosterSharesTheLibraryThumbnailCache() {
        val thumbnail = VideoThumbnail("content://local/video.m3u8", "123:456:789")
        assertEquals(thumbnail.cacheKey, thumbnail.copy(cacheOnly = true).cacheKey)
    }

    @Test
    fun changedVideoStillInvalidatesItsCachedPoster() {
        val thumbnail = VideoThumbnail("content://local/video.m3u8", "123:456:789", cacheOnly = true)
        assertNotEquals(thumbnail.cacheKey, thumbnail.copy(signature = "124:456:790").cacheKey)
        assertNotEquals(thumbnail.cacheKey, thumbnail.copy(uri = "content://local/other.m3u8").cacheKey)
    }
}
