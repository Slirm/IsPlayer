package com.example.isplayer.data.storage

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LocalHlsPlaylistTest {
    @Test
    fun parsesQqBrowserShapedEncryptedPlaylistWithBom() {
        val text = encryptedPlaylist()

        assertEquals(HlsPlaylistInfo(14330, false), LocalHlsPlaylist.parse("\uFEFF$text"))
    }

    @Test
    fun rewritesChineseAbsolutePathsAndKeyWithoutChangingPlaybackTags() {
        val references = mutableListOf<String>()
        val rewritten = LocalHlsPlaylist.rewrite(encryptedPlaylist()) { uri ->
            references += uri
            "content://local/${references.size}"
        }

        assertEquals(4, references.size)
        assertEquals("file:///storage/emulated/11/Download/QQBrowser/测试缓存/.cache/0.key", references.first())
        assertEquals("file:///storage/emulated/11/Download/QQBrowser/测试缓存/.cache/2.ts", references.last())
        assertTrue(rewritten.contains("#EXT-X-KEY:METHOD=AES-128,URI=\"content://local/1\",IV=0x00000000000000000000000000000007"))
        assertTrue(rewritten.contains("#EXT-X-MEDIA-SEQUENCE:7"))
        assertTrue(rewritten.contains("#EXT-X-BYTERANGE:800@0"))
        assertTrue(rewritten.endsWith("#EXT-X-ENDLIST"))
        assertEquals(HlsPlaylistInfo(14330, false), LocalHlsPlaylist.parse(rewritten))
    }

    @Test
    fun rewritesMasterAndInitializationUrisWithQuotedCommas() {
        val text = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="中文,配音",URI="音频,列表.m3u8"
            #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=100,URI="预览.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=300000,AUDIO="audio"
            子目录/视频.m3u8
        """.trimIndent()
        val references = mutableListOf<String>()

        val rewritten = LocalHlsPlaylist.rewrite(text) { references += it; "resolved/$it" }

        assertEquals(HlsPlaylistInfo(0, true), LocalHlsPlaylist.parse(text))
        assertEquals(listOf("音频,列表.m3u8", "预览.m3u8", "子目录/视频.m3u8"), references)
        assertTrue(rewritten.contains("NAME=\"中文,配音\",URI=\"resolved/音频,列表.m3u8\""))
        val media = "#EXTM3U\n#EXT-X-MAP:URI=\"初始化.mp4\",BYTERANGE=\"100@0\"\n#EXTINF:1,\n分片.m4s"
        assertTrue(LocalHlsPlaylist.rewrite(media) { "resolved/$it" }
            .contains("#EXT-X-MAP:URI=\"resolved/初始化.mp4\",BYTERANGE=\"100@0\""))
    }

    @Test
    fun acceptsNoneAndIdentityAesKeysAndPreservesCrLf() {
        val text = "#EXTM3U\r\n#EXT-X-KEY:METHOD=AES-128,URI=\"0.key\",KEYFORMAT=\"identity\"\r\n#EXTINF:1,\r\n0.ts\r\n#EXT-X-KEY:METHOD=NONE\r\n#EXTINF:2,\r\n1.ts\r\n"

        val rewritten = LocalHlsPlaylist.rewrite(text) { "local/$it" }

        assertEquals(3000L, LocalHlsPlaylist.parse(rewritten).durationMs)
        assertFalse(rewritten.replace("\r\n", "").contains('\n'))
        assertTrue(rewritten.endsWith("\r\n"))
    }

    @Test
    fun preservesBomCommentsAndRoundsTotalDurationOnce() {
        val text = "\uFEFF#EXTM3U\n# 已下载的视频\n#EXTINF:0.0004,\n0.ts\n#EXTINF:0.0004,\n1.ts"

        val rewritten = LocalHlsPlaylist.rewrite(text) { "本地/$it" }

        assertTrue(rewritten.startsWith("\uFEFF#EXTM3U\n# 已下载的视频\n"))
        assertEquals(1L, LocalHlsPlaylist.parse(rewritten).durationMs)
    }

    @Test
    fun rejectsMissingHeaderEmptyMediaAndIncompleteEntries() {
        listOf("", "plain text", "#EXTM3U", "#EXTM3U\n#EXTINF:1,", "#EXTM3U\n0.ts",
            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=10").forEach { assertRejected(it) }
    }

    @Test
    fun rejectsInvalidOrOverflowingDurations() {
        listOf("NaN", "Infinity", "-1", "1e4", "", "99999999999999999999999999").forEach {
            assertRejected("#EXTM3U\n#EXTINF:$it,\n0.ts")
        }
        assertRejected("#EXTM3U\n#EXTINF:9223372036854775,\n0.ts\n#EXTINF:1,\n1.ts")
    }

    @Test
    fun rejectsUnsupportedEncryptionAndMalformedKeyUrisWithoutLeakingKeyText() {
        listOf(
            "METHOD=SAMPLE-AES,URI=\"secret.key\"",
            "METHOD=AES-128,URI=\"secret.key\",KEYFORMAT=\"com.example.drm\"",
            "METHOD=AES-128", "METHOD=AES-128,URI=\"\"", "METHOD=AES-128,URI=secret.key",
            "URI=\"secret.key\"", "METHOD=AES-128,URI=\"secret.key",
            "METHOD=AES-128,URI=\"secret\"\".key\"",
            "METHOD=AES-128,METHOD=SAMPLE-AES,URI=\"secret.key\""
        ).forEach { key ->
            val exception = assertRejected("#EXTM3U\n#EXT-X-KEY:$key\n#EXTINF:1,\n0.ts")
            assertFalse(exception.message.orEmpty().contains("secret"))
        }
        assertRejected("#EXTM3U\n#EXT-X-SESSION-KEY:METHOD=SAMPLE-AES,URI=\"key\"\n#EXT-X-I-FRAME-STREAM-INF:URI=\"i.m3u8\"")
    }

    @Test
    fun resolverCanRejectNetworkReferencesAndErrorsArePropagated() {
        val exception = try {
            LocalHlsPlaylist.rewrite("#EXTM3U\n#EXTINF:1,\nhttps://example.invalid/0.ts") {
                throw IOException("仅支持已授权的本地文件，请重新选择文件夹")
            }
            fail("Expected resolver error")
            error("Unreachable")
        } catch (e: IOException) { e }
        assertTrue(exception.message.orEmpty().contains("本地文件"))
    }

    private fun assertRejected(text: String): IOException {
        try {
            LocalHlsPlaylist.parse(text)
            fail("Expected invalid playlist to be rejected")
        } catch (e: IOException) {
            assertTrue(e.message.orEmpty().isNotBlank())
            return e
        }
        error("Unreachable")
    }

    private fun encryptedPlaylist() = """
        #EXTM3U
        #EXT-X-VERSION:3
        #EXT-X-TARGETDURATION:5
        #EXT-X-MEDIA-SEQUENCE:7
        #EXT-X-KEY:METHOD=AES-128,URI="file:///storage/emulated/11/Download/QQBrowser/测试缓存/.cache/0.key",IV=0x00000000000000000000000000000007
        #EXTINF:5.000,
        file:///storage/emulated/11/Download/QQBrowser/测试缓存/.cache/0.ts
        #EXTINF:5.000,
        #EXT-X-BYTERANGE:800@0
        file:///storage/emulated/11/Download/QQBrowser/测试缓存/.cache/1.ts
        #EXTINF:4.330,
        file:///storage/emulated/11/Download/QQBrowser/测试缓存/.cache/2.ts
        #EXT-X-ENDLIST
    """.trimIndent()
}
