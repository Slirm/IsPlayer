package com.example.isplayer.presentation.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.isplayer.domain.model.Folder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun MoveVideosDialog(
    videoCount: Int,
    folders: List<Folder>,
    onCreateFolder: suspend (String) -> Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit
) {
    var selectedFolderId by remember { mutableStateOf<Long?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var folderName by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val canMove = !creating && folders.any { it.id == selectedFolderId }

    AlertDialog(
        onDismissRequest = { if (!creating) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("移动已选视频", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconButton(onClick = { showCreate = true }, enabled = !creating) {
                    Icon(Icons.Default.Add, contentDescription = "创建文件夹")
                }
            }
        },
        text = {
            Column {
                Text("将 $videoCount 个视频移动到：")
                Spacer(Modifier.height(12.dp))
                if (showCreate) {
                    OutlinedTextField(
                        value = folderName,
                        onValueChange = { folderName = it; error = null },
                        label = { Text("新文件夹名称") },
                        singleLine = true,
                        enabled = !creating,
                        isError = error != null,
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showCreate = false; error = null }, enabled = !creating) { Text("取消创建") }
                        TextButton(enabled = !creating && folderName.isNotBlank(), onClick = {
                            scope.launch {
                                creating = true
                                error = null
                                try {
                                    selectedFolderId = onCreateFolder(folderName)
                                    folderName = ""
                                    showCreate = false
                                } catch (exception: CancellationException) {
                                    throw exception
                                } catch (exception: Exception) {
                                    error = exception.message ?: "创建失败，请重试"
                                } finally {
                                    creating = false
                                }
                            }
                        }) { Text(if (creating) "正在创建" else "创建并选择") }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (folders.isEmpty()) {
                    Text("暂无其他文件夹，点击右上角 ＋ 创建。")
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 280.dp).selectableGroup()
                    ) {
                        items(folders, key = { it.id }) { folder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .selectable(
                                        selected = selectedFolderId == folder.id,
                                        onClick = { selectedFolderId = folder.id },
                                        role = Role.RadioButton
                                    )
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = selectedFolderId == folder.id, onClick = null)
                                Spacer(Modifier.width(12.dp))
                                Text(folder.name, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { selectedFolderId?.let(onConfirm) }, enabled = canMove) {
                Text("移动")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !creating) {
                Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}
