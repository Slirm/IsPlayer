package com.example.isplayer.data.storage

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VideoFileNameTest {
    @Test
    fun preservesOriginalExtensionWhenOnlyBaseNameIsEntered() {
        assertEquals("新名称.MP4", VideoFileName.rename("旧名称.MP4", " 新名称 "))
    }

    @Test
    fun matchingTypedExtensionIsNotDuplicatedAndKeepsOriginalCase() {
        assertEquals("新名称.M3U8", VideoFileName.rename("原始.M3U8", "新名称.m3u8"))
    }

    @Test
    fun baseNameMayContainDotsAndDifferentExtensionText() {
        assertEquals("episode.02.mkv.mp4", VideoFileName.rename("old.mp4", "episode.02.mkv"))
    }

    @Test
    fun extensionlessSourceStaysExtensionless() {
        assertEquals("新名称", VideoFileName.rename("原始", "新名称"))
    }

    @Test
    fun rejectsBlankTraversalSeparatorsAndControlCharacters() {
        listOf("", "   ", ".", "..", "../movie", "movie/clip", "movie\\clip", "a\u0000b", "a\nb")
            .forEach { name ->
                assertThrows(IOException::class.java) { VideoFileName.rename("old.mp4", name) }
            }
    }

    @Test
    fun rejectsAnExtensionWithoutABaseName() {
        assertThrows(IOException::class.java) { VideoFileName.rename("old.mp4", ".mp4") }
    }
}
