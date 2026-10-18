package com.example.isplayer.presentation.home

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.isplayer.data.storage.BrowserEntry
import com.example.isplayer.ui.theme.IsPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FolderBrowserContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val folder = BrowserEntry(Uri.parse("content://browser.test/tree/root/document/child"), "电影", true)

    @Test
    fun permissionErrorDisablesImportAndAllowsAddingFolderAgain() {
        var requestedAuthorization = false
        compose.setContent {
            IsPlayerTheme {
                FolderBrowserContent(
                    state = FolderBrowserUiState(folder = folder, isLoading = false, error = "文件夹授权已失效，请重新添加文件夹"),
                    isInsideFolder = true,
                    onBack = {}, onShowRoots = {}, onAddFolder = { requestedAuthorization = true },
                    onEntryClick = {}, onImportFolder = {}, onRetry = {}
                )
            }
        }

        compose.onNodeWithText("导入当前文件夹").assertIsNotEnabled()
        compose.onNodeWithText("文件夹授权已失效，请重新添加文件夹").assertIsDisplayed()
        compose.onNodeWithText("添加文件夹").performClick()
        assertTrue(requestedAuthorization)
    }

    @Test
    fun selectingVideoAndImportingFolderHaveSeparateActions() {
        val video = BrowserEntry(Uri.parse("content://browser.test/tree/root/document/video"), "电影.mp4", false, 2_000_000)
        var selected: BrowserEntry? = null
        var folderImports = 0
        compose.setContent {
            IsPlayerTheme {
                FolderBrowserContent(
                    state = FolderBrowserUiState(folder = folder, entries = listOf(video), isLoading = false),
                    isInsideFolder = true,
                    onBack = {}, onShowRoots = {}, onAddFolder = {},
                    onEntryClick = { selected = it }, onImportFolder = { folderImports++ }, onRetry = {}
                )
            }
        }

        compose.onNodeWithText("电影.mp4").performClick()
        assertEquals(video, selected)
        assertEquals(0, folderImports)
        compose.onNodeWithText("导入当前文件夹").performClick()
        assertEquals(1, folderImports)
    }
}
