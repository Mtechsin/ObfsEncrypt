package com.obfs.encrypt.ui.components.optimized

import androidx.compose.ui.geometry.Offset

import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.obfs.encrypt.ui.components.SearchHighlightText
import com.obfs.encrypt.viewmodel.FileItem
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun OptimizedFileList(
    filesAndFolders: List<FileItem>,
    selectedItems: Set<File>,
    isLoading: Boolean,
    favoritePaths: Set<String> = emptySet(),
    onFileClick: (FileItem) -> Unit,
    onFileLongClick: (FileItem) -> Unit,
    onToggleSelect: (File) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onRefresh: suspend () -> Unit,
    onToggleFavorite: (String) -> Unit = {},
    onFilePreview: (FileItem) -> Unit = {},
    onFolderClick: ((FileItem, Rect?) -> Unit)? = null,
    modifier: Modifier = Modifier,
    currentPath: String? = null,
    onSaveScrollPosition: ((String, Int, Int) -> Unit)? = null,
    initialScrollPosition: Pair<Int, Int>? = null,
    searchQuery: String = ""
) {
    val listState = key(currentPath) {
        rememberLazyListState(
            initialFirstVisibleItemIndex = initialScrollPosition?.first ?: 0,
            initialFirstVisibleItemScrollOffset = initialScrollPosition?.second ?: 0
        )
    }
    val hasSelection = selectedItems.isNotEmpty()
    val selectableFileCount = remember(filesAndFolders) { filesAndFolders.count { !it.isDirectory } }
    val saveScrollPosition by rememberUpdatedState(onSaveScrollPosition)

    DisposableEffect(currentPath, listState) {
        onDispose {
            if (currentPath != null && listState.layoutInfo.totalItemsCount > 0) {
                saveScrollPosition?.invoke(
                    currentPath, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset
                )
            }
        }
    }

    FileListRefresh(
        directory = currentPath,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize()
    ) { isRefreshing ->
        if (isLoading && filesAndFolders.isEmpty() && !isRefreshing) {
            // First load — centered spinner, no indicator
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 2.dp
                )
            }
        } else if (filesAndFolders.isEmpty()) {
            EmptyDirectoryContent()
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                if (selectableFileCount > 0) {
                    item(key = "selection_actions", contentType = "selection_actions") {
                        FolderSelectionActions(
                            fileCount = selectableFileCount,
                            hasSelection = hasSelection,
                            onSelectAll = onSelectAll,
                            onClearSelection = onClearSelection
                        )
                    }
                }

                items(
                    items = filesAndFolders,
                    key = { it.file.absolutePath },
                    contentType = { item ->
                        if (item.isDirectory) "folder"
                        else when (item.name.substringAfterLast('.', "").lowercase()) {
                            "jpg", "jpeg", "png", "gif", "bmp", "webp", "svg", "heic", "raw" -> "image"
                            "mp4", "avi", "mkv", "mov", "wmv", "flv", "webm", "m4v" -> "video"
                            "mp3", "wav", "flac", "aac", "ogg", "wma", "m4a" -> "audio"
                            else -> "file"
                        }
                    }
                ) { item ->
                    val isSelected = selectedItems.contains(item.file)
                    val isFavorite = item.file.absolutePath in favoritePaths
                    DisposableKeyedFileItem(
                        item = item,
                        isSelected = isSelected,
                        hasSelection = hasSelection,
                        hasAnySelection = hasSelection,
                        isFavorite = isFavorite,
                        onClick = { onFileClick(item) },
                        onLongClick = { onFileLongClick(item) },
                        onToggleSelect = { onToggleSelect(item.file) },
                        onToggleFavorite = { onToggleFavorite(item.file.absolutePath) },
                        onThumbnailClick = { onFilePreview(item) },
                        onFolderClick = onFolderClick,
                        searchQuery = searchQuery
                    )
                }
            }
        }
    }
}

private const val MinimumRefreshIndicatorMillis = 300L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FileListRefresh(
    directory: String?,
    onRefresh: suspend () -> Unit,
    modifier: Modifier = Modifier,
    state: PullToRefreshState = key(directory) { rememberPullToRefreshState() },
    content: @Composable BoxScope.(isRefreshing: Boolean) -> Unit
) {
    key(directory) {
        var isRefreshing by remember { mutableStateOf(false) }
        val refresh by rememberUpdatedState(onRefresh)
        LaunchedEffect(isRefreshing) {
            if (!isRefreshing) return@LaunchedEffect
            try {
                // Keep the busy state visible even when the directory read finishes in one frame.
                coroutineScope {
                    val indicator = launch { delay(MinimumRefreshIndicatorMillis) }
                    refresh()
                    indicator.join()
                }
            } finally {
                isRefreshing = false
            }
        }

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { isRefreshing = true },
            modifier = modifier.clipToBounds(),
            state = state
        ) {
            content(isRefreshing)
        }
    }
}

