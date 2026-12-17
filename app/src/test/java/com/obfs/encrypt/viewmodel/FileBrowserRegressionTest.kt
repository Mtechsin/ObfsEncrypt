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
        if (::viewModel.isInitialized) runBlocking {
            viewModel.viewModelScope.coroutineContext.job.cancelAndJoin()
        }
        Dispatchers.resetMain()
        mainDispatcher.close()
        unmockkStatic(Environment::class)
        unmockkObject(TraceSection)
    }

    private suspend fun awaitLoaded() {
        withTimeout(5000) { viewModel.isLoading.first { !it } }
        assertNull(viewModel.error.value)
    }

    // Set OBFESC_BROWSER_BENCHMARK=1 and run this test with --rerun-tasks.
    @Test fun benchmarkLoadedFolder() = runBlocking {
        Assume.assumeTrue(System.getenv("OBFESC_BROWSER_BENCHMARK") == "1")
        repeat(1000) { File(root, "Photo-$it.jpg").createNewFile() }
        withContext(mainDispatcher) { viewModel.refreshCurrentDirectory() }.join()
        val sorts = mutableListOf<Long>()
        val searches = mutableListOf<Long>()
        repeat(12) { i ->
            sorts += kotlin.system.measureNanoTime {
                withContext(mainDispatcher) { viewModel.toggleSortAscending() }
                awaitLoaded()
                assertEquals(if (i % 2 == 0) "z.txt" else "a.txt", viewModel.filesAndFolders.value[1].name)
            }
            searches += kotlin.system.measureNanoTime {
                withContext(mainDispatcher) { viewModel.updateSearchQuery("photo-${i % 9 + 1}") }
                withTimeout(5000) { viewModel.searchResults.first { it?.size == 111 } }
            }
            withContext(mainDispatcher) { viewModel.clearSearch() }
        }
        fun medianMs(times: List<Long>) = times.drop(3).sorted()[4] / 1e6
        println("Median ms sort=${medianMs(sorts)} search=${medianMs(searches)}")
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

    @Test fun refreshingKeepsRowsAndCanBeAwaited() = runBlocking {
        File(root, "new.txt").writeText("new")
        val refresh = withContext(mainDispatcher) {
            val previousRows = viewModel.filesAndFolders.value
            viewModel.clearCache()
            viewModel.refreshCurrentDirectory().also {
                assertEquals(previousRows, viewModel.filesAndFolders.value)
            }
        }
        withTimeout(5000) { refresh.join() }
        assertFalse(viewModel.isLoading.value)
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

    @Test fun localSearchTracksSortingAndExplicitRefresh() = runBlocking {
        withContext(mainDispatcher) { viewModel.updateSearchQuery(".TXT") }
        suspend fun awaitNames(vararg names: String) {
            withTimeout(5000) {
                viewModel.searchResults.first { rows -> rows?.map { it.name } == names.toList() }
            }
        }
        awaitNames("a.txt", "z.txt")
        withContext(mainDispatcher) { viewModel.toggleSortAscending() }
        awaitNames("z.txt", "a.txt")
        File(root, "new.txt").writeText("new")
        withContext(mainDispatcher) { viewModel.refreshCurrentDirectory() }.join()
        awaitNames("z.txt", "new.txt", "a.txt")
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
