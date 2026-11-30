package com.obfs.encrypt

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.os.LocaleListCompat
import androidx.core.os.BundleCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.obfs.encrypt.data.AppDirectoryManager
import com.obfs.encrypt.data.PermissionHelper
import com.obfs.encrypt.performance.MemoryManager
import com.obfs.encrypt.performance.memoryManager
import com.obfs.encrypt.ui.components.AuthDialog
import com.obfs.encrypt.ui.components.PermissionDialog
import com.obfs.encrypt.ui.components.PermissionGrantedDialog
import androidx.activity.viewModels
import androidx.navigation.compose.rememberNavController
import com.obfs.encrypt.ui.navigation.AppNavigation
import com.obfs.encrypt.ui.screens.AppDirectoryManagerInstanceHolder
import com.obfs.encrypt.ui.theme.ObfsEncryptTheme
import com.obfs.encrypt.security.AppLockManager
import com.obfs.encrypt.security.AppPasswordManager
import com.obfs.encrypt.security.BiometricAuthManager
import com.obfs.encrypt.viewmodel.MainViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var appDirectoryManager: AppDirectoryManager

    @Inject
    lateinit var appLockManager: AppLockManager

    @Inject
    lateinit var appPasswordManager: AppPasswordManager

    @Inject
    lateinit var biometricAuthManager: BiometricAuthManager

    private lateinit var memoryManager: MemoryManager
    private val mainViewModel: MainViewModel by viewModels()

    var hasPermission by mutableStateOf(false)
    var showPermissionDialog by mutableStateOf(false)
    var showPermissionGrantedDialog by mutableStateOf(false)
    private var showOnboarding by mutableStateOf<Boolean?>(null)
    private var incomingFile by mutableStateOf<Uri?>(null)
    var outputFolderPath by mutableStateOf("")
    
    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val storageGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            PermissionHelper.hasStoragePermission(this)
        } else {
            permissions[android.Manifest.permission.READ_EXTERNAL_STORAGE] == true &&
            permissions[android.Manifest.permission.WRITE_EXTERNAL_STORAGE] == true
        }
        
        if (storageGranted) {
            hasPermission = true
            outputFolderPath = appDirectoryManager.getOutputDirectoryPath()
            showPermissionGrantedDialog = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // MED-01: block screenshots / recent-task thumbnails of file lists,
        // decrypted names, and plaintext previews.
        window.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_SECURE,
            android.view.WindowManager.LayoutParams.FLAG_SECURE
        )

        incomingFile = if (savedInstanceState == null) {
            getIncomingFile(intent)
        } else {
            BundleCompat.getParcelable(savedInstanceState, INCOMING_FILE, Uri::class.java)
        }

        val settingsRepository = (application as ObfsApp).settingsRepository
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsRepository.language.collect { language ->
                    val locales = if (language == "system") LocaleListCompat.getEmptyLocaleList()
                    else LocaleListCompat.forLanguageTags(language)
                    if (AppCompatDelegate.getApplicationLocales() != locales) {
                        AppCompatDelegate.setApplicationLocales(locales)
                    }
                }
            }
        }

        // Enable edge-to-edge display for modern Android
        enableEdgeToEdge()

        // Initialize memory manager for automatic memory optimization
        memoryManager = application.memoryManager

        AppDirectoryManagerInstanceHolder.manager = appDirectoryManager

        // Initial permission check
        hasPermission = PermissionHelper.hasStoragePermission(this)

        // Check onboarding status
        lifecycleScope.launch {
            val onboardingCompleted = settingsRepository.onboardingCompleted.first()
            showOnboarding = !onboardingCompleted
        }

        if (!hasPermission && intent.action != Intent.ACTION_VIEW) {
            showPermissionDialog = true
        } else {
            outputFolderPath = appDirectoryManager.getOutputDirectoryPath()
        }

        setContent {
            val navController = rememberNavController()
            val themeMode by mainViewModel.themeMode.collectAsState()
            val appTheme by mainViewModel.appTheme.collectAsState()
            val dynamicColor by mainViewModel.dynamicColor.collectAsState()
            val amoledMode by mainViewModel.amoledMode.collectAsState()
            val isLocked by appLockManager.isLocked.collectAsState()
            val isLockEnabled by appLockManager.isLockEnabled.collectAsState()
            val lockActive = isLocked && isLockEnabled && appPasswordManager.isPasswordSet()

            ObfsEncryptTheme(
                themeMode = themeMode,
                appTheme = appTheme,
                dynamicColor = dynamicColor,
                amoledMode = amoledMode
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (lockActive) {
                        // Composition gate: no navigation content while locked.
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.app_locked),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (showOnboarding == true) {
                        com.obfs.encrypt.ui.screens.OnboardingTutorialScreen(
                            onOnboardingComplete = {
                                mainViewModel.completeOnboarding()
                                showOnboarding = false
                            }
                        )
                    } else if (showOnboarding == false) {
                        AppNavigation(
                            navController = navController,
                            mainViewModel = mainViewModel,
                            incomingFile = incomingFile,
                            onIncomingFileHandled = { handled ->
                                if (incomingFile == handled) incomingFile = null
                            }
                        )
                    }
                }

                // Show permission dialogs when needed
                if (!lockActive && showOnboarding == false && showPermissionDialog && incomingFile == null) {
                    PermissionDialog(
                        onGrantPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                // Android 11+: Open settings for storage
                                PermissionHelper.requestStoragePermission(this@MainActivity)
                                
                            } else {
                                // Android 10 and below: Use runtime permission launcher
                                val perms = mutableListOf(
                                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                                )
                                permissionLauncher.launch(perms.toTypedArray())
                            }
                            showPermissionDialog = false
                        },
                        onDismiss = {
                            showPermissionDialog = false
                        },
                        showDismiss = true
                    )
                }

                if (!lockActive && showOnboarding == false && showPermissionGrantedDialog) {
                    PermissionGrantedDialog(
                        outputFolderPath = outputFolderPath,
                        onContinue = {
                            showPermissionGrantedDialog = false
                        }
                    )
                }

                if (lockActive) {
                    AuthDialog(
                        appPasswordManager = appPasswordManager,
                        appLockManager = appLockManager,
                        biometricAuthManager = biometricAuthManager,
                        onDismiss = {
                            // Non-dismissable while locked; ignore.
                        },
                        onAuthSuccess = {
                            // appLockManager.unlock() called inside dialog;
                            // lockActive recomposes to false automatically.
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        getIncomingFile(intent)?.let {
            showPermissionDialog = false
            incomingFile = it
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelable(INCOMING_FILE, incomingFile)
    }

    private fun getIncomingFile(intent: Intent): Uri? {
        return intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && it.scheme == "content" }
    }

    override fun onResume() {
        super.onResume()
        val hadPermission = hasPermission
        hasPermission = PermissionHelper.hasStoragePermission(this)

        if (hasPermission && !hadPermission) {
            outputFolderPath = appDirectoryManager.getOutputDirectoryPath()
            showPermissionDialog = false
            showPermissionGrantedDialog = true
        }

        memoryManager.performCleanup()
    }

    private companion object {
        const val INCOMING_FILE = "incoming_file"
    }
}