@Composable
private fun FolderSelectionActions(
    fileCount: Int,
    hasSelection: Boolean,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasSelection) {
            TextButton(onClick = onClearSelection) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Clear")
            }
            Spacer(modifier = Modifier.width(8.dp))
        }
        FilledTonalButton(
            onClick = onSelectAll,
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(
                imageVector = Icons.Default.SelectAll,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Select all ($fileCount)")
        }
    }
}


/**
 * Disposable wrapper for file items to ensure proper cleanup and recomposition optimization.
 */
@Composable
private fun DisposableKeyedFileItem(
    item: FileItem,
    isSelected: Boolean,
    hasSelection: Boolean,
    hasAnySelection: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onThumbnailClick: () -> Unit,
    onFolderClick: ((FileItem, Rect?) -> Unit)? = null,
    searchQuery: String = ""
) {
    val coroutineScope = rememberCoroutineScope()
    // Use remember to cache expensive computations
    val dateString = remember(item.lastModified) {
        SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date(item.lastModified))
    }

    val context = LocalContext.current
    val sizeString = remember(item.size) {
        if (item.isDirectory) "" else android.text.format.Formatter.formatShortFileSize(context, item.size)
    }

    val fileType = remember(item.name, item.isDirectory) {
        getFileType(item.name, item.isDirectory)
    }

    OptimizedFileItemRow(
        item = item,
        isSelected = isSelected,
        hasSelection = hasSelection,
        hasAnySelection = hasAnySelection,
        isFavorite = isFavorite,
        dateString = dateString,
        sizeString = sizeString,
        fileType = fileType,
        onClick = onClick,
        onLongClick = onLongClick,
        onToggleSelect = onToggleSelect,
        onToggleFavorite = onToggleFavorite,
        onThumbnailClick = onThumbnailClick,
        onFolderClick = onFolderClick,
        searchQuery = searchQuery
    )
}

/**
 * Highly optimized file item row with minimal recomposition.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OptimizedFileItemRow(
    item: FileItem,
    isSelected: Boolean,
    hasSelection: Boolean,
    hasAnySelection: Boolean,
    isFavorite: Boolean,
    dateString: String,
    sizeString: String,
    fileType: FileType,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
    onThumbnailClick: () -> Unit,
    onFolderClick: ((FileItem, Rect?) -> Unit)? = null,
    searchQuery: String = ""
) {
    val isImage = fileType == FileType.IMAGE
    val fileColor = getColorForFileType(fileType)
    val isFolder = item.isDirectory

    // Store folder bounds for legacy animation if needed, but we prefer Container Transform
    var folderBounds by remember { mutableStateOf<Rect?>(null) }

    Surface(
        modifier = Modifier
            .fillMaxWidth(),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        } else {
            Color.Transparent
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isFolder && onFolderClick != null) {
                        Modifier.onGloballyPositioned { coordinates ->
                            val topLeft = coordinates.localToRoot(Offset.Zero)
                            val bottomRight = coordinates.localToRoot(Offset(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
                            folderBounds = Rect(topLeft.x, topLeft.y, bottomRight.x, bottomRight.y)
                        }
                    } else {
                        Modifier
                    }
                )
                .combinedClickable(
                    onClick = {
                        if (isFolder && onFolderClick != null) {
                            onFolderClick(item, folderBounds)
                        } else {
                            onClick()
                        }
                    },
                    onLongClick = onLongClick,
                    indication = androidx.compose.foundation.LocalIndication.current,
                    interactionSource = remember { MutableInteractionSource() }
                )
                .background(
                    if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                    } else {
                        Color.Transparent
                    }
                )
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // File type icon or image preview with performance optimizations
            if (isImage && !item.isDirectory) {
                // Performance: Use cached image loading with memory optimization
                // Click on thumbnail opens preview, click on row selects
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onThumbnailClick)
                ) {
                    OptimizedImageThumbnail(
                        file = item.file,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                // Show file type icon with minimalist design
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .then(if (!item.isDirectory) Modifier.clickable(onClick = onThumbnailClick) else Modifier)
                        .background(
                            if (isSelected) {
                                fileColor.copy(alpha = 0.2f)
                            } else {
                                fileColor.copy(alpha = 0.08f)
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = getIconForFileType(fileType),
                        contentDescription = null,
                        tint = if (isSelected) fileColor else fileColor.copy(alpha = 0.9f),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            // File info column
            Column(modifier = Modifier.weight(1f)) {
                if (searchQuery.isNotBlank()) {
                    SearchHighlightText(
                        text = item.name,
                        query = searchQuery,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else if (item.isDirectory) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        lineHeight = 20.sp
                    )
                }
                
                Spacer(modifier = Modifier.height(4.dp))
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = dateString,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    if (!item.isDirectory && sizeString.isNotEmpty()) {
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            text = sizeString,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f)
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Favorite star icon - skip animation during scroll for performance
            val starVisible = !hasAnySelection && item.isDirectory

            if (starVisible) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier
                        .size(48.dp)
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                        tint = if (isFavorite) {
                            Color(0xFFFFD700)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Checkbox - skip animation during scroll for performance
            if (hasAnySelection && !item.isDirectory) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = fileColor,
                        uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                )
            }
        }
    }
}

/**
 * Optimized image thumbnail with Coil caching and memory management.
 */
