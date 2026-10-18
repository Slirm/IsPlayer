package com.example.isplayer.presentation.home

import android.Manifest
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.isplayer.domain.model.Folder
import com.example.isplayer.domain.model.LocalVideo
import com.example.isplayer.presentation.components.VideoGridItemCard
import com.example.isplayer.presentation.components.VideoItemCard
import com.example.isplayer.utils.bounceClick
import com.example.isplayer.utils.VideoMetadataUtils
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalPermissionsApi::class)
@Composable
fun HomeScreen(
    onVideoClick: (LocalVideo) -> Unit,
    onRecentClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onExitApp: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isGridView by viewModel.isGridView.collectAsStateWithLifecycle()
    
    val context = LocalContext.current
    var lastExitBackAt by remember { mutableStateOf<Long?>(null) }
    val exitToast = remember(context) {
        Toast.makeText(context, "再次返回退出应用", Toast.LENGTH_SHORT)
    }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showAddFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var folderToRename by remember { mutableStateOf<Folder?>(null) }
    var renameFolderName by remember { mutableStateOf("") }
    var folderToDelete by remember { mutableStateOf<Folder?>(null) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }
    var showMoveSelectedDialog by remember { mutableStateOf(false) }
    var showVideoActions by remember { mutableStateOf(false) }
    var videoToRename by remember { mutableStateOf<LocalVideo?>(null) }
    var videoToInspect by remember { mutableStateOf<LocalVideo?>(null) }
    
    var showImportFolderDialog by remember { mutableStateOf(false) }
    var showFolderBrowser by rememberSaveable { mutableStateOf(false) }
    val videoListState = rememberLazyListState()
    val videoGridState = rememberLazyGridState()
    val folderListState = rememberLazyListState()
    var selectedFolderUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var targetFolderId by remember { mutableStateOf<Long?>(null) }
    
    var showSortMenu by remember { mutableStateOf(false) }
    var isSearchFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isSelectionMode = uiState.selectedVideoIds.isNotEmpty()
    val selectedVideo = if (uiState.selectedVideoIds.size == 1) {
        uiState.videos.firstOrNull { it.id in uiState.selectedVideoIds }
    } else null
    val hasOpenOverlay = drawerState.currentValue != DrawerValue.Closed ||
        drawerState.targetValue != DrawerValue.Closed || isSelectionMode ||
        showFolderBrowser || showAddFolderDialog || showImportFolderDialog ||
        folderToRename != null || folderToDelete != null ||
        showDeleteSelectedDialog || showMoveSelectedDialog || showSortMenu || showVideoActions ||
        videoToRename != null || videoToInspect != null

    LaunchedEffect(hasOpenOverlay) {
        if (hasOpenOverlay) {
            lastExitBackAt = null
            exitToast.cancel()
        }
    }

    LaunchedEffect(uiState.userMessage, uiState.error) {
        val message = uiState.userMessage ?: uiState.error
        if (!message.isNullOrBlank()) {
            snackbarHostState.showSnackbar(message)
            viewModel.consumeUserMessage()
        }
    }

    DisposableEffect(lifecycleOwner, exitToast, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.setScreenActive(true)
                viewModel.syncVideos()
            } else if (event == Lifecycle.Event.ON_STOP) {
                viewModel.setScreenActive(false)
                lastExitBackAt = null
                exitToast.cancel()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            viewModel.setScreenActive(false)
            lifecycleOwner.lifecycle.removeObserver(observer)
            exitToast.cancel()
        }
    }

    val importVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                viewModel.importVideo(uri)
            }
        }
    }

    val permissionState = rememberPermissionState(
        permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    )

    // Remove the startup permission check that covers the screen.
    // The user will grant permission when they actually want to import videos via SAF.
    
    if (showAddFolderDialog) {
        AlertDialog(
            onDismissRequest = { showAddFolderDialog = false },
            title = { Text("输入新文件夹名", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (newFolderName.isNotBlank()) {
                        viewModel.addNewFolder(newFolderName)
                    }
                    showAddFolderDialog = false
                    newFolderName = ""
                }) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddFolderDialog = false }) {
                    Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showFolderBrowser) {
        AuthorizedFolderBrowser(
            onDismiss = {
                showFolderBrowser = false
                showImportFolderDialog = selectedFolderUris.isNotEmpty()
            },
            onFolderSelected = { uri ->
                selectedFolderUris = (selectedFolderUris + uri).distinct()
                if (targetFolderId == null) targetFolderId = uiState.currentFolderId
                showFolderBrowser = false
                showImportFolderDialog = true
            },
            onVideoSelected = { uri ->
                viewModel.importVideo(uri)
                showFolderBrowser = false
                showImportFolderDialog = selectedFolderUris.isNotEmpty()
            }
        )
        return
    }

    if (showImportFolderDialog) {
        AlertDialog(
            onDismissRequest = { 
                showImportFolderDialog = false 
                selectedFolderUris = emptyList()
            },
            title = { Text("导入文件夹", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("已选择 ${selectedFolderUris.size} 个文件夹:", fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyColumn(modifier = Modifier.heightIn(max = 150.dp)) {
                        items(selectedFolderUris) { uri ->
                            val folderName = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, uri)?.name ?: "Unknown"
                            Text("- $folderName", fontSize = 14.sp)
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    TextButton(onClick = { 
                        showImportFolderDialog = false
                        showFolderBrowser = true
                    }) {
                        Text("+ 继续添加文件夹")
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("导入到:", fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    var expanded by remember { mutableStateOf(false) }
                    val targetFolderName = uiState.folders.find { it.id == targetFolderId }?.name ?: "请选择"
                    
                    ExposedDropdownMenuBox(
                        expanded = expanded,
                        onExpandedChange = { expanded = !expanded }
                    ) {
                        OutlinedTextField(
                            value = targetFolderName,
                            onValueChange = {},
                            readOnly = true,
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        )
                        ExposedDropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false }
                        ) {
                            uiState.folders.forEach { folder ->
                                DropdownMenuItem(
                                    text = { Text(folder.name) },
                                    onClick = {
                                        targetFolderId = folder.id
                                        expanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    targetFolderId?.let { targetId ->
                        viewModel.importVideosFromFolders(selectedFolderUris, targetId)
                    }
                    showImportFolderDialog = false
                    selectedFolderUris = emptyList()
                }) {
                    Text("导入", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { 
                    showImportFolderDialog = false
                    selectedFolderUris = emptyList()
                }) {
                    Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    folderToRename?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderToRename = null },
            title = { Text("重命名文件夹", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = renameFolderName,
                    onValueChange = { renameFolderName = it },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (renameFolderName.isNotBlank()) {
                        viewModel.renameFolder(folder, renameFolderName)
                    }
                    folderToRename = null
                    renameFolderName = ""
                }) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    folderToRename = null
                    renameFolderName = ""
                }) {
                    Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    folderToDelete?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderToDelete = null },
            title = { Text("删除文件夹", fontWeight = FontWeight.Bold) },
            text = { Text("将尝试删除“${folder.name}”中的真实视频文件。删除失败的视频会保留在应用中。") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteFolder(folder)
                    folderToDelete = null
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { folderToDelete = null }) {
                    Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        )
    }

    if (showDeleteSelectedDialog) {
        DeleteVideosDialog(
            videoCount = uiState.selectedVideoIds.size,
            onDismiss = { showDeleteSelectedDialog = false },
            onConfirm = { deleteSourceFiles ->
                viewModel.deleteSelectedVideos(deleteSourceFiles)
                showDeleteSelectedDialog = false
            }
        )
    }

    if (showMoveSelectedDialog) {
        MoveVideosDialog(
            onCreateFolder = viewModel::createMoveFolder,
            videoCount = uiState.selectedVideoIds.size,
            folders = uiState.folders.filter { it.id != uiState.currentFolderId },
            onDismiss = { showMoveSelectedDialog = false },
            onConfirm = { folderId ->
                viewModel.moveSelectedVideos(folderId)
                showMoveSelectedDialog = false
            }
        )
    }

    videoToRename?.let { video ->
        RenameVideoDialog(
            video = video,
            onDismiss = { videoToRename = null },
            onRename = { name -> viewModel.renameVideo(video, name) }
        )
    }
    videoToInspect?.let { video -> VideoInfoDialog(video, onDismiss = { videoToInspect = null }) }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            DrawerContent(
                folders = uiState.folders,
                currentFolderId = uiState.currentFolderId,
                currentFolderVideoCount = uiState.videos.size,
                onFolderClick = { 
                    viewModel.selectFolder(it)
                    scope.launch { drawerState.close() }
                },
                onImportVideoClick = {
                    targetFolderId = uiState.currentFolderId
                    showFolderBrowser = true
                    scope.launch { drawerState.close() }
                },
                onImportFromGalleryClick = {
                    if (!permissionState.status.isGranted) {
                        permissionState.launchPermissionRequest()
                    }
                    val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(android.content.Intent.CATEGORY_OPENABLE)
                        type = "video/*"
                        addFlags(android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    importVideoLauncher.launch(intent)
                    scope.launch { drawerState.close() }
                },
                onImportFromDownloadClick = {
                    if (!permissionState.status.isGranted) {
                        permissionState.launchPermissionRequest()
                    }
                    val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(android.content.Intent.CATEGORY_OPENABLE)
                        type = "video/*"
                        addFlags(android.content.Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI)
                        }
                    }
                    importVideoLauncher.launch(intent)
                    scope.launch { drawerState.close() }
                },
                onAddFolderClick = {
                    showAddFolderDialog = true
                    scope.launch { drawerState.close() }
                },
                onFolderRenameClick = { folder ->
                    folderToRename = folder
                    renameFolderName = folder.name
                },
                onFolderDeleteClick = { folder ->
                    folderToDelete = folder
                },
                onRecentClick = {
                    onRecentClick()
                    scope.launch { drawerState.close() }
                },
                onSettingsClick = {
                    onSettingsClick()
                    scope.launch { drawerState.close() }
                }
            )
        }
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { focusManager.clearFocus() })
                    }
            ) {
                if (isSelectionMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HeaderActionButton(
                            icon = Icons.Default.Close,
                            contentDescription = "取消选择",
                            onClick = { viewModel.clearVideoSelection() }
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "已选择 ${uiState.selectedVideoIds.size} 个视频",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Box {
                            HeaderActionButton(
                                icon = Icons.Default.MoreVert,
                                contentDescription = "更多视频操作",
                                onClick = { showVideoActions = true }
                            )
                            DropdownMenu(expanded = showVideoActions, onDismissRequest = { showVideoActions = false }) {
                                DropdownMenuItem(
                                    text = { Text("重命名") },
                                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                    enabled = selectedVideo != null,
                                    onClick = { videoToRename = selectedVideo; showVideoActions = false }
                                )
                                DropdownMenuItem(
                                    text = { Text("视频信息") },
                                    leadingIcon = { Icon(Icons.Default.Info, contentDescription = null) },
                                    enabled = selectedVideo != null,
                                    onClick = { videoToInspect = selectedVideo; showVideoActions = false }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        HeaderActionButton(
                            icon = Icons.AutoMirrored.Filled.DriveFileMove,
                            contentDescription = "移动已选视频",
                            onClick = { showMoveSelectedDialog = true }
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        HeaderActionButton(
                            icon = Icons.Default.Delete,
                            contentDescription = "删除已选视频",
                            selected = true,
                            onClick = { showDeleteSelectedDialog = true }
                        )
                    }
                } else {
                // Header Area
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HeaderActionButton(
                        icon = Icons.Default.Menu,
                        contentDescription = "打开菜单",
                        onClick = { scope.launch { drawerState.open() } }
                    )
                    
                    Spacer(modifier = Modifier.width(12.dp))
                    
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .clip(MaterialTheme.shapes.extraLarge)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { viewModel.onSearchQueryChange(it) },
                            singleLine = true,
                            textStyle = androidx.compose.ui.text.TextStyle(
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 15.sp
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { isSearchFocused = it.isFocused },
                            decorationBox = { innerTextField ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Box(modifier = Modifier.weight(1f)) {
                                        if (searchQuery.isEmpty() && !isSearchFocused) {
                                            Text(
                                                "搜索本地视频",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                        }
                                        innerTextField()
                                    }
                                }
                            }
                        )
                    }
                    
                    Spacer(modifier = Modifier.width(12.dp))
                    
                    HeaderActionButton(
                        icon = if (isGridView) Icons.AutoMirrored.Filled.ViewList else Icons.Default.GridView,
                        contentDescription = "切换视图",
                        selected = isGridView,
                        onClick = { viewModel.onGridViewChange(!isGridView) }
                    )
                    
                    Spacer(modifier = Modifier.width(8.dp))
                    
                    Box {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .bounceClick { showSortMenu = true }
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Sort,
                                contentDescription = "排序",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false },
                            modifier = Modifier.background(MaterialTheme.colorScheme.surface)
                        ) {
                            DropdownMenuItem(
                                text = { Text("Aa 按名称") },
                                onClick = { 
                                    viewModel.onSortOrderChange(SortOrder.NAME)
                                    showSortMenu = false 
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("📅 按添加时间") },
                                onClick = { 
                                    viewModel.onSortOrderChange(SortOrder.DATE_ADDED)
                                    showSortMenu = false 
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("🕒 按视频时长") },
                                onClick = { 
                                    viewModel.onSortOrderChange(SortOrder.DURATION)
                                    showSortMenu = false 
                                }
                            )
                        }
                    }
                }
                }

                // Folder Tabs
                LazyRow(
                    state = folderListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 16.dp)
                ) {
                    items(uiState.folders) { folder ->
                        val isSelected = folder.id == uiState.currentFolderId
                        FilterChip(
                            selected = isSelected,
                            onClick = { viewModel.selectFolder(folder.id) },
                            label = {
                                Text(
                                    text = folder.name,
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = MaterialTheme.colorScheme.outlineVariant,
                                selectedBorderColor = Color.Transparent
                            )
                        )
                    }
                }
                
                Spacer(modifier = Modifier.height(16.dp))

                // Content Area
                if (uiState.importProgress != null || (uiState.isLoading && uiState.videos.isEmpty())) {
                    LoadingLibraryState(
                        progress = uiState.importProgress,
                        modifier = Modifier.fillMaxSize().padding(24.dp)
                    )
                } else if (uiState.videos.isEmpty()) {
                    EmptyLibraryState(
                        onImportClick = {
                            targetFolderId = uiState.currentFolderId
                            showFolderBrowser = true
                        }
                    )
                } else {
                    if (isGridView) {
                        LazyVerticalGrid(
                            state = videoGridState,
                            columns = GridCells.Fixed(2),
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(
                                items = uiState.videos,
                                key = { it.id },
                                contentType = { "video" }
                            ) { video ->
                                VideoGridItemCard(
                                    title = video.title,
                                    duration = VideoMetadataUtils.formatDuration(video.duration),
                                    thumbnailUri = video.uri,
                                    thumbnailSignature = "${video.size}:${video.duration}:${video.dateAdded}",
                                    selected = video.id in uiState.selectedVideoIds,
                                    onClick = {
                                        if (isSelectionMode) {
                                            viewModel.toggleVideoSelection(video.id)
                                        } else {
                                            onVideoClick(video)
                                        }
                                    },
                                    onLongClick = { viewModel.enterSelection(video.id) }
                                )
                            }
                            item(span = { GridItemSpan(2) }) {
                                Spacer(modifier = Modifier.height(80.dp))
                            }
                        }
                    } else {
                        LazyColumn(
                            state = videoListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            items(
                                items = uiState.videos,
                                key = { it.id },
                                contentType = { "video" }
                            ) { video ->
                                VideoItemCard(
                                    title = video.title,
                                    duration = VideoMetadataUtils.formatDuration(video.duration),
                                    size = VideoMetadataUtils.formatSize(video.size),
                                    date = "Local",
                                    thumbnailUri = video.uri,
                                    thumbnailSignature = "${video.size}:${video.duration}:${video.dateAdded}",
                                    is4K = video.is4K,
                                    progress = video.playbackProgress,
                                    selected = video.id in uiState.selectedVideoIds,
                                    onClick = {
                                        if (isSelectionMode) {
                                            viewModel.toggleVideoSelection(video.id)
                                        } else {
                                            onVideoClick(video)
                                        }
                                    },
                                    onLongClick = { viewModel.enterSelection(video.id) }
                                )
                            }
                            item {
                                Spacer(modifier = Modifier.height(80.dp))
                            }
                        }
                    }
                }
            }
        }
    }
    // Register after the drawer so one return action only dismisses the topmost state.
    BackHandler {
        when {
            drawerState.currentValue != DrawerValue.Closed ||
                drawerState.targetValue != DrawerValue.Closed -> {
                lastExitBackAt = null
                scope.launch { drawerState.close() }
            }
            isSelectionMode -> {
                lastExitBackAt = null
                viewModel.clearVideoSelection()
            }
            else -> {
                val now = SystemClock.elapsedRealtime()
                val previousBackAt = lastExitBackAt
                if (previousBackAt != null && now - previousBackAt <= 2_000L) {
                    exitToast.cancel()
                    onExitApp()
                } else {
                    lastExitBackAt = now
                    exitToast.show()
                }
            }
        }
    }
}

@Composable
private fun HeaderActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .bounceClick { onClick() }
            .clip(CircleShape)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surface
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

}

@Composable
private fun LoadingLibraryState(
    progress: com.example.isplayer.domain.model.VideoImportProgress?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val fraction = progress?.fraction
        if (fraction == null) {
            CircularProgressIndicator(modifier = Modifier.size(64.dp), strokeWidth = 5.dp)
        } else {
            CircularProgressIndicator(progress = { fraction }, modifier = Modifier.size(64.dp), strokeWidth = 5.dp)
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (progress?.totalCount != null) {
            Text(
                text = "${progress.processedCount}/${progress.totalCount}",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
        Text(
            text = when {
                progress == null -> "正在加载视频"
                progress.totalCount == null -> "正在扫描视频"
                else -> "正在导入视频"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun EmptyLibraryState(
    onImportClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "还没有本地视频",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "导入一个文件夹后，视频会按当前资料库展示。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onImportClick,
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)
        ) {
            Text("导入文件夹")
        }
    }
}
