package com.obfs.encrypt.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.Manifest
import android.content.Intent
import java.io.File
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.togetherWith
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import com.obfs.encrypt.R
import com.obfs.encrypt.crypto.EncryptionMethod
import com.obfs.encrypt.ui.components.FileFilter
import com.obfs.encrypt.ui.components.FileFilterChips
import com.obfs.encrypt.ui.components.FilePathBreadcrumb
import com.obfs.encrypt.ui.components.FilePreviewSheet
import com.obfs.encrypt.ui.components.FileSearchBar
import com.obfs.encrypt.ui.components.SearchEmptyState
import com.obfs.encrypt.ui.components.BatchOperationsMenu
import com.obfs.encrypt.ui.components.FolderPickerDialog
import com.obfs.encrypt.ui.components.DeleteConfirmationDialog
import com.obfs.encrypt.ui.components.QuickAccessSection
import com.obfs.encrypt.ui.components.SortOptionsDropdown
import com.obfs.encrypt.ui.components.optimized.OptimizedFileList
import com.obfs.encrypt.ui.components.shouldIncludeFile
import com.obfs.encrypt.ui.theme.Motion
import com.obfs.encrypt.ui.utils.rememberHapticFeedback
import com.obfs.encrypt.viewmodel.FileItem
import com.obfs.encrypt.viewmodel.FileManagerViewModel
import com.obfs.encrypt.viewmodel.MainViewModel
import kotlinx.coroutines.launch

private data class DirectoryPage(
    val path: String,
    val files: List<FileItem>,
    val selection: Set<java.io.File>,
    val isLoading: Boolean,
    val searchOpen: Boolean,
    val searchQuery: String,
    val isSearching: Boolean
)

