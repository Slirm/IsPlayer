package com.example.isplayer.data.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoCacheDirectoryTest {
    @Test
    fun identifiesQqBrowserCacheDirectories() {
        assertTrue(isVideoCacheDirectory(".0f7d0e5575cbe3f7617c140af10fbd8a"))
        assertTrue(isVideoCacheDirectory(".0F7D0E5575CBE3F7617C140AF10FBD8A"))
    }

    @Test
    fun preservesOtherVideoDirectories() {
        listOf("视频", ".我的视频", ".", "", "0f7d0e5575cbe3f7617c140af10fbd8a",
            ".0f7d0e5575cbe3f7617c140af10fbd8a.m3u8", ".0f7d0e5575cbe3f7617c140af10fbd8z"
        ).forEach { assertFalse(it, isVideoCacheDirectory(it)) }
    }

    @Test
    fun hiddenCacheResourcesRemainResolvableFromPlaylist() {
        val root = LocalHlsPaths.document("primary:Download/QQBrowser/视频")
        val cacheName = ".0f7d0e5575cbe3f7617c140af10fbd8a"
        assertTrue(isVideoCacheDirectory(cacheName))
        for (resource in listOf("0.ts", "0.key", "child.m3u8")) {
            assertEquals(
                LocalHlsPaths.document("primary:Download/QQBrowser/视频/$cacheName/$resource"),
                LocalHlsPaths.relative(
                    LocalHlsPaths.document("primary:Download/QQBrowser/视频/main.m3u8"),
                    "$cacheName/$resource", listOf(root)
                )
            )
        }
    }
}
