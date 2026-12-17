package com.obfs.encrypt.ui.navigation

import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.obfs.encrypt.ui.screens.*
import com.obfs.encrypt.ui.theme.Motion
import com.obfs.encrypt.viewmodel.MainViewModel

sealed class Screen(val route: String) {
    object Home : Screen("home")
    object Decrypt : Screen("decrypt")
    object FileBrowser : Screen("file_browser")
    object FileBrowserWithFolder : Screen("file_browser/{folderPath}") {
        fun createRoute(folderPath: String) = "file_browser/${Uri.encode(folderPath)}"
    }
    object Progress : Screen("progress/{operation}") {
        fun createRoute(operation: String) = "progress/$operation"
    }
    object Settings : Screen("settings/{previousTabIndex}") {
        fun createRoute(previousTabIndex: Int) = "settings/$previousTabIndex"
    }
    object History : Screen("history")
    object Help : Screen("help")
    object Onboarding : Screen("onboarding")
}

@Composable
fun AppNavigation(
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
    mainViewModel: MainViewModel? = null,
    incomingFile: Uri? = null,
    onIncomingFileHandled: (Uri) -> Unit = {}
) {
    val vm = mainViewModel ?: hiltViewModel()
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val navigate: (String) -> Unit = { route ->
        navController.navigate(route) { launchSingleTop = true }
    }
    LaunchedEffect(incomingFile) {
        if (incomingFile != null && navController.currentDestination?.route != Screen.Decrypt.route) {
            navigate(Screen.Decrypt.route)
        }
    }
    NavHost(
        navController = navController,
        startDestination = Screen.Home.route,
        modifier = modifier.fillMaxSize(),
        enterTransition = {
            slideInHorizontally(tween(Motion.Screen, easing = FastOutSlowInEasing)) { it / 12 * direction } +
                fadeIn(tween(Motion.Standard))
        },
        exitTransition = {
            slideOutHorizontally(tween(Motion.Screen, easing = FastOutSlowInEasing)) { -it / 24 * direction } +
                fadeOut(tween(Motion.Fast))
        },
        popEnterTransition = {
            slideInHorizontally(tween(Motion.Screen, easing = FastOutSlowInEasing)) { -it / 24 * direction } +
                fadeIn(tween(Motion.Standard))
        },
        popExitTransition = {
            slideOutHorizontally(tween(Motion.Screen, easing = FastOutSlowInEasing)) { it / 12 * direction } +
                fadeOut(tween(Motion.Fast))
        }
    ) {
        composable(Screen.Home.route) {
            HomeScreen(
                viewModel = vm,
                onNavigateToSettings = { navigate(Screen.Settings.createRoute(it)) },
                onNavigateToDecrypt = { navigate(Screen.Decrypt.route) },
                onNavigateToFileBrowser = { navigate(Screen.FileBrowser.route) },
                onNavigateToProgress = { navigate(Screen.Progress.createRoute(it)) },
                onNavigateToHistory = { navigate(Screen.History.route) }
            )
        }
        composable(Screen.FileBrowser.route) {
            FileBrowserScreen(
                onNavigateBack = { navController.popBackStack() },
                onNavigateToProgress = { navigate(Screen.Progress.createRoute(it)) },
                viewModel = vm
            )
        }
        composable(
            Screen.FileBrowserWithFolder.route,
            arguments = listOf(navArgument("folderPath") { type = NavType.StringType })
        ) { entry ->
            FileBrowserScreen(
                onNavigateBack = { navController.popBackStack() },
                onNavigateToProgress = { navigate(Screen.Progress.createRoute(it)) },
                viewModel = vm,
                initialFolderPath = entry.arguments?.getString("folderPath")
            )
        }
        composable(Screen.Decrypt.route) {
            DecryptScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() },
                onNavigateToProgress = { navigate(Screen.Progress.createRoute(it)) },
                incomingFile = incomingFile,
                onIncomingFileHandled = onIncomingFileHandled
            )
        }
        composable(Screen.Progress.route) {
            ProgressScreen(
                viewModel = vm,
                onNavigateBack = { navController.popBackStack() }
            )
        }
        composable(
            Screen.Settings.route,
            arguments = listOf(navArgument("previousTabIndex") {
                type = NavType.IntType
                defaultValue = 0
            })
        ) { entry ->
            SettingsScreen(
                viewModel = vm,
                previousTabIndex = entry.arguments?.getInt("previousTabIndex") ?: 0,
                onNavigateBack = { navController.popBackStack() },
                onNavigateToHelp = { navigate(Screen.Help.route) }
            )
        }
        composable(Screen.History.route) {
            HistoryScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable(Screen.Help.route) {
            HelpScreen(onNavigateBack = { navController.popBackStack() })
        }
        composable(Screen.Onboarding.route) {
            OnboardingTutorialScreen(onOnboardingComplete = {
                vm.completeOnboarding()
                navController.popBackStack()
            })
        }
    }
}