private data class FileSelection(val count: Int, val decrypt: Boolean)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileBrowserScreen(
    onNavigateBack: () -> Unit,
    onNavigateToProgress: (String) -> Unit,
    viewModel: MainViewModel,
    fileManagerViewModel: FileManagerViewModel = hiltViewModel(),
    initialFolderPath: String? = null,
    isActive: Boolean = true
) {
    val context = LocalContext.current
    val haptic = rememberHapticFeedback()

    var hasPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
            }
        )
    }

    var showSearch by remember { mutableStateOf(false) }
    var selectedFilter by rememberSaveable { mutableStateOf(FileFilter.ALL) }
    val quickAccessExpanded by viewModel.quickAccessExpanded.collectAsStateWithLifecycle()
    val favoritePaths by fileManagerViewModel.favoritePaths.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    val selectedItems by fileManagerViewModel.selectedItems.collectAsStateWithLifecycle()
    val currentDirectory by fileManagerViewModel.currentDirectory.collectAsStateWithLifecycle()
    val isLoading by fileManagerViewModel.isLoading.collectAsStateWithLifecycle()
    val sortOrder by fileManagerViewModel.sortOrder.collectAsStateWithLifecycle()
    val sortAscending by fileManagerViewModel.sortAscending.collectAsStateWithLifecycle()
    val filesAndFolders by fileManagerViewModel.filesAndFolders.collectAsStateWithLifecycle()
    
    val searchQuery by fileManagerViewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by fileManagerViewModel.searchResults.collectAsStateWithLifecycle()
    val isSearching by fileManagerViewModel.isSearching.collectAsStateWithLifecycle()
    val searchSubfolders by fileManagerViewModel.searchSubfolders.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val error by fileManagerViewModel.error.collectAsStateWithLifecycle()
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1

    fun navigateBack() {
        haptic.click()
        if (showSearch) {
            showSearch = false
            fileManagerViewModel.clearSearch()
        } else if (selectedItems.isNotEmpty()) {
            fileManagerViewModel.clearSelection()
        } else if (!fileManagerViewModel.navigateUp()) {
            onNavigateBack()
        }
    }

    BackHandler(enabled = isActive, onBack = ::navigateBack)

    val isDecryptionMode by remember {
        derivedStateOf {
            selectedItems.isNotEmpty() && selectedItems.all { it.name.endsWith(".obfs", ignoreCase = true) }
        }
    }

    var selectedMethod by remember { mutableStateOf(EncryptionMethod.STANDARD) }
    var dialogStep by remember { mutableStateOf<EncryptionDialogStep?>(null) }

    // Batch operation states
    var showCopyMoveDialog by remember { mutableStateOf<String?>(null) } // "copy" or "move"
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val batchOperationResult by fileManagerViewModel.batchOperationResult.collectAsStateWithLifecycle()
    val isBatchRunning by fileManagerViewModel.isBatchRunning.collectAsStateWithLifecycle()
    val isOperationActive by viewModel.isOperationActive.collectAsStateWithLifecycle()

    // File preview state
    var previewFileItem by remember { mutableStateOf<FileItem?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { map ->
        val granted = map.values.all { it }
        hasPermission = granted
        if (granted) fileManagerViewModel.loadCurrentDirectory()
    }
    
    val manageStorageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            hasPermission = Environment.isExternalStorageManager()
            if (hasPermission) fileManagerViewModel.loadCurrentDirectory()
        }
    }
    
    fun requestPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                intent.data = Uri.parse("package:${context.packageName}")
                manageStorageLauncher.launch(intent)
            } catch (e: Exception) {
                val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                manageStorageLauncher.launch(intent)
            }
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }
    
    LaunchedEffect(hasPermission, isActive) {
        if (hasPermission && isActive) {
            if (initialFolderPath != null) fileManagerViewModel.navigateToPath(initialFolderPath)
            else fileManagerViewModel.loadCurrentDirectory()
        }
    }


    
    if (!hasPermission) {
        FileBrowserPermissionRequest(onRequest = ::requestPermissions)
        return
    }
    
    val shareLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        // Share completed
    }

    val hasSelection = selectedItems.isNotEmpty()
    
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.imePadding(),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        if (!showSearch) {
                            Text(
                                text = stringResource(R.string.browse_files),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = ::navigateBack) {
                            val label = if (!showSearch && !hasSelection && fileManagerViewModel.canNavigateUp(currentDirectory)) {
                                R.string.go_to_parent_folder
                            } else {
                                R.string.back
                            }
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(label))
                        }
                    },
                    actions = {
                        if (!showSearch) {
                            IconButton(
                                onClick = {
                                    haptic.click()
                                    showSearch = true
                                }
                            ) {
                                Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search))
                            }
                            SortOptionsDropdown(
                                currentSortOrder = sortOrder,
                                currentSortAscending = sortAscending,
                                onSortOrderChange = { fileManagerViewModel.setSortOrder(it) },
                                onSortAscendingToggle = { fileManagerViewModel.toggleSortAscending() }
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)
                    ),
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            },
            bottomBar = {
                AnimatedContent(
                    targetState = if (hasSelection) FileSelection(selectedItems.size, isDecryptionMode) else null,
                    contentKey = { it != null },
                    transitionSpec = {
                        (fadeIn(tween(Motion.Fast)) togetherWith fadeOut(tween(Motion.Fast)))
                            .using(SizeTransform { _, _ -> tween(Motion.Standard) })
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = "file_selection_bar"
                ) { selection ->
                    if (selection == null) return@AnimatedContent
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.navigationBarsPadding()) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text(
                                text = stringResource(R.string.items_selected, selection.count),
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 16.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                    TextButton(
                                        enabled = hasSelection,
                                        onClick = {
                                            haptic.click()
                                            fileManagerViewModel.clearSelection()
                                        }
                                    ) {
                                        Text(stringResource(R.string.cancel))
                                    }
                                    // Batch operations menu
                                    BatchOperationsMenu(
                                        enabled = hasSelection && !isBatchRunning && !isOperationActive,
                                        onCopy = {
                                            haptic.click()
                                            showCopyMoveDialog = "copy"
                                        },
                                        onMove = {
                                            haptic.click()
                                            showCopyMoveDialog = "move"
                                        },
                                        onDelete = {
                                            haptic.click()
                                            showDeleteConfirm = true
                                        },
                                        onShare = {
                                            haptic.click()
                                            val shareIntent = fileManagerViewModel.batchShare(
                                                selectedItems.toList(),
                                                context
                                            )
                                            shareIntent?.let {
                                                shareLauncher.launch(Intent.createChooser(it, "Share files"))
                                            }
                                        }
                                    )
                                    Spacer(Modifier.weight(1f))
                                    Button(
                                        enabled = hasSelection && !isBatchRunning && !isOperationActive,
                                        onClick = {
                                            haptic.heavyClick()
                                            dialogStep = EncryptionDialogStep.OUTPUT
                                        },
                                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary
                                        ),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(
                                            if (selection.decrypt) Icons.Default.LockOpen else Icons.Default.Lock,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(if (selection.decrypt) stringResource(R.string.decrypt) else stringResource(R.string.encrypt), fontWeight = FontWeight.Bold)
                                    }
                            }
                        }
                    }
                }
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .consumeWindowInsets(paddingValues)
            ) {
                // Static elements that don't move with folder navigation
                AnimatedContent(
                    targetState = showSearch,
                    transitionSpec = {
                        (fadeIn(tween(Motion.Standard)) togetherWith fadeOut(tween(Motion.Fast)))
                            .using(SizeTransform { _, _ -> tween(Motion.Standard) })
                    },
                    label = "browser_tools"
                ) { searching ->
                if (searching) {
                    FileSearchBar(
                        query = searchQuery,
                        onQueryChange = { fileManagerViewModel.updateSearchQuery(it) },
                        isSearching = isSearching,
                        resultCount = searchResults?.size ?: 0,
                        searchSubfolders = searchSubfolders,
                        onSearchSubfoldersChange = { fileManagerViewModel.toggleSearchSubfolders() },
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        Column {
                            // Quick Access Section - Fixed at top
                            QuickAccessSection(
                                favoritePaths = favoritePaths,
                                onFolderClick = { path ->
                                    fileManagerViewModel.navigateToPath(path)
                                },
                                onFavoriteClick = { path ->
                                    fileManagerViewModel.toggleFavorite(path)
                                },
                                currentPath = currentDirectory.absolutePath,
                                isExpanded = quickAccessExpanded,
                                onToggleExpand = viewModel::toggleQuickAccessExpanded,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                            
                            // File Filter Chips - Fixed below Quick Access
                            FileFilterChips(
                                selectedFilter = selectedFilter,
                                onFilterSelected = { selectedFilter = it },
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .fillMaxWidth()
                            )
                        }
                    }
                }
                }

                val currentPath = currentDirectory.absolutePath
                val activeQuery = searchQuery.takeIf { showSearch }.orEmpty()
                val rows = if (activeQuery.isBlank()) filesAndFolders else searchResults.orEmpty()
                val displayedFiles = remember(rows, selectedFilter) {
                    if (selectedFilter == FileFilter.ALL) rows
                    else rows.filter { shouldIncludeFile(it.name, it.isDirectory, selectedFilter) }
                }
                AnimatedContent(
                    targetState = DirectoryPage(
                        currentPath, displayedFiles, selectedItems, isLoading && !showSearch,
                        showSearch, activeQuery, isSearching
                    ),
                    contentKey = { it.path },
                    transitionSpec = {
                        val navigatingUp = initialState.path.startsWith(targetState.path.trimEnd('/') + "/")
                        val sign = if (navigatingUp) -direction else direction
                        (slideInHorizontally(tween(Motion.Screen, easing = FastOutSlowInEasing)) { it / 12 * sign } +
                            fadeIn(tween(Motion.Standard)) togetherWith
                            (slideOutHorizontally(tween(Motion.Screen, easing = FastOutSlowInEasing)) { -it / 24 * sign } +
                                fadeOut(tween(Motion.Fast))))
                            .using(null)
                    },
                    modifier = Modifier.weight(1f).clipToBounds(),
                    label = "directory_transition"
                ) { page ->
                    val targetPath = page.path
                    val isCurrentPage = targetPath == currentPath
                    Column(
                        modifier = Modifier.fillMaxSize().then(
                            if (isCurrentPage) Modifier else Modifier
                                .clearAndSetSemantics {}
                                .pointerInput(targetPath) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                                        }
                                    }
                                }
                        )
                    ) {
                        if (!page.searchOpen && targetPath != Environment.getExternalStorageDirectory().absolutePath) {
                            FilePathBreadcrumb(
                                currentPath = targetPath,
                                onPathClick = { path ->
                                    fileManagerViewModel.navigateToPath(path)
                                },
                                onHomeClick = {
                                    fileManagerViewModel.navigateToPath(Environment.getExternalStorageDirectory().absolutePath)
                                },
                                modifier = Modifier
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .fillMaxWidth()
                            )
                        }
                        
                        if (page.searchQuery.isNotBlank() && page.files.isEmpty()) {
                            SearchEmptyState(
                                isSearching = page.isSearching,
                                query = page.searchQuery
                            )
                        } else {
                            OptimizedFileList(
                                filesAndFolders = page.files,
                                selectedItems = page.selection,
                                isLoading = page.isLoading,
                                favoritePaths = favoritePaths,
                                onFileClick = { item ->
                                    haptic.click()
                                    if (!item.isDirectory) {
                                        if (showSearch) {
                                            fileManagerViewModel.navigateTo(item.file.parentFile ?: item.file)
                                            fileManagerViewModel.toggleSelection(item.file)
                                            showSearch = false
                                            fileManagerViewModel.clearSearch()
                                        } else {
                                            fileManagerViewModel.toggleSelection(item.file)
                                        }
                                    }
                                },
                                onFileLongClick = { item ->
                                    haptic.heavyClick()
                                    if (!item.isDirectory) {
                                        fileManagerViewModel.toggleSelection(item.file)
                                    }
                                },
                                onFilePreview = { item ->
                                    // Click on image thumbnail opens preview
                                    haptic.click()
                                    previewFileItem = item
                                },
                                onFolderClick = { item, _ ->
                                    haptic.click()
                                    if (showSearch) {
                                        fileManagerViewModel.navigateTo(item.file)
                                        showSearch = false
                                        fileManagerViewModel.clearSearch()
                                    } else {
                                        fileManagerViewModel.navigateTo(item.file)
                                    }
                                },
                                onToggleSelect = { file ->
                                    haptic.click()
                                    fileManagerViewModel.toggleSelection(file)
                                },
                                onSelectAll = {
                                    fileManagerViewModel.selectFiles(page.files)
                                },
                                onClearSelection = { fileManagerViewModel.clearSelection() },
                                onRefresh = { fileManagerViewModel.refreshCurrentDirectory().join() },
                                onToggleFavorite = { path ->
                                    fileManagerViewModel.toggleFavorite(path)
                                },
                                modifier = Modifier.weight(1f).clipToBounds(),
                                currentPath = targetPath.takeIf { page.searchQuery.isBlank() },
                                onSaveScrollPosition = { path, index, offset ->
                                    fileManagerViewModel.saveScrollPosition(path, index, offset)
                                },
                                initialScrollPosition = fileManagerViewModel.getScrollPosition(targetPath),
                                searchQuery = page.searchQuery
                            )
                        }
                    }
                }
            }
        }
    }

    // Overlays rendered last
    if (dialogStep == EncryptionDialogStep.OUTPUT) {
        val currentOutputUri by viewModel.currentOutputUri.collectAsStateWithLifecycle()
        OutputLocationDialog(
            currentOutputUri = currentOutputUri,
            onDismiss = { dialogStep = null },
            onConfirm = { outputUri ->
                viewModel.setCurrentOutputDirectory(outputUri)
                dialogStep = if (isDecryptionMode) EncryptionDialogStep.PASSWORD else EncryptionDialogStep.METHOD
            }
        )
    }

    if (dialogStep == EncryptionDialogStep.METHOD) {
        EncryptionMethodDialog(
            initialMethod = selectedMethod,
            onDismiss = { dialogStep = EncryptionDialogStep.OUTPUT },
            onConfirm = { method ->
                selectedMethod = method
                dialogStep = EncryptionDialogStep.PASSWORD
            }
        )
    }

    if (dialogStep == EncryptionDialogStep.PASSWORD) {
        PasswordDialog(
            uris = emptyList(),
            isFolder = selectedItems.size == 1 && selectedItems.first().isDirectory,
            onDismiss = {
                dialogStep = if (isDecryptionMode) EncryptionDialogStep.OUTPUT else EncryptionDialogStep.METHOD
            },
            onConfirm = { password, deleteOriginal ->
                dialogStep = null
                if (isDecryptionMode) {
                    viewModel.decryptDirectFiles(selectedItems.toList(), password, deleteOriginal)
                } else {
                    viewModel.encryptDirectFiles(selectedItems.toList(), password, selectedMethod, deleteOriginal)
                }
                fileManagerViewModel.clearSelection()
                onNavigateToProgress(if (isDecryptionMode) "decrypt" else "device_folders")
            },
            showDeleteOption = true,
            isDecryption = isDecryptionMode,
            viewModel = viewModel
        )
    }

    // Copy/Move destination picker dialog
    if (showCopyMoveDialog != null) {
        FolderPickerDialog(
            title = if (showCopyMoveDialog == "copy") "Copy to..." else "Move to...",
            currentDirectory = currentDirectory,
            onDismiss = { showCopyMoveDialog = null },
            onConfirm = { destinationDir ->
                val operation = showCopyMoveDialog
                showCopyMoveDialog = null
                val selectedFiles = selectedItems.toList()
                if (operation == "copy") {
                    fileManagerViewModel.batchCopy(selectedFiles, destinationDir)
                } else {
                    fileManagerViewModel.batchMove(selectedFiles, destinationDir)
                }
            }
        )
    }

    // Delete confirmation dialog
    if (showDeleteConfirm) {
        DeleteConfirmationDialog(
            fileCount = selectedItems.size,
            onDismiss = { showDeleteConfirm = false },
            onConfirm = {
                showDeleteConfirm = false
                fileManagerViewModel.batchDelete(selectedItems.toList())
            }
        )
    }

    // Batch operation result snackbar
    LaunchedEffect(batchOperationResult) {
        batchOperationResult?.let {
            snackbarHostState.showSnackbar(it.message)
            fileManagerViewModel.clearBatchOperationResult()
        }
    }

    LaunchedEffect(error) {
        error?.let { snackbarHostState.showSnackbar(it) }
    }

    // File preview sheet
    previewFileItem?.let { file ->
        FilePreviewSheet(
            fileItem = file,
            onDismiss = { previewFileItem = null }
        )
    }
}

private fun isTextFile(fileName: String): Boolean {
    val textExtensions = listOf("txt", "md", "json", "xml", "html", "htm", "csv", "log", "java", "kt", "js", "ts", "py", "cpp", "c", "h", "css", "scss", "yaml", "yml", "toml", "ini", "cfg", "conf", "sh", "bat", "ps1", "sql", "php", "rb", "go", "rs", "swift")
    val extension = fileName.substringAfterLast('.', "").lowercase()
    return extension in textExtensions
}


@Composable
private fun FileBrowserPermissionRequest(onRequest: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(R.string.storage_access_required),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.grant_permission_browse),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onRequest) {
            Text(stringResource(R.string.grant_permission))
        }
    }
}
