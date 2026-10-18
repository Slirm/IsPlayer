package com.example.isplayer.data.storage

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalHlsPathsTest {
    @Test
    fun qqBrowserAbsolutePathMapsToGrantedPrimaryVolume() {
        val expected = LocalHlsPaths.document("primary:Download/QQBrowser/视频/.缓存/0.ts")
        assertEquals(expected, LocalHlsPaths.storage("/storage/emulated/11/Download/QQBrowser/视频/.缓存/0.ts"))
        assertEquals(expected, LocalHlsPaths.storage("/sdcard/Download/QQBrowser/视频/.缓存/0.ts"))
    }

    @Test
    fun decodedChineseSpacesAndLiteralPercentArePreserved() {
        val path = "Download/视频 100%/片段%20.ts"
        assertEquals(LocalHlsPaths.document("primary:$path"), LocalHlsPaths.storage("/storage/emulated/0/$path"))
    }

    @Test
    fun removableStorageKeepsItsVolume() {
        assertEquals(
            LocalHlsPaths.document("1234-ABCD:Movies/0.ts"),
            LocalHlsPaths.storage("/storage/1234-ABCD/Movies/0.ts")
        )
    }

    @Test
    fun containmentChecksWholePathSegmentsAndVolume() {
        val root = LocalHlsPaths.document("primary:Download/视频")
        assertTrue(LocalHlsPaths.contains(root, LocalHlsPaths.document("primary:Download/视频/.缓存/0.ts")))
        assertFalse(LocalHlsPaths.contains(root, LocalHlsPaths.document("primary:Download/视频2/0.ts")))
        assertFalse(LocalHlsPaths.contains(root, LocalHlsPaths.document("1234-ABCD:Download/视频/0.ts")))
    }

    @Test
    fun relativeDotSegmentsStayInsideGrant() {
        val root = LocalHlsPaths.document("primary:Download/视频")
        val base = LocalHlsPaths.document("primary:Download/视频/playlists/main.m3u8")
        assertEquals(
            LocalHlsPaths.document("primary:Download/视频/.缓存/0.ts"),
            LocalHlsPaths.relative(base, "../.缓存/./0.ts", listOf(root))
        )
    }

    @Test(expected = IOException::class)
    fun relativeTraversalCannotEscapeGrantedFolder() {
        val root = LocalHlsPaths.document("primary:Download/视频")
        LocalHlsPaths.relative(LocalHlsPaths.document("primary:Download/视频/main.m3u8"), "../secret.key", listOf(root))
    }

    @Test
    fun nestedGrantDoesNotHideAccessFromParentGrant() {
        val parent = LocalHlsPaths.document("primary:Download/视频")
        val nested = LocalHlsPaths.document("primary:Download/视频/playlists")
        val base = LocalHlsPaths.document("primary:Download/视频/playlists/main.m3u8")
        assertEquals(
            LocalHlsPaths.document("primary:Download/视频/0.ts"),
            LocalHlsPaths.relative(base, "../0.ts", listOf(nested, parent))
        )
    }
}
