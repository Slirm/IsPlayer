package com.example.isplayer.presentation.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.isplayer.data.storage.VideoFileInfoReader
import com.example.isplayer.domain.model.LocalVideo
import com.example.isplayer.domain.model.VideoFileInfo
import com.example.isplayer.utils.VideoMetadataUtils
import kotlinx.coroutines.CancellationException

@Composable
internal fun VideoInfoDialog(video: LocalVideo, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val reader = remember(context) { VideoFileInfoReader(context) }
    var info by remember(video.uri) { mutableStateOf<VideoFileInfo?>(null) }
    var error by remember(video.uri) { mutableStateOf<String?>(null) }
    LaunchedEffect(video.uri, reader) {
        try {
            info = reader.read(video)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            error = exception.message ?: "无法读取视频信息"
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("视频信息", fontWeight = FontWeight.Bold) },
        text = {
            val details = info
            if (details == null && error == null) {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("正在统计视频总大小")
                }
            } else {
                SelectionContainer {
                    Text(
                        text = if (details == null) error.orEmpty() else buildString {
                            append("视频名称\n${details.name}\n\n视频总大小\n")
                            append(details.totalSize?.let { "${VideoMetadataUtils.formatSize(it)}（$it 字节）" } ?: "暂时无法统计")
                            append("\n\n时长\n${VideoMetadataUtils.formatDuration(video.duration)}")
                            append("\n\n格式\n${details.format}")
                            if (video.width > 0 && video.height > 0) append("\n\n分辨率\n${video.width} × ${video.height}")
                            append("\n\n存储位置\n${details.location}")
                            details.warning?.let { append("\n\n$it") }
                        },
                        modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}
