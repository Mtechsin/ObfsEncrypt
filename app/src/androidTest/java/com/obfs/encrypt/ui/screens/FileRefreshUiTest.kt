package com.obfs.encrypt.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import com.obfs.encrypt.ui.components.optimized.FileListRefresh
import com.obfs.encrypt.ui.components.optimized.EmptyDirectoryContent
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalMaterial3Api::class)
class FileRefreshUiTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var refreshState: PullToRefreshState
    private val refreshing = AtomicBoolean()
    private val refreshCount = AtomicInteger()
    private val visibleRefreshes = AtomicInteger()

    private fun showFolder(empty: Boolean = false, onRefresh: suspend () -> Unit = {}) {
        rule.setContent {
            refreshState = rememberPullToRefreshState()
            FileListRefresh(
                directory = "/folder",
                onRefresh = {
                    refreshCount.incrementAndGet()
                    onRefresh()
                },
                state = refreshState,
                modifier = Modifier.fillMaxSize().testTag("file_refresh")
            ) { busy ->
                SideEffect {
                    val wasRefreshing = refreshing.getAndSet(busy)
                    if (busy && !wasRefreshing) visibleRefreshes.incrementAndGet()
                }
                if (empty) {
                    EmptyDirectoryContent()
                } else {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        repeat(32) { Text("File ${it + 1}", Modifier.height(64.dp)) }
                    }
                }
            }
        }
    }

    @Test fun fastRefreshRetractsThenWorksAgain() {
        showFolder()
        repeat(2) { index ->
            pullToRefresh()
            rule.waitUntil(5000) { visibleRefreshes.get() == index + 1 }
            awaitHiddenIndicator()
            assertEquals(index + 1, refreshCount.get())
        }
    }

    @Test fun shortPullRetractsAndEmptyFolderCanStillRefresh() {
        showFolder(empty = true)
        rule.onNodeWithTag("file_refresh").performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 52f, durationMillis = 200)
        }
        awaitHiddenIndicator()
        assertEquals(0, refreshCount.get())

        pullToRefresh()
        rule.waitUntil(5000) { visibleRefreshes.get() == 1 }
        awaitHiddenIndicator()
        assertEquals(1, refreshCount.get())
    }

    @Test fun slowRefreshStaysVisibleUntilReloadEnds() {
        val reload = CompletableDeferred<Unit>()
        showFolder { reload.await() }
        pullToRefresh()
        rule.waitUntil(5000) { refreshCount.get() == 1 && refreshing.get() }
        rule.mainClock.advanceTimeBy(600)
        rule.runOnIdle {
            assertTrue(refreshing.get())
            assertTrue(refreshState.distanceFraction > 0.9f)
        }
        reload.complete(Unit)
        awaitHiddenIndicator()
    }

    private fun pullToRefresh() {
        rule.onNodeWithTag("file_refresh").performTouchInput {
            swipeDown(startY = height * 0.2f, endY = height * 0.8f, durationMillis = 400)
        }
    }

    private fun awaitHiddenIndicator() {
        rule.waitUntil(5000) { !refreshing.get() && refreshState.distanceFraction < 0.01f }
    }
}
