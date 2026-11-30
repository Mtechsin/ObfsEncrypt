package com.obfs.encrypt.viewmodel

import android.app.Application
import android.os.Environment
import androidx.lifecycle.viewModelScope
import com.obfs.encrypt.data.*
import com.obfs.encrypt.performance.TraceSection
import io.mockk.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Executors

@OptIn(ExperimentalCoroutinesApi::class)
class FileBrowserRegressionTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private val mainDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private lateinit var viewModel: FileManagerViewModel
    private lateinit var root: File
    private lateinit var child: File

    @Before fun setup() = runBlocking {
        Dispatchers.setMain(mainDispatcher)
        root = temporaryFolder.root
        child = File(root, "folder").apply { mkdir() }
        File(root, "a.txt").writeText("a")
        File(root, "z.txt").writeText("longer")
        mockkStatic(Environment::class)
        every { Environment.getExternalStorageDirectory() } returns root
        mockkObject(TraceSection)
        every { TraceSection.begin(any()) } just Runs
        every { TraceSection.end() } just Runs
        val settings = mockk<SettingsRepository>(relaxed = true)
        every { settings.fileSortOrder } returns flowOf("NAME")
        every { settings.fileSortAscending } returns flowOf(true)
        val favorites = mockk<QuickAccessRepository>(relaxed = true)
        every { favorites.favoritePaths } returns flowOf(emptySet())
        val recents = mockk<RecentFoldersRepository>(relaxed = true)
        every { recents.recentFolders } returns flowOf(emptyList())
        val directories = mockk<AppDirectoryManager>(relaxed = true)
        every { directories.getAppDirectory() } returns null
        withContext(mainDispatcher) {
            viewModel = FileManagerViewModel(mockk<Application>(relaxed = true), settings,
                favorites, recents, directories)
        }
        awaitLoaded()
    }

    @After fun teardown() {
        if (::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        Dispatchers.resetMain()
        mainDispatcher.close()
        unmockkStatic(Environment::class)
        unmockkObject(TraceSection)
    }

    private suspend fun awaitLoaded() {
        withTimeout(5000) { viewModel.isLoading.first { !it } }
        assertNull(viewModel.error.value)
    }

    @Test fun descendingSortKeepsFoldersFirst() = runBlocking {
        withContext(mainDispatcher) { viewModel.toggleSortAscending() }
        awaitLoaded()
        assertEquals(listOf("folder", "z.txt", "a.txt"), viewModel.filesAndFolders.value.map { it.name })
    }

    @Test fun sizeSortAscendingUsesSmallestFileFirst() = runBlocking {
        withContext(mainDispatcher) { viewModel.setSortOrder(SortOption.SIZE) }
        awaitLoaded()
        assertEquals(listOf("folder", "a.txt", "z.txt"), viewModel.filesAndFolders.value.map { it.name })
    }

    @Test fun navigatingClearsSelectionAndDoesNotShowOldFiles() = runBlocking {
        withContext(mainDispatcher) {
            viewModel.toggleSelection(File(root, "a.txt"))
            viewModel.navigateTo(child)
            assertTrue(viewModel.selectedItems.value.isEmpty())
            assertTrue(viewModel.filesAndFolders.value.isEmpty())
        }
        awaitLoaded()
        assertEquals(child, viewModel.currentDirectory.value)
    }

    @Test fun returningToCachedFolderDetectsNewFiles() = runBlocking {
        withContext(mainDispatcher) { viewModel.navigateTo(child) }
        awaitLoaded()
        File(root, "new.txt").writeText("new")
        withContext(mainDispatcher) { viewModel.navigateTo(root) }
        awaitLoaded()
        assertTrue(viewModel.filesAndFolders.value.any { it.name == "new.txt" })
    }

    @Test fun rapidNavigationKeepsFinalFolderAndLoadingState() = runBlocking {
        withContext(mainDispatcher) {
            viewModel.navigateTo(child)
            viewModel.navigateTo(root)
            viewModel.navigateTo(child)
        }
        awaitLoaded()
        assertEquals(child, viewModel.currentDirectory.value)
        assertTrue(viewModel.filesAndFolders.value.isEmpty())
    }

    @Test fun clearingSearchRestoresNullResults() = runBlocking {
        withContext(mainDispatcher) { viewModel.updateSearchQuery("a.txt") }
        withTimeout(5000) { viewModel.searchResults.first { it?.size == 1 } }
        withContext(mainDispatcher) { viewModel.clearSearch() }
        delay(350)
        assertNull(viewModel.searchResults.value)
        assertFalse(viewModel.isSearching.value)
    }

    @Test fun searchingRemovedFolderReportsReadError() = runBlocking {
        withContext(mainDispatcher) { viewModel.navigateTo(child) }
        awaitLoaded()
        assertTrue(child.delete())

        withContext(mainDispatcher) { viewModel.updateSearchQuery("missing.txt") }

        val error = withTimeout(5000) { viewModel.error.first { it != null } }
        assertEquals("Cannot read folder: folder", error)
        assertFalse(withTimeout(5000) { viewModel.isSearching.first { !it } })
    }

    @Test fun copyFailureKeepsSourceSelectedAndReportsFailure() = runBlocking {
        val file = File(root, "a.txt")
        withContext(mainDispatcher) {
            viewModel.toggleSelection(file)
            viewModel.batchCopy(listOf(file), root)
        }
        val result = withTimeout(5000) { viewModel.batchOperationResult.first { it != null } }!!
        assertEquals(1, result.failCount)
        assertTrue(viewModel.selectedItems.value.contains(file))
        assertEquals("a", file.readText())
    }
}
