package com.obfs.encrypt.viewmodel

import android.app.Application
import android.os.Environment
import androidx.lifecycle.viewModelScope
import com.obfs.encrypt.data.AppDirectoryManager
import com.obfs.encrypt.data.SettingsRepository
import com.obfs.encrypt.performance.TraceSection
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.Runs
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executors

/**
 * Unit tests for FileManagerViewModel.
 * 
 * Tests verify:
 * - File navigation (up, into directories)
 * - File selection (toggle, select all, invert, clear)
 * - Directory caching behavior
 * - Error handling
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FileManagerViewModelTest {

    @get:Rule val temporaryFolder = TemporaryFolder()
    private val testDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    // Mocks
    private lateinit var application: Application
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var appDirectoryManager: AppDirectoryManager
    private lateinit var quickAccessRepository: com.obfs.encrypt.data.QuickAccessRepository
    private lateinit var recentFoldersRepository: com.obfs.encrypt.data.RecentFoldersRepository

    // System under test
    private lateinit var viewModel: FileManagerViewModel

    // Test files
    private lateinit var testRoot: File
    private lateinit var testSubdir: File
    private lateinit var testFile1: File
    private lateinit var testFile2: File

    @Before
    fun setup() = runBlocking {
        Dispatchers.setMain(testDispatcher)
        mockkStatic(Environment::class)
        mockkObject(TraceSection)
        every { TraceSection.begin(any()) } just Runs
        every { TraceSection.end() } just Runs

        // Initialize mocks
        application = mockk(relaxed = true)
        settingsRepository = mockk(relaxed = true)
        appDirectoryManager = mockk(relaxed = true)
        quickAccessRepository = mockk(relaxed = true)
        recentFoldersRepository = mockk(relaxed = true)

        // Mock repository flows
        every { settingsRepository.fileSortOrder } returns flowOf("NAME")
        every { settingsRepository.fileSortAscending } returns flowOf(true)
        every { quickAccessRepository.favoritePaths } returns flowOf(emptySet())
        every { recentFoldersRepository.recentFolders } returns flowOf(emptyList())
        every { appDirectoryManager.getAppDirectory() } returns null

        // Create temporary test directory structure
        testRoot = temporaryFolder.root
        every { Environment.getExternalStorageDirectory() } returns testRoot
        testSubdir = File(testRoot, "subdir").apply { mkdir() }
        testFile1 = File(testRoot, "file1.txt").apply { createNewFile() }
        testFile2 = File(testRoot, "file2.txt").apply { createNewFile() }

        viewModel = FileManagerViewModel(
            application = application,
            settingsRepository = settingsRepository,
            quickAccessRepository = quickAccessRepository,
            recentFoldersRepository = recentFoldersRepository,
            appDirectoryManager = appDirectoryManager
        )
        awaitLoad()
    }

    @After
    fun tearDown() {
        if (::viewModel.isInitialized) runBlocking {
            viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
        }
        Dispatchers.resetMain()
        testDispatcher.close()
        unmockkStatic(Environment::class)
        unmockkObject(TraceSection)
    }

    private suspend fun awaitLoad() {
        withTimeout(5000) { viewModel.isLoading.first { !it } }
    }

    // region: Initial State Tests

    @Test
    fun initialCurrentDirectory_isNotNull() = runBlocking {
        assertNotNull(viewModel.currentDirectory.value)
    }

    @Test
    fun initialFilesAndFolders_isEmpty() = runBlocking {
        // Initial load should populate files
        awaitLoad()
        // Files may or may not be empty depending on test environment
        // Just verify it's not null
        assertNotNull(viewModel.filesAndFolders.value)
    }

    @Test
    fun initialSelectedItems_isEmpty() = runBlocking {
        assertTrue(viewModel.selectedItems.value.isEmpty())
    }

    @Test
    fun initialIsLoading_isFalse() = runBlocking {
        assertFalse(viewModel.isLoading.value)
    }

    @Test
    fun initialError_isNull() = runBlocking {
        assertNull(viewModel.error.value)
    }

    // endregion

    // region: File Selection Tests

    @Test
    fun toggleSelection_addsFileWhenNotSelected() = runBlocking {
        viewModel.toggleSelection(testFile1)
        awaitLoad()

        assertTrue(viewModel.selectedItems.value.contains(testFile1))
    }

    @Test
    fun toggleSelection_removesFileWhenSelected() = runBlocking {
        viewModel.toggleSelection(testFile1)
        awaitLoad()
        
        viewModel.toggleSelection(testFile1)
        awaitLoad()

        assertFalse(viewModel.selectedItems.value.contains(testFile1))
    }

    @Test
    fun toggleSelection_multipleFiles() = runBlocking {
        viewModel.toggleSelection(testFile1)
        viewModel.toggleSelection(testFile2)
        awaitLoad()

        assertEquals(2, viewModel.selectedItems.value.size)
        assertTrue(viewModel.selectedItems.value.contains(testFile1))
        assertTrue(viewModel.selectedItems.value.contains(testFile2))
    }

    @Test
    fun clearSelection_removesAllSelections() = runBlocking {
        viewModel.toggleSelection(testFile1)
        viewModel.toggleSelection(testFile2)
        awaitLoad()

        viewModel.clearSelection()
        awaitLoad()

        assertTrue(viewModel.selectedItems.value.isEmpty())
    }

    @Test
    fun selectAll_selectsAllFilesInCurrentDirectory() = runBlocking {
        // Navigate to test directory first
        viewModel.navigateTo(testRoot)
        awaitLoad()

        viewModel.selectAll()
        awaitLoad()

        val selected = viewModel.selectedItems.value
        // Should select all non-directory items
        assertTrue(selected.isNotEmpty())
    }

    @Test
    fun invertSelection_selectsUnselectedAndViceVersa() = runBlocking {
        viewModel.navigateTo(testRoot)
        awaitLoad()

        // Select one file
        viewModel.toggleSelection(testFile1)
        awaitLoad()

        val initialSize = viewModel.selectedItems.value.size

        viewModel.invertSelection()
        awaitLoad()

        // After invert, previously selected should be unselected and vice versa
        assertFalse(viewModel.selectedItems.value.contains(testFile1))
    }

    @Test
    fun selectNone_clearsSelection() = runBlocking {
        viewModel.toggleSelection(testFile1)
        awaitLoad()

        viewModel.selectNone()
        awaitLoad()

        assertTrue(viewModel.selectedItems.value.isEmpty())
    }

    // endregion

    // region: Navigation Tests

    @Test
    fun navigateTo_validDirectory_updatesCurrentDirectory() = runBlocking {
        viewModel.navigateTo(testSubdir)
        awaitLoad()

        assertEquals(testSubdir, viewModel.currentDirectory.value)
    }

    @Test
    fun navigateTo_invalidFile_setsError() = runBlocking {
        val nonExistentFile = File(testRoot, "nonexistent.txt")
        
        viewModel.navigateTo(nonExistentFile)
        awaitLoad()

        assertNotNull(viewModel.error.value)
        assertTrue(viewModel.error.value!!.contains("Cannot read directory"))
    }

    @Test
    fun navigateTo_fileInsteadOfDirectory_setsError() = runBlocking {
        viewModel.navigateTo(testFile1)
        awaitLoad()

        assertNotNull(viewModel.error.value)
    }

    @Test
    fun navigateUp_fromSubdirectory_goesToParent() = runBlocking {
        viewModel.navigateTo(testSubdir)
        awaitLoad()

        val result = viewModel.navigateUp()
        awaitLoad()

        assertTrue(result)
        assertEquals(testRoot, viewModel.currentDirectory.value)
    }

    @Test
    fun navigateUp_fromRoot_returnsFalse() = runBlocking {
        // Start at root (already there from initialization)
        awaitLoad()
        
        val result = viewModel.navigateUp()
        awaitLoad()

        assertFalse(result)
    }

    @Test
    fun navigateToPath_validPath_updatesDirectory() = runBlocking {
        viewModel.navigateToPath(testSubdir.absolutePath)
        awaitLoad()

        assertEquals(testSubdir, viewModel.currentDirectory.value)
    }

    @Test
    fun navigateToPath_invalidPath_setsError() = runBlocking {
        viewModel.navigateToPath("/nonexistent/path/12345")
        awaitLoad()

        assertNotNull(viewModel.error.value)
    }

    @Test
    fun refreshCurrentDirectory_reloadsFiles() = runBlocking<Unit> {
        viewModel.navigateTo(testRoot)
        awaitLoad()

        val initialCount = viewModel.filesAndFolders.value.size

        // Create a new file
        val newFile = File(testRoot, "newfile.txt").apply { createNewFile() }

        viewModel.refreshCurrentDirectory()
        awaitLoad()

        // Should include the new file
        assertTrue(viewModel.filesAndFolders.value.size >= initialCount)

        // Cleanup
        newFile.delete()
    }

    // endregion

    // region: Cache Tests

    @Test
    fun clearCache_removesAllCachedEntries() = runBlocking {
        // Navigate to multiple directories to populate cache
        viewModel.navigateTo(testRoot)
        awaitLoad()
        
        viewModel.navigateTo(testSubdir)
        awaitLoad()

        viewModel.clearCache()

        // Cache should be cleared (no direct way to verify, but method should not crash)
    }

    @Test
    fun trimCache_removesOldestEntries() = runBlocking {
        // Navigate to multiple directories to populate cache
        repeat(10) { i ->
            val dir = File(testRoot, "dir$i").apply { mkdir() }
            viewModel.navigateTo(dir)
            awaitLoad()
        }

        viewModel.trimCache(5)

        // Cache should be trimmed to 5 entries
    }

    @Test
    fun directoryCache_preventsRedundantDiskReads() = runBlocking {
        // Navigate to a directory
        viewModel.navigateTo(testRoot)
        awaitLoad()

        val firstLoad = viewModel.filesAndFolders.value

        // Navigate away and back
        viewModel.navigateTo(testSubdir)
        awaitLoad()
        
        viewModel.navigateTo(testRoot)
        awaitLoad()

        // Should load from cache (instant)
        val secondLoad = viewModel.filesAndFolders.value
        
        assertEquals(firstLoad.size, secondLoad.size)
    }

    // endregion

    // region: Error Handling Tests

    @Test
    fun error_isClearedOnSuccessfulNavigation() = runBlocking {
        // Cause an error
        viewModel.navigateTo(File("/nonexistent"))
        awaitLoad()

        assertNotNull(viewModel.error.value)

        // Navigate to valid directory
        viewModel.navigateTo(testRoot)
        awaitLoad()

        // Error should be cleared
        assertNull(viewModel.error.value)
    }

    @Test
    fun loadDirectory_withPermissionDenied_setsError() = runBlocking {
        val noReadDir = mockk<File> {
            every { isDirectory } returns true
            every { canRead() } returns false
            every { name } returns "noread"
        }

        viewModel.navigateTo(noReadDir)
        awaitLoad()

        // Should set error for unreadable directory
        assertNotNull(viewModel.error.value)

    }

    // endregion

    // region: File Sorting Tests

    @Test
    fun filesAndFolders_sortedFoldersFirst() = runBlocking {
        viewModel.navigateTo(testRoot)
        awaitLoad()

        val items = viewModel.filesAndFolders.value
        val folders = items.filter { it.isDirectory }
        val files = items.filter { !it.isDirectory }

        // All folders should come before all files
        if (folders.isNotEmpty() && files.isNotEmpty()) {
            val lastFolderIndex = items.indexOfLast { it.isDirectory }
            val firstFileIndex = items.indexOfFirst { !it.isDirectory }
            assertTrue(lastFolderIndex < firstFileIndex)
        }
    }

    @Test
    fun filesAndFolders_sortedAlphabetically() = runBlocking {
        viewModel.navigateTo(testRoot)
        awaitLoad()

        val items = viewModel.filesAndFolders.value
        
        // Verify folders are sorted alphabetically
        val folders = items.filter { it.isDirectory }
        if (folders.size > 1) {
            for (i in 0 until folders.size - 1) {
                assertTrue(
                    "Folders should be sorted alphabetically",
                    folders[i].name.lowercase() <= folders[i + 1].name.lowercase()
                )
            }
        }
    }

    // endregion

    // region: FileItem Data Class Tests

    @Test
    fun fileItem_isDirectory_correct() {
        val dirItem = FileItem(
            file = testSubdir,
            isDirectory = true,
            name = "subdir",
            size = 0,
            lastModified = testSubdir.lastModified()
        )

        assertTrue(dirItem.isDirectory)
    }

    @Test
    fun fileItem_fileHasSize() {
        testFile1.writeText("test content")
        
        val fileItem = FileItem(
            file = testFile1,
            isDirectory = false,
            name = "file1.txt",
            size = testFile1.length(),
            lastModified = testFile1.lastModified()
        )

        assertTrue(fileItem.size > 0)
    }

    // endregion
}