@Composable
private fun OptimizedImageThumbnail(
    file: File,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val request = remember(context, file) {
        coil.request.ImageRequest.Builder(context)
            .data(file)
            .size(64)
            .memoryCacheKey(file.absolutePath)
            .diskCacheKey(file.absolutePath)
            .build()
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = request,
            contentDescription = file.name,
            modifier = Modifier.fillMaxSize(),
            error = painterResource(android.R.drawable.ic_menu_gallery),
            placeholder = painterResource(android.R.drawable.ic_menu_gallery)
        )
    }
}


/**
 * Empty directory state with optimized composition.
 */
@Composable
fun EmptyDirectoryContent() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(100.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "No files here",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "This folder doesn't contain any files or subfolders",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

/**
 * File type enumeration for icon and color selection.
 */
enum class FileType {
    FOLDER,
    IMAGE,
    VIDEO,
    AUDIO,
    DOCUMENT,
    APK,
    ARCHIVE,
    UNKNOWN
}

/**
 * Determines file type from name - optimized with early exit.
 */
fun getFileType(fileName: String, isDirectory: Boolean): FileType {
    if (isDirectory) return FileType.FOLDER

    val extension = fileName.substringAfterLast('.', "").lowercase(Locale.getDefault())

    return when (extension) {
        in listOf("jpg", "jpeg", "png", "gif", "bmp", "webp", "svg", "heic", "raw") -> FileType.IMAGE
        in listOf("mp4", "avi", "mkv", "mov", "wmv", "flv", "webm", "m4v") -> FileType.VIDEO
        in listOf("mp3", "wav", "flac", "aac", "ogg", "wma", "m4a") -> FileType.AUDIO
        in listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt") -> FileType.DOCUMENT
        "apk" -> FileType.APK
        in listOf("zip", "rar", "7z", "tar", "gz", "bz2") -> FileType.ARCHIVE
        else -> FileType.UNKNOWN
    }
}

/**
 * Returns appropriate icon for file type - optimized with when expression.
 */
@Composable
fun getIconForFileType(fileType: FileType): ImageVector {
    return when (fileType) {
        FileType.FOLDER -> Icons.Outlined.Folder
        FileType.IMAGE -> Icons.Outlined.Image
        FileType.VIDEO -> Icons.Outlined.Videocam
        FileType.AUDIO -> Icons.Outlined.MusicNote
        FileType.DOCUMENT -> Icons.AutoMirrored.Outlined.InsertDriveFile
        FileType.APK -> Icons.Outlined.Android
        FileType.ARCHIVE -> Icons.Outlined.FolderZip
        FileType.UNKNOWN -> Icons.AutoMirrored.Outlined.InsertDriveFile
    }
}

/**
 * Returns accent color for file type.
 */
@Composable
fun getColorForFileType(fileType: FileType): Color {
    return when (fileType) {
        FileType.FOLDER -> MaterialTheme.colorScheme.primary
        FileType.IMAGE -> MaterialTheme.colorScheme.secondary
        FileType.VIDEO -> MaterialTheme.colorScheme.tertiary
        FileType.AUDIO -> MaterialTheme.colorScheme.secondary
        FileType.DOCUMENT -> MaterialTheme.colorScheme.tertiary
        FileType.APK -> MaterialTheme.colorScheme.primary
        FileType.ARCHIVE -> MaterialTheme.colorScheme.secondary
        FileType.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

/**
 * Spring spec optimized for Material 3 animations.
 */
private fun Material3SpringSpec(): androidx.compose.animation.core.AnimationSpec<Float> = androidx.compose.animation.core.spring(
    dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
    stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
)
