package com.example.isplayer.presentation.home

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.isplayer.data.storage.VideoRenameAccessException
import com.example.isplayer.domain.model.LocalVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun RenameVideoDialog(
    video: LocalVideo,
    onDismiss: () -> Unit,
    onRename: suspend (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember(video.uri) { mutableStateOf(video.title) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var access by remember { mutableStateOf<VideoRenameAccessException?>(null) }
    val rename = {
        scope.launch {
            busy = true
            error = null
            access = null
            try {
                onRename(name)
                onDismiss()
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: VideoRenameAccessException) {
                access = exception
                error = exception.message
            } catch (exception: Exception) {
                error = exception.message ?: "重命名失败，请重试"
            } finally {
                busy = false
            }
        }
    }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) rename()
        else error = "未获得修改权限，源文件名未更改"
    }
    val folderGrant = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data
            val flags = (result.data?.flags ?: 0) and
                (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            if (uri != null && flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0) {
                try {
                    context.contentResolver.takePersistableUriPermission(uri, flags)
                    rename()
                } catch (exception: Exception) {
                    error = exception.message ?: "无法保存写入授权，请重试"
                }
            } else error = "未获得文件夹写入权限，请重新授权"
        } else error = "未授权文件夹，源文件名未更改"
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("重命名视频", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null; access = null },
                    label = { Text("视频名称") },
                    singleLine = true,
                    enabled = !busy,
                    isError = error != null,
                    shape = MaterialTheme.shapes.medium
                )
                Spacer(Modifier.height(8.dp))
                Text("同时修改源文件名，保留原扩展名。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && name.isNotBlank(), onClick = {
                val permission = access
                try {
                    when {
                        permission == null -> { rename(); Unit }
                        permission.consentIntent != null -> consent.launch(
                            IntentSenderRequest.Builder(permission.consentIntent.intentSender).build()
                        )
                        else -> folderGrant.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                permission.treeUri?.let { putExtra(DocumentsContract.EXTRA_INITIAL_URI, it) }
                            }
                        })
                    }
                } catch (exception: Exception) {
                    error = exception.message ?: "无法打开系统授权，请重试"
                }
            }) { Text(if (busy) "正在重命名" else if (access != null) "授权并重试" else "确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } }
    )
}
