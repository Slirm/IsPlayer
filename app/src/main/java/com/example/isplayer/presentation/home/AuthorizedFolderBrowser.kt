package com.example.isplayer.presentation.home

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.VideoFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.isplayer.data.storage.AuthorizedFolderStore
import com.example.isplayer.data.storage.BrowserEntry
import com.example.isplayer.utils.VideoMetadataUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class FolderBrowserUiState(
    val folder: BrowserEntry? = null,
    val entries: List<BrowserEntry> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null
)

@Composable
fun AuthorizedFolderBrowser(
    onDismiss: () -> Unit,
    onFolderSelected: (Uri) -> Unit,
    onVideoSelected: (Uri) -> Unit
) {
    val context = LocalContext.current
    val store = remember(context) { AuthorizedFolderStore(context.contentResolver) }
    var path by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var refresh by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf(FolderBrowserUiState()) }
    val currentUri = path.lastOrNull()

    LaunchedEffect(store, currentUri, refresh) {
        state = FolderBrowserUiState()
        try {
            state = withContext(Dispatchers.IO) {
                if (currentUri == null) {
                    FolderBrowserUiState(entries = store.readRoots(), isLoading = false)
                } else {
                    val directory = store.readDirectory(Uri.parse(currentUri))
                    FolderBrowserUiState(directory.folder, directory.entries, isLoading = false)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state = FolderBrowserUiState(
                isLoading = false,
                error = if (e is SecurityException) {
                    "文件夹授权已失效，请重新添加文件夹"
                } else {
                    "无法读取文件夹，请重试或重新添加文件夹"
                }
            )
        }
    }

    val addFolder = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                try {
                    val flags = (result.data?.flags ?: 0) and
                        (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    context.contentResolver.takePersistableUriPermission(uri, flags)
                    path = listOf(DocumentsContract.buildDocumentUriUsingTree(
                        uri, DocumentsContract.getTreeDocumentId(uri)
                    ).toString())
                    refresh++
                } catch (_: Exception) {
                    state = state.copy(isLoading = false, error = "无法保存文件夹授权，请重新添加文件夹")
                }
            }
        }
    }
    val onBack = {
        if (path.isEmpty()) onDismiss() else path = path.dropLast(1)
    }

    BackHandler(onBack = onBack)
    Surface(modifier = Modifier.fillMaxSize()) {
        FolderBrowserContent(
            state = state,
            isInsideFolder = currentUri != null,
            onBack = onBack,
            onShowRoots = { path = emptyList() },
            onAddFolder = {
                addFolder.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                })
            },
            onEntryClick = { entry ->
                if (entry.isDirectory) path = path + entry.uri.toString()
                else onVideoSelected(entry.uri)
            },
            onImportFolder = { state.folder?.let { onFolderSelected(it.uri) } },
            onRetry = { refresh++ },
            modifier = Modifier.fillMaxSize().safeDrawingPadding()
        )
    }
}

@Composable
internal fun FolderBrowserContent(
    state: FolderBrowserUiState,
    isInsideFolder: Boolean,
    onBack: () -> Unit,
    onShowRoots: () -> Unit,
    onAddFolder: () -> Unit,
    onEntryClick: (BrowserEntry) -> Unit,
    onImportFolder: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回上一级")
            }
            Text(
                text = state.folder?.name ?: if (isInsideFolder) "浏览文件夹" else "已授权文件夹",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        if (isInsideFolder) {
            TextButton(onClick = onShowRoots, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text("已授权文件夹")
            }
        }
        Text(
            text = if (isInsideFolder) "选择视频，或导入当前文件夹。本地 m3u8 需一并授权分片和密钥所在目录。"
                else "添加后记住授权，下次直接在这里浏览；支持本地 m3u8 视频。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
        )
        OutlinedButton(
            onClick = onAddFolder,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Icon(Icons.Outlined.CreateNewFolder, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("添加文件夹")
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                state.isLoading -> CircularProgressIndicator()
                state.error != null -> Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(state.error, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetry) { Text("重试") }
                }
                state.entries.isEmpty() -> Text(
                    text = if (isInsideFolder) "此文件夹中暂无可导入的视频或子文件夹" else "还没有已授权的文件夹，点击上方按钮添加",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
                else -> key(state.folder?.uri) {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(state.entries, key = { it.uri.toString() }, contentType = { it.isDirectory }) { entry ->
                            ListItem(
                                headlineContent = { Text(entry.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                supportingContent = {
                                    Text(if (entry.isDirectory) "文件夹" else VideoMetadataUtils.formatSize(entry.size))
                                },
                                leadingContent = {
                                    Icon(
                                        if (entry.isDirectory) Icons.Outlined.Folder else Icons.Outlined.VideoFile,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                trailingContent = {
                                    if (entry.isDirectory) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                                },
                                modifier = Modifier.clickable { onEntryClick(entry) }
                            )
                        }
                    }
                }
            }
        }
        if (isInsideFolder) {
            Button(
                onClick = onImportFolder,
                enabled = !state.isLoading && state.error == null && state.folder != null,
                modifier = Modifier.fillMaxWidth().padding(20.dp)
            ) {
                Text("导入当前文件夹")
            }
        }
    }
}
