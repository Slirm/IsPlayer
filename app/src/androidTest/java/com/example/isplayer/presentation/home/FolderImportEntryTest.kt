package com.example.isplayer.presentation.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.isplayer.MainActivity
import org.junit.Rule
import org.junit.Test

class FolderImportEntryTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun fileManagerImportOpensAuthorizedFoldersInsideApp() {
        compose.onNodeWithContentDescription("打开菜单").performClick()
        compose.onNodeWithText("导入视频").performClick()
        compose.onNodeWithText("从文件管理器导入").performClick()

        compose.onNodeWithText("已授权文件夹").assertIsDisplayed()
        compose.onNodeWithText("添加文件夹").assertIsDisplayed()

        compose.onNodeWithContentDescription("返回上一级").performClick()
        compose.onNodeWithContentDescription("打开菜单").performClick()
        compose.onNodeWithText("导入视频").performClick()
        compose.onNodeWithText("从文件管理器导入").performClick()
        compose.onNodeWithText("已授权文件夹").assertIsDisplayed()
    }
}
