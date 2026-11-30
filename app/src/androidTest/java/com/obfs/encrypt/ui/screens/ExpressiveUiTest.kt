package com.obfs.encrypt.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.obfs.encrypt.R
import com.obfs.encrypt.ui.theme.AppTheme
import com.obfs.encrypt.ui.theme.ObfsEncryptTheme
import com.obfs.encrypt.ui.theme.ThemeMode
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ExpressiveUiTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var pager: PagerState
    private val items = listOf(
        BottomNavItem(R.string.encrypt, Icons.Default.Lock, Icons.Default.Lock),
        BottomNavItem(R.string.files, Icons.Default.Folder, Icons.Default.Folder))

    private fun showTabs(direction: LayoutDirection = LayoutDirection.Ltr) {
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                ObfsEncryptTheme(themeMode = ThemeMode.LIGHT) {
                    pager = rememberPagerState { 2 }
                    ConnectedHomeTabs(pager, items) { page ->
                        var count by rememberSaveable { mutableIntStateOf(0) }
                        Column(Modifier.fillMaxSize()) {
                            Text("Page $page")
                            Button(onClick = { count++ }) { Text("Counter $page: $count") }
                        }
                    }
                }
            }
        }
    }

    @Test fun tapsAndSwipesRetainPageState() {
        showTabs()
        rule.onNodeWithText("Counter 0: 0").performClick()
        rule.onNodeWithText("Files").performClick()
        rule.runOnIdle { assertEquals(1, pager.settledPage) }
        rule.onNodeWithText("Counter 1: 0").performClick()
        rule.onNodeWithTag("home_pager").performTouchInput { swipeRight() }
        rule.runOnIdle { assertEquals(0, pager.settledPage) }
        rule.onNodeWithText("Counter 0: 1").assertIsDisplayed()
        rule.onNodeWithTag("home_pager").performTouchInput { swipeLeft() }
        rule.runOnIdle { assertEquals(1, pager.settledPage) }
        rule.onNodeWithText("Counter 1: 1").assertIsDisplayed()
    }

    @Test fun rapidTapReversesTheCurrentTransition() {
        showTabs()
        rule.mainClock.autoAdvance = false
        rule.onNodeWithText("Files").performClick()
        rule.mainClock.advanceTimeBy(96)
        rule.runOnIdle { assertTrue(pager.isScrollInProgress) }
        rule.onNodeWithText("Encrypt").performClick()
        rule.mainClock.advanceTimeBy(1500)
        rule.runOnIdle {
            assertEquals(0, pager.settledPage)
            assertEquals(0f, pager.currentPageOffsetFraction, 0.001f)
        }
        rule.mainClock.autoAdvance = true
        rule.onNodeWithText("Page 0").assertIsDisplayed()
    }

    @Test fun rtlSwipeAndTabSelectionAgree() {
        showTabs(LayoutDirection.Rtl)
        rule.onNodeWithTag("home_pager").performTouchInput { swipeRight() }
        rule.runOnIdle { assertEquals(1, pager.settledPage) }
        rule.onNodeWithText("Files").assertIsSelected()
        rule.onNodeWithText("Encrypt").performClick()
        rule.runOnIdle { assertEquals(0, pager.settledPage) }
    }

    @Test fun themeControlsAndWholeRowSwitchRespond() {
        rule.setContent {
            var mode by remember { mutableStateOf(ThemeMode.LIGHT) }
            var accent by remember { mutableStateOf(AppTheme.DEFAULT) }
            var dynamic by remember { mutableStateOf(false) }
            var black by remember { mutableStateOf(false) }
            ObfsEncryptTheme(mode, accent, dynamic, black) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    ThemeSelectorCard(mode, accent, dynamic, black, { mode = it }, { accent = it }, { dynamic = it }, { black = it })
                }
            }
        }
        rule.onNodeWithText("Dark").performClick().assertIsSelected()
        rule.onNodeWithText("Green").performClick().assertIsSelected()
        rule.onNodeWithText("Material You").performScrollTo().performClick().assertIsOn()
        rule.onNodeWithText("Green").assertDoesNotExist()
        rule.onNodeWithText("Pure Black").performScrollTo().performClick().assertIsOn()
        rule.onNodeWithText("Material You").performScrollTo().performClick().assertIsOff()
        rule.onNodeWithText("Green").performScrollTo().assertIsSelected()
    }

    @Test fun disabledSecuritySwitchCannotToggle() {
        var toggled = false
        rule.setContent {
            ObfsEncryptTheme {
                SettingsSwitchRow(Icons.Default.Lock, "Unavailable", "Set a password first",
                    false, { toggled = true }, enabled = false)
            }
        }
        rule.onNodeWithText("Unavailable").assertIsNotEnabled().performClick()
        rule.runOnIdle { assertFalse(toggled) }
    }

    @Test fun appearanceLightAndDarkVisualCheck() {
        var mode by mutableStateOf(ThemeMode.LIGHT)
        rule.setContent {
            ObfsEncryptTheme(mode) {
                Surface(Modifier.fillMaxSize().testTag("settings_preview")) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
                        SettingsHero()
                        SettingsSectionHeader("Appearance")
                        ThemeSelectorCard(mode, AppTheme.DEFAULT, false, false, { mode = it }, {}, {}, {})
                    }
                }
            }
        }
        savePreview("settings-light.png")
        rule.onNodeWithText("Dark").performClick()
        savePreview("settings-dark.png")
    }

    @Test fun largeTextAndRtlControlsRemainReachable() {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.6f),
                LocalLayoutDirection provides LayoutDirection.Rtl) {
                ObfsEncryptTheme(ThemeMode.LIGHT) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.widthIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(20.dp)) {
                            SettingsHero()
                            ThemeSelectorCard(ThemeMode.SYSTEM, AppTheme.DEFAULT, false, false, {}, {}, {}, {})
                        }
                    }
                }
            }
        }
        rule.onNodeWithText("Light").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Navy").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Pure Black").performScrollTo().assertIsDisplayed()
    }

    private fun savePreview(name: String) {
        rule.waitForIdle()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.getExternalFilesDir(null), name).outputStream().use {
            rule.onNodeWithTag("settings_preview").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}