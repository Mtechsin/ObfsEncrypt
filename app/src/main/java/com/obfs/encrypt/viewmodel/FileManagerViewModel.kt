package com.obfs.encrypt.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.app.Application
import android.content.Intent
import android.os.Environment
import android.os.storage.StorageManager
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.obfs.encrypt.data.AppDirectoryManager
import com.obfs.encrypt.data.FileOperations
import com.obfs.encrypt.data.QuickAccessRepository
import com.obfs.encrypt.data.RecentFoldersRepository
import com.obfs.encrypt.data.SettingsRepository
import com.obfs.encrypt.performance.TraceSection
import com.obfs.encrypt.performance.TraceSections
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

data class FileItem(
    val file: File,
    val isDirectory: Boolean,
    val name: String,
    val size: Long,
    val lastModified: Long
)

enum class SortOption {
    NAME,
    DATE,
    SIZE,
    TYPE
}

@HiltViewModel
class FileManagerViewModel @Inject constructor(
    application: Application,
    private val settingsRepository: SettingsRepository,
    private val quickAccessRepository: QuickAccessRepository,
    private val recentFoldersRepository: RecentFoldersRepository,
    private val appDirectoryManager: AppDirectoryManager
) : AndroidViewModel(application) {

    private val rootDirectory = Environment.getExternalStorageDirectory()
    
    private val rootDirectories: List<File> by lazy {
        val roots = mutableListOf<File>()
        
        roots.add(rootDirectory)
        
        appDirectoryManager.getAppDirectory()?.let { roots.add(it) }
        
        // Fixed HIGH-04: StorageVolume.directory is API 30+. On API 24-29 the
        // method doesn't exist, throwing NoSuchMethodError (an Error, not an
        // Exception), which escaped `catch (_: Exception)` and crashed first
        // access of rootDirectories. Guard by SDK and catch Throwable.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            try {
                val storageManager = application.getSystemService(StorageManager::class.java)
                storageManager?.storageVolumes?.forEach { volume ->
                    try {
                        volume.directory?.let { dir ->
                            if (!roots.any { it.absolutePath.startsWith(dir.absolutePath) }) {
                                roots.add(dir)
                            }
                        }
                    } catch (_: Throwable) {
                        // Skip volumes that can't be resolved on this device.
                    }
                }
            } catch (_: Throwable) {}
        }
        
        roots
    }

    private val _currentDirectory = MutableStateFlow(rootDirectory)
    val currentDirectory: StateFlow<File> = _currentDirectory.asStateFlow()

    private val _filesAndFolders = MutableStateFlow<List<FileItem>>(emptyList())
    val filesAndFolders: StateFlow<List<FileItem>> = _filesAndFolders.asStateFlow()

    private val _selectedItems = MutableStateFlow<Set<File>>(emptySet())
    val selectedItems: StateFlow<Set<File>> = _selectedItems.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _sortOrder = MutableStateFlow(SortOption.NAME)
    val sortOrder: StateFlow<SortOption> = _sortOrder.asStateFlow()

    private val _sortAscending = MutableStateFlow(true)
    val sortAscending: StateFlow<Boolean> = _sortAscending.asStateFlow()

    private val _favoritePaths = MutableStateFlow<Set<String>>(emptySet())
    val favoritePaths: StateFlow<Set<String>> = _favoritePaths.asStateFlow()

    private val _recentFolders = MutableStateFlow<List<String>>(emptyList())
    val recentFolders: StateFlow<List<String>> = _recentFolders.asStateFlow()

    private val _batchOperationResult = MutableStateFlow<BatchOperationResult?>(null)
    val batchOperationResult: StateFlow<BatchOperationResult?> = _batchOperationResult.asStateFlow()
    private val _isBatchRunning = MutableStateFlow(false)
    val isBatchRunning: StateFlow<Boolean> = _isBatchRunning.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<List<FileItem>?>(null)
    val searchResults: StateFlow<List<FileItem>?> = _searchResults.asStateFlow()

    private val _isSearching = MutableStateFlow(false)
    val isSearching: StateFlow<Boolean> = _isSearching.asStateFlow()

    private val _searchSubfolders = MutableStateFlow(false)
    val searchSubfolders: StateFlow<Boolean> = _searchSubfolders.asStateFlow()

    private val searchRevision = MutableStateFlow(0)
    private var batchJob: Job? = null

    // Performance: Cache for directory listings to avoid redundant disk reads
    private val directoryCache = LinkedHashMap<String, List<FileItem>>(16, 0.75f, true)
    private val maxCacheSize = 50
    private val maxCachedRows = 10_000

    private fun cacheListing(path: String, rows: List<FileItem>) {
        directoryCache.remove(path)
        if (rows.size > maxCachedRows) return
        directoryCache[path] = rows
        var totalRows = directoryCache.values.sumOf { it.size }
        val oldest = directoryCache.values.iterator()
        while (directoryCache.size > maxCacheSize || totalRows > maxCachedRows) {
            totalRows -= oldest.next().size
            oldest.remove()
        }
    }

    // Scroll position persistence across navigation
    private val scrollPositions = mutableMapOf<String, Pair<Int, Int>>()

    // Performance: Debounce rapid navigation
    private var loadJob: Job? = null
    private var loadRevision = 0

    init {
        // Load sort preferences from settings
        viewModelScope.launch {
            val order = runCatching {
                SortOption.valueOf(settingsRepository.fileSortOrder.first())
            }.getOrDefault(SortOption.NAME)
            val ascending = settingsRepository.fileSortAscending.first()
            if (order != _sortOrder.value || ascending != _sortAscending.value) {
                _sortOrder.value = order
                _sortAscending.value = ascending
                directoryCache.clear()
                refreshCurrentDirectory()
            }
        }
        // Load favorite paths
        viewModelScope.launch {
            quickAccessRepository.favoritePaths.collect { favorites ->
                _favoritePaths.value = favorites
            }
        }
        // Load recent folders
        viewModelScope.launch {
            recentFoldersRepository.recentFolders.collect { folders ->
                _recentFolders.value = folders
            }
        }
        loadDirectory(rootDirectory)
        setupSearchFlow()
    }

    private fun setupSearchFlow() {
        viewModelScope.launch {
            combine(_searchQuery, _searchSubfolders, _currentDirectory, searchRevision) {
                query, subfolders, directory, _ -> Triple(query, subfolders, directory)
            }.collectLatest { (query, subfolders, directory) ->
                if (query.isBlank()) {
                    _searchResults.value = null
                } else {
                    _isSearching.value = true
                    _searchResults.value = try {
                        if (subfolders) {
                            delay(300)
                            withContext(Dispatchers.IO) {
                                val results = mutableListOf<FileItem>()
                                searchRecursive(directory, query, results, mutableSetOf())
                                results.sortWith(getComparator(_sortOrder.value, _sortAscending.value))
                                results
                            }
                        } else {
                            // Filtering preserves the displayed order. Wait for any refresh or sort.
                            _isLoading.first { !it }
                            val rows = _filesAndFolders.value
                            withContext(Dispatchers.IO) {
                                if (!directory.isDirectory || !directory.canRead()) {
                                    throw java.io.IOException("Cannot read folder: ${directory.name}")
                                }
                                val context = currentCoroutineContext()
                                rows.filter {
                                    context.ensureActive()
                                    it.name.contains(query, ignoreCase = true)
                                }
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        _error.value = error.localizedMessage ?: "Could not search folder"
                        emptyList()
                    }
                }
                _isSearching.value = false
            }
        }
    }

    fun updateSearchQuery(query: String) {
        if (query == _searchQuery.value) return
        _searchQuery.value = query
        _searchResults.value = null
        _isSearching.value = query.isNotBlank()
    }

    fun toggleSearchSubfolders() {
        _searchSubfolders.value = !_searchSubfolders.value
        if (_searchQuery.value.isNotBlank()) {
            _isSearching.value = true
        }
    }

    fun clearSearch() {
        _searchQuery.value = ""
        _searchResults.value = null
        _isSearching.value = false
        _searchSubfolders.value = false
    }

    fun saveScrollPosition(path: String, index: Int, offset: Int) {
        scrollPositions[path] = index to offset
    }

    fun getScrollPosition(path: String): Pair<Int, Int>? {
        return scrollPositions[path]
    }

    fun getCachedFiles(path: String): List<FileItem>? {
        return directoryCache[path]
    }

    fun navigateTo(directory: File) {
        if (directory.isDirectory && directory.canRead()) {
            // Track as recent folder
            viewModelScope.launch {
                recentFoldersRepository.addRecentFolder(directory.absolutePath)
            }
            loadDirectory(directory)
        } else {
            _error.value = "Cannot read directory: ${directory.name}"
        }
    }

    fun navigateToPath(path: String) {
        val directory = File(path)
        if (directory.exists() && directory.isDirectory && directory.canRead()) {
            loadDirectory(directory)
        } else {
            _error.value = "Cannot access directory: $path"
        }
    }

    fun canNavigateUp(current: File = _currentDirectory.value): Boolean {
        return rootDirectories.any { root ->
            current.absolutePath != root.absolutePath &&
                current.absolutePath.startsWith(root.absolutePath + File.separator)
        }
    }

    fun navigateUp(): Boolean {
        if (!canNavigateUp()) return false
        
        val current = _currentDirectory.value
        val parent = current.parentFile
        if (parent != null) {
            loadDirectory(parent)
            return true
        }
        return false
    }

    fun isAtRoot(): Boolean = !canNavigateUp()

    fun toggleSelection(file: File) {
        if (!file.exists()) return
        val currentSelected = _selectedItems.value.toMutableSet()
        if (currentSelected.contains(file)) {
            currentSelected.remove(file)
        } else {
            currentSelected.add(file)
        }
        _selectedItems.value = currentSelected
    }

    fun clearSelection() {
        _selectedItems.value = emptySet()
    }

    fun selectAll() {
        selectFiles(_filesAndFolders.value)
    }

    fun selectFiles(items: Collection<FileItem>) {
        _selectedItems.value = items.asSequence()
            .filterNot { it.isDirectory }
            .map { it.file }
            .toSet()
    }

    fun invertSelection() {
        val selected = _selectedItems.value
        _selectedItems.value = _filesAndFolders.value.mapNotNullTo(linkedSetOf()) {
            if (it.isDirectory || it.file in selected) null else it.file
        }
    }

    fun selectNone() {
        clearSelection()
    }

    fun setSortOrder(sortOrder: SortOption) {
        _sortOrder.value = sortOrder
        directoryCache.clear()
        viewModelScope.launch {
            settingsRepository.setFileSortOrder(sortOrder.name)
        }
        resortCurrentDirectory()
    }

    fun toggleSortAscending() {
        _sortAscending.value = !_sortAscending.value
        directoryCache.clear()
        viewModelScope.launch {
            settingsRepository.setFileSortAscending(_sortAscending.value)
        }
        resortCurrentDirectory()
    }

    private fun resortCurrentDirectory() {
        if (_isLoading.value || _error.value != null) {
            refreshCurrentDirectory()
            return
        }
        val rows = _filesAndFolders.value
        val comparator = getComparator(_sortOrder.value, _sortAscending.value)
        val revision = ++loadRevision
        _isLoading.value = true
        searchRevision.value++
        loadJob = viewModelScope.launch {
            try {
                val sorted = withContext(Dispatchers.Default) { rows.sortedWith(comparator) }
                _filesAndFolders.value = sorted
                cacheListing(_currentDirectory.value.absolutePath, sorted)
            } finally {
                if (revision == loadRevision) _isLoading.value = false
            }
        }
    }

    fun toggleFavorite(path: String) {
        viewModelScope.launch {
            quickAccessRepository.toggleFavorite(path)
        }
    }

    fun isFavorite(path: String): Boolean {
        return path in _favoritePaths.value
    }

    fun clearRecentFolders() {
        viewModelScope.launch {
            recentFoldersRepository.clearRecentFolders()
        }
    }

    // ──────────────────────────────────────────────────────────────────────
    // Batch Operations
    // ──────────────────────────────────────────────────────────────────────

    fun batchDelete(files: List<File>) = runBatch(files, "Delete") { file ->
        if (!file.deleteRecursively()) throw java.io.IOException("Could not delete file")
    }

    fun batchCopy(files: List<File>, destinationDir: File) = runBatch(files, "Copy") { file ->
        FileOperations.transfer(file, destinationDir, move = false)
    }

    fun batchMove(files: List<File>, destinationDir: File) = runBatch(files, "Move") { file ->
        FileOperations.transfer(file, destinationDir, move = true)
    }

    private fun runBatch(files: List<File>, operation: String, action: (File) -> Unit) {
        if (files.isEmpty() || batchJob?.isActive == true) return
        _isBatchRunning.value = true
        batchJob = viewModelScope.launch {
            val uniqueFiles = files.distinct()
            val succeeded = mutableSetOf<File>()
            var failureReason: String? = null
            try {
                withContext(Dispatchers.IO) {
                    uniqueFiles.forEach { file ->
                        currentCoroutineContext().ensureActive()
                        try {
                            action(file)
                            succeeded.add(file)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            if (failureReason == null) failureReason = error.localizedMessage
                            // Failed sources stay selected so the user can retry.
                        }
                    }
                }
                _selectedItems.value = _selectedItems.value - succeeded
                _batchOperationResult.value = BatchOperationResult(
                    succeeded.size, uniqueFiles.size - succeeded.size, operation, failureReason
                )
            } finally {
                _isBatchRunning.value = false
                directoryCache.clear()
                refreshCurrentDirectory()
            }
        }
    }

    /** Share selected files through a temporary URI grant. */
    fun batchShare(files: List<File>, context: android.content.Context): Intent? {
        if (files.isEmpty()) return null
        
        val uris = files.mapNotNull { file ->
            try {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
            } catch (e: Exception) {
                null
            }
        }
        
        if (uris.size != files.size) {
            _error.value = "Could not share all selected files"
            return null
        }
        
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            clipData = android.content.ClipData.newRawUri("Files", uris.first()).apply {
                uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        
        return intent
    }

    fun clearBatchOperationResult() {
        _batchOperationResult.value = null
    }

    /**
     * Search files recursively in the current directory and subdirectories.
     */
    private suspend fun searchRecursive(directory: File, query: String, results: MutableList<FileItem>, visited: MutableSet<String>) {
        try {
            currentCoroutineContext().ensureActive()
            if (!visited.add(directory.canonicalPath)) return
            val files = directory.listFiles() ?: return
            files.forEach { file ->
                currentCoroutineContext().ensureActive()
                val isDir = file.isDirectory
                if (file.name.contains(query, ignoreCase = true)) {
                    results.add(
                        FileItem(
                            file = file,
                            isDirectory = isDir,
                            name = file.name,
                            size = if (isDir) 0L else file.length(),
                            lastModified = file.lastModified()
                        )
                    )
                }
                if (isDir && file.canRead()) {
                    searchRecursive(file, query, results, visited)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            // Skip inaccessible directories
        }
    }

    fun loadCurrentDirectory() {
        loadDirectory(_currentDirectory.value)
    }

    fun refreshCurrentDirectory(): Job = loadDirectory(_currentDirectory.value, forceRefresh = true)

    /**
     * Load directory with caching and debouncing for performance.
     */
    private fun loadDirectory(directory: File, forceRefresh: Boolean = false): Job {
        val changedDirectory = directory.absolutePath != _currentDirectory.value.absolutePath
        if (!forceRefresh && !changedDirectory) {
            loadJob?.takeIf { it.isActive }?.let { return it }
        }

        val revision = ++loadRevision
        loadJob?.cancel()
        if (changedDirectory) {
            clearSearch()
            clearSelection()
            _filesAndFolders.value = directoryCache[directory.absolutePath].orEmpty()
        }
        _error.value = null
        _currentDirectory.value = directory
        _isLoading.value = true
        if (forceRefresh) searchRevision.value++

        // Show cached rows immediately, then check their contents on disk.
        return viewModelScope.launch {
            try {
                val (items, missingSelections) = withContext(Dispatchers.IO) {
                    TraceSection.trace(TraceSections.FILE_LOAD) {
                        val children = directory.listFiles()
                            ?: throw java.io.IOException("Cannot read folder: ${directory.name}")
                        val listedItems = children.mapTo(ArrayList<FileItem>(children.size)) { file ->
                            currentCoroutineContext().ensureActive()
                            val isDirectory = file.isDirectory
                            FileItem(file, isDirectory, file.name,
                                if (isDirectory) 0L else file.length(), file.lastModified())
                        }
                        listedItems.sortWith(getComparator(_sortOrder.value, _sortAscending.value))
                        val missing = _selectedItems.value.filterNot { it.exists() }.toSet()
                        listedItems to missing
                    }
                }
                cacheListing(directory.absolutePath, items)
                _filesAndFolders.value = items
                if (missingSelections.isNotEmpty()) {
                    _selectedItems.value -= missingSelections
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _error.value = error.localizedMessage ?: "Could not load folder"
            } finally {
                if (revision == loadRevision) _isLoading.value = false
            }
        }.also { loadJob = it }
    }
    /**
     * Clear directory cache to free memory.
     * Call this when leaving the file browser or on low memory.
     */
    fun clearCache() {
        directoryCache.clear()
    }
    
    /**
     * Trim cache to specified size.
     */
    fun trimCache(maxSize: Int = 20) {
        val keysToRemove = directoryCache.keys.take((directoryCache.size - maxSize.coerceAtLeast(0)).coerceAtLeast(0))
        keysToRemove.forEach { directoryCache.remove(it) }
    }

    /**
     * Get comparator for sorting files based on sort option and order.
     */
    private fun getComparator(sortOrder: SortOption, ascending: Boolean): Comparator<FileItem> {
        val byName = compareBy<FileItem> { it.name.lowercase(java.util.Locale.ROOT) }
        val byValue = when (sortOrder) {
            SortOption.NAME -> byName
            SortOption.DATE -> compareBy<FileItem> { it.lastModified }.then(byName)
            SortOption.SIZE -> compareBy<FileItem> { it.size }.then(byName)
            SortOption.TYPE -> compareBy<FileItem> {
                it.name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
            }.then(byName)
        }
        return compareBy<FileItem> { !it.isDirectory }
            .then(if (ascending) byValue else byValue.reversed())
    }
}

data class BatchOperationResult(
    val successCount: Int,
    val failCount: Int,
    val operation: String,
    val failureReason: String? = null
) {
    val isSuccess: Boolean get() = failCount == 0
    val totalCount: Int get() = successCount + failCount
    val message: String get() = "$operation: $successCount/$totalCount succeeded" +
        if (failCount > 0 && failureReason != null) ". $failureReason" else ""
}
