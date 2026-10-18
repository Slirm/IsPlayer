package com.example.isplayer.presentation.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun DeleteVideosDialog(
    videoCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (deleteSourceFiles: Boolean) -> Unit
) {
    var deleteSourceFiles by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除已选视频", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("已选择 $videoCount 个视频")
                Spacer(Modifier.height(12.dp))
                Column(Modifier.selectableGroup()) {
                    listOf(false, true).forEach { deleteSource ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = deleteSourceFiles == deleteSource,
                                    onClick = { deleteSourceFiles = deleteSource },
                                    role = Role.RadioButton
                                )
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = deleteSourceFiles == deleteSource, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(if (deleteSource) "同时删除源文件" else "只在应用中删除")
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = if (deleteSource) "从设备删除源文件，无法撤销" else "保留设备中的源文件",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
                if (deleteSourceFiles) {
                    Spacer(Modifier.height(8.dp))
                    Text("源文件删除失败的视频会保留在列表中。", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(deleteSourceFiles) }) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}
