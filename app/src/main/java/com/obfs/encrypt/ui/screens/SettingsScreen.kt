package com.obfs.encrypt.ui.screens

import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.obfs.encrypt.R
import com.obfs.encrypt.data.PermissionHelper
import com.obfs.encrypt.security.AppPasswordManager
import com.obfs.encrypt.security.BiometricResult
import com.obfs.encrypt.security.BiometricStatus
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.CheckCircle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.obfs.encrypt.viewmodel.MainViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    previousTabIndex: Int = 0,
    onNavigateBack: (Int) -> Unit,
    onNavigateToHelp: () -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as androidx.appcompat.app.AppCompatActivity
    val scope = rememberCoroutineScope()
    val shredOriginals by viewModel.secureDeleteOriginals.collectAsStateWithLifecycle()
    val outputUri by viewModel.currentOutputUri.collectAsStateWithLifecycle()
    val currentThemeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val currentAppTheme by viewModel.appTheme.collectAsStateWithLifecycle()
    val dynamicColor by viewModel.dynamicColor.collectAsStateWithLifecycle()
    val appLockEnabled by viewModel.appLockEnabled.collectAsStateWithLifecycle()
    val amoledMode by viewModel.amoledMode.collectAsStateWithLifecycle()
    val appLockTimeout by viewModel.appLockTimeout.collectAsStateWithLifecycle()
    val currentLanguage by viewModel.language.collectAsStateWithLifecycle()
    // Consolidated UI state
    data class SettingsUiState(
        val hasStoragePermission: Boolean = PermissionHelper.hasStoragePermission(context)
    )
    var uiState by remember { mutableStateOf(SettingsUiState()) }
    
    var securityRevision by remember { mutableIntStateOf(0) }
    val passwordSet = remember(securityRevision) { viewModel.appPasswordManager.isPasswordSet() }
    val recoverySet = remember(securityRevision) { viewModel.appPasswordManager.isSecurityQuestionsEnabled() }
    DisposableEffect(activity) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                uiState = uiState.copy(hasStoragePermission = PermissionHelper.hasStoragePermission(context))
                securityRevision++
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    val outputDirName by produceState(context.getString(R.string.not_set_source), outputUri) {
        value = withContext(Dispatchers.IO) {
            outputUri?.let { uri ->
                runCatching { androidx.documentfile.provider.DocumentFile.fromTreeUri(context, uri)?.name }
                    .getOrNull() ?: uri.lastPathSegment ?: context.getString(R.string.selected_folder)
            } ?: context.getString(R.string.not_set_source)
        }
    }
    val appDirectoryManager = remember { AppDirectoryManagerInstanceHolder.manager }
    val appDirectory by produceState(context.getString(R.string.not_available) to false,
        appDirectoryManager, uiState.hasStoragePermission) {
        value = withContext(Dispatchers.IO) {
            (appDirectoryManager?.getOutputDirectoryPath() ?: context.getString(R.string.not_available)) to
                (appDirectoryManager?.hasWriteAccess() ?: false)
        }
    }
    val (appFolderPath, hasWriteAccess) = appDirectory

    // App lock timeout selection dialog
    var showTimeoutDialog by remember { mutableStateOf(false) }

    // Password dialogs
    var showSetPasswordDialog by remember { mutableStateOf(false) }
    var showChangePasswordDialog by remember { mutableStateOf(false) }
    var showRemovePasswordDialog by remember { mutableStateOf(false) }
    var showSecurityQuestionDialog by remember { mutableStateOf(false) }
    var showPasswordForAppLockDialog by remember { mutableStateOf(false) }
    var enableLockAfterPassword by remember { mutableStateOf(false) }

    // Language selection dialog
    var showLanguageDialog by remember { mutableStateOf(false) }

    // Bug report dialog
    var showBugReportDialog by remember { mutableStateOf(false) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        uri?.let {
            activity.contentResolver.takePersistableUriPermission(
                it,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            viewModel.setCurrentOutputDirectory(it)
        }
    }

    val clearOutputDir = {
        viewModel.setCurrentOutputDirectory(null)
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        uiState = uiState.copy(hasStoragePermission = PermissionHelper.hasStoragePermission(context))
    }
    val requestStoragePermission = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = PermissionHelper.getStoragePermissionIntent(context)
            context.startActivity(intent)
        } else {
            storagePermissionLauncher.launch(
                arrayOf(
                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    val listState = rememberLazyListState()
    val sections = listOf(R.string.appearance, R.string.security, R.string.storage_access, R.string.support)
    val sectionIndexes = listOf(1, 4, 10, 14)
    val activeSection by remember {
        derivedStateOf {
            if (!listState.canScrollForward && listState.firstVisibleItemIndex > 0) sections.lastIndex
            else sectionIndexes.indexOfLast { it <= listState.firstVisibleItemIndex }.coerceAtLeast(0)
        }
    }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium) },
                    navigationIcon = {
                        IconButton(onClick = { onNavigateBack(previousTabIndex) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                        }
                    },
                    actions = {
                        IconButton(onClick = onNavigateToHelp) {
                            Icon(Icons.AutoMirrored.Filled.Help, stringResource(R.string.help))
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
                LazyRow(contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(sections.size) { index ->
                        FilterChip(selected = activeSection == index,
                            onClick = { scope.launch { listState.animateScrollToItem(sectionIndexes[index]) } },
                            label = { Text(stringResource(sections[index])) },
                            shape = RoundedCornerShape(20.dp))
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            LazyColumn(state = listState,
                modifier = Modifier.widthIn(max = 640.dp).fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item("hero") { SettingsHero() }
                item("appearance_heading") { SettingsSectionHeader(stringResource(R.string.appearance)) }
                item("appearance") {
                    ThemeSelectorCard(currentThemeMode, currentAppTheme, dynamicColor, amoledMode,
                        viewModel::setThemeMode, viewModel::setAppTheme,
                        viewModel::setDynamicColor, viewModel::setAmoledMode)
                }
                item("language") {
                    SettingsActionRow(Icons.Default.Language, stringResource(R.string.language),
                        stringResource(when (currentLanguage) {
                            "en" -> R.string.language_english
                            "ar" -> R.string.language_arabic
                            else -> R.string.language_system
                        }), onClick = { showLanguageDialog = true })
                }
                item("security_heading") { SettingsSectionHeader(stringResource(R.string.security)) }
                item("password") {
                    PasswordSettingCard(
                        onSetPassword = { showSetPasswordDialog = true },
                        onChangePassword = { showChangePasswordDialog = true },
                        onSetSecurityQuestion = { showSecurityQuestionDialog = true },
                        onRemovePassword = { showRemovePasswordDialog = true },
                        isPasswordSet = passwordSet,
                        isSecurityQuestionSet = recoverySet)
                }
                item("biometric") { BiometricSettingCard(viewModel, securityRevision) }
                item("app_lock") {
                    SettingsGroup {
                        SettingsSwitchRow(Icons.Default.Lock, stringResource(R.string.app_lock),
                            stringResource(R.string.app_lock_desc), appLockEnabled, onCheckedChange = { enabled ->
                                if (!enabled) viewModel.disableAppLock()
                                else if (!passwordSet) {
                                    enableLockAfterPassword = true
                                    showSetPasswordDialog = true
                                }
                                else if (viewModel.biometricAuthManager.canAuthenticate() == BiometricStatus.AVAILABLE) {
                                    scope.launch {
                                        val result = viewModel.biometricAuthManager.authenticate(activity,
                                            context.getString(R.string.enable_app_lock),
                                            context.getString(R.string.app_lock_subtitle))
                                        if (result is BiometricResult.Success) viewModel.enableAppLock()
                                    }
                                } else showPasswordForAppLockDialog = true
                            }, position = if (appLockEnabled) SettingsRowPosition.First else SettingsRowPosition.Single)
                        AnimatedVisibility(appLockEnabled,
                            enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                            SettingsActionRow(Icons.Default.Timer, stringResource(R.string.auto_lock_timeout_title),
                                stringResource(when (appLockTimeout) {
                                    0L -> R.string.immediately
                                    5_000L -> R.string.five_seconds
                                    15_000L -> R.string.fifteen_seconds
                                    30_000L -> R.string.thirty_seconds
                                    60_000L -> R.string.one_minute
                                    300_000L -> R.string.five_minutes
                                    else -> R.string.fifteen_minutes
                                }), onClick = { showTimeoutDialog = true }, position = SettingsRowPosition.Last)
                        }
                    }
                }
                item("keyfile") { KeyfileSettingCard(viewModel) }
                item("secure_delete") {
                    SettingsSwitchRow(Icons.Default.DeleteOutline, stringResource(R.string.secure_shred_originals),
                        stringResource(R.string.shred_subtitle), shredOriginals, viewModel::toggleSecureDelete)
                }
                item("storage_heading") { SettingsSectionHeader(stringResource(R.string.storage_access)) }
                item("storage_permission") {
                    SettingsActionRow(Icons.Default.Storage, stringResource(R.string.storage_permission),
                        stringResource(if (uiState.hasStoragePermission) R.string.granted_access else R.string.required_access),
                        onClick = if (uiState.hasStoragePermission) null else requestStoragePermission,
                        trailing = if (uiState.hasStoragePermission) {{ Icon(Icons.Default.CheckCircle, null,
                            tint = MaterialTheme.colorScheme.primary) }} else null)
                }
                item("default_output") {
                    SettingsActionRow(Icons.Default.Folder, stringResource(R.string.default_app_folder),
                        appFolderPath + "\n" + stringResource(if (hasWriteAccess) R.string.app_can_write else R.string.grant_to_enable_folder))
                }
                item("output_picker") {
                    SettingsGroup {
                        SettingsActionRow(Icons.Default.FolderOpen, stringResource(R.string.custom_output_directory),
                            outputDirName, onClick = { folderPickerLauncher.launch(null) },
                            position = if (outputUri == null) SettingsRowPosition.Single else SettingsRowPosition.First)
                        if (outputUri != null) SettingsActionRow(Icons.Default.RestartAlt, stringResource(R.string.clear),
                            stringResource(R.string.not_set_source), onClick = clearOutputDir, position = SettingsRowPosition.Last)
                    }
                }
                item("support_heading") { SettingsSectionHeader(stringResource(R.string.support)) }
                item("support") {
                    SettingsGroup {
                        SettingsActionRow(Icons.AutoMirrored.Filled.Help, stringResource(R.string.help),
                            stringResource(R.string.settings_help_summary), onClick = onNavigateToHelp,
                            position = SettingsRowPosition.First)
                        SettingsActionRow(Icons.Default.BugReport, stringResource(R.string.report_a_bug),
                            stringResource(R.string.report_a_bug_subtitle), onClick = { showBugReportDialog = true },
                            position = SettingsRowPosition.Last)
                    }
                }
                item("version") {
                    Text(stringResource(R.string.settings_version, com.obfs.encrypt.BuildConfig.VERSION_NAME),
                        Modifier.fillMaxWidth().padding(top = 12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }


    if (showBugReportDialog) {
        BugReportDialog(
            viewModel = viewModel,
            onDismiss = { showBugReportDialog = false }
        )
    }

    // App Lock Timeout Selection Dialog
    if (showTimeoutDialog) {
        AppLockTimeoutDialog(
            currentTimeout = appLockTimeout,
            onTimeoutSelected = { timeout ->
                viewModel.setAppLockTimeout(timeout)
                showTimeoutDialog = false
            },
            onDismiss = { showTimeoutDialog = false }
        )
    }

    // Language Selection Dialog
    if (showLanguageDialog) {
        LanguageSelectionDialog(
            currentLanguage = currentLanguage,
            onLanguageSelected = { language ->
                viewModel.setLanguage(language)
                showLanguageDialog = false
            },
            onDismiss = { showLanguageDialog = false }
        )
    }

    // Set Password Dialog
    if (showSetPasswordDialog) {
        SetPasswordDialog(
            onPasswordSet = { password ->
                if (viewModel.appPasswordManager.setPassword(password)) {
                    if (enableLockAfterPassword) viewModel.enableAppLock()
                    enableLockAfterPassword = false
                    securityRevision++
                    showSetPasswordDialog = false
                } else showSettingsSaveFailure(context)
            },
            onDismiss = {
                showSetPasswordDialog = false
                enableLockAfterPassword = false
            }
        )
    }

    // Change Password Dialog
    if (showChangePasswordDialog) {
        ChangePasswordDialog(
            appPasswordManager = viewModel.appPasswordManager,
            onPasswordChanged = { newPassword ->
                if (viewModel.appPasswordManager.setPassword(newPassword)) {
                    viewModel.biometricAuthManager.clearStoredPassword()
                    viewModel.biometricAuthManager.setBiometricEnabled(false)
                    securityRevision++
                    showChangePasswordDialog = false
                } else showSettingsSaveFailure(context)
            },
            onDismiss = { showChangePasswordDialog = false }
        )
    }

    // Remove Password Dialog
    if (showRemovePasswordDialog) {
        RemovePasswordDialog(
            appPasswordManager = viewModel.appPasswordManager,
            biometricAuthManager = viewModel.biometricAuthManager,
            onPasswordRemoved = {
                viewModel.appPasswordManager.clearPassword()
                viewModel.biometricAuthManager.setBiometricEnabled(false)
                viewModel.biometricAuthManager.clearStoredPassword()
                viewModel.disableAppLock()
                securityRevision++
                showRemovePasswordDialog = false
            },
            onDismiss = { showRemovePasswordDialog = false }
        )
    }

    // Security Question Dialog
    if (showSecurityQuestionDialog) {
        SecurityQuestionDialog(
            appPasswordManager = viewModel.appPasswordManager,
            onQuestionSet = { question, answer ->
                viewModel.appPasswordManager.setSecurityQuestion(question, answer)
                securityRevision++
                showSecurityQuestionDialog = false
            },
            onDismiss = { showSecurityQuestionDialog = false }
        )
    }

    // Password dialog for enabling app lock (when biometric not available)
    if (showPasswordForAppLockDialog) {
        AppLockPasswordDialog(
            appPasswordManager = viewModel.appPasswordManager,
            onAuthSuccess = {
                viewModel.enableAppLock()
                showPasswordForAppLockDialog = false
            },
            onDismiss = { showPasswordForAppLockDialog = false }
        )
    }
}

@Composable
private fun BiometricSettingCard(viewModel: MainViewModel, refreshKey: Int) {
    val context = LocalContext.current
    val available = viewModel.biometricAuthManager.canAuthenticate() == BiometricStatus.AVAILABLE
    val passwordSet = remember(refreshKey) { viewModel.appPasswordManager.isPasswordSet() }
    var enabled by remember(refreshKey) { mutableStateOf(viewModel.biometricAuthManager.isBiometricEnabled()) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    if (showPasswordDialog) {
        PasswordAuthDialog(viewModel.appPasswordManager, onAuthSuccess = { password ->
            val chars = password.toCharArray()
            val saved = try { viewModel.biometricAuthManager.storePasswordWithBiometric(chars) }
                finally { chars.fill('\u0000') }
            if (saved) {
                viewModel.biometricAuthManager.setBiometricEnabled(true)
                enabled = true
                showPasswordDialog = false
            } else showSettingsSaveFailure(context)
        }, onDismiss = { showPasswordDialog = false })
    }
    SettingsSwitchRow(Icons.Default.Fingerprint, stringResource(R.string.biometric_authentication),
        stringResource(if (!passwordSet) R.string.set_password_first
            else if (available) R.string.biometric_auth_subtitle else R.string.not_available),
        checked = enabled && available && passwordSet, enabled = available && passwordSet,
        onCheckedChange = { value ->
            if (value) showPasswordDialog = true
            else {
                viewModel.biometricAuthManager.setBiometricEnabled(false)
                viewModel.biometricAuthManager.clearStoredPassword()
                enabled = false
            }
        })
}

@Composable
private fun PasswordAuthDialog(
    appPasswordManager: AppPasswordManager,
    onAuthSuccess: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        },
        title = {
            Text(stringResource(R.string.authenticate))
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.enter_password_to_enable_biometric),
                    style = MaterialTheme.typography.bodyMedium
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.password)) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth()
                )
                
                if (error != null) {
                    Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (appPasswordManager.verifyPassword(password)) {
                        onAuthSuccess(password)
                    } else {
                        error = context.getString(R.string.incorrect_password)
                    }
                }
            ) {
                Text(stringResource(R.string.enable_biometric))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun AppLockPasswordDialog(
    appPasswordManager: AppPasswordManager,
    onAuthSuccess: () -> Unit,
    onDismiss: () -> Unit
) {
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    
    val incorrectPasswordText = stringResource(R.string.incorrect_password)
    
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        },
        title = {
            Text(stringResource(R.string.enable_app_lock))
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.enter_password_to_enable_app_lock),
                    style = MaterialTheme.typography.bodyMedium
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.password)) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth()
                )
                
                if (error != null) {
                    Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (appPasswordManager.verifyPassword(password)) {
                        onAuthSuccess()
                    } else {
                        error = incorrectPasswordText
                    }
                }
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun PasswordSettingCard(
    onSetPassword: () -> Unit,
    onChangePassword: () -> Unit,
    onSetSecurityQuestion: () -> Unit,
    onRemovePassword: () -> Unit,
    isPasswordSet: Boolean,
    isSecurityQuestionSet: Boolean
) {
    SettingsGroup {
        SettingsActionRow(Icons.Default.Lock, stringResource(R.string.app_password),
            stringResource(if (isPasswordSet) R.string.password_set_desc else R.string.password_not_set_desc),
            onClick = if (isPasswordSet) onChangePassword else onSetPassword,
            position = if (isPasswordSet) SettingsRowPosition.First else SettingsRowPosition.Single)
        if (isPasswordSet) {
            SettingsActionRow(Icons.Default.Security, stringResource(R.string.security_question),
                stringResource(if (isSecurityQuestionSet) R.string.security_question_set_desc else R.string.no_security_question_set),
                onClick = if (isSecurityQuestionSet) null else onSetSecurityQuestion,
                position = SettingsRowPosition.Middle)
            SettingsActionRow(Icons.Default.DeleteOutline, stringResource(R.string.remove),
                stringResource(R.string.app_password), onClick = onRemovePassword,
                position = SettingsRowPosition.Last, destructive = true)
        }
    }
}

@Composable
private fun KeyfileSettingCard(viewModel: MainViewModel) {
    val context = LocalContext.current
    val folderPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let {
            context.contentResolver.takePersistableUriPermission(it,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            viewModel.generateKeyfile(it)
        }
    }
    SettingsActionRow(Icons.Default.VpnKey, stringResource(R.string.generate_new_keyfile),
        stringResource(R.string.keyfile_management_subtitle), onClick = { folderPickerLauncher.launch(null) })
}
object AppDirectoryManagerInstanceHolder {
    var manager: com.obfs.encrypt.data.AppDirectoryManager? = null
    var viewModel: MainViewModel? = null
}

/**
 * Dialog for selecting app lock timeout.
 */
@Composable
private fun AppLockTimeoutDialog(
    currentTimeout: Long,
    onTimeoutSelected: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        },
        title = {
            Text(stringResource(R.string.auto_lock_timeout))
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                val options = listOf(
                    0L to stringResource(R.string.immediately),
                    5_000L to stringResource(R.string.five_seconds),
                    15_000L to stringResource(R.string.fifteen_seconds),
                    30_000L to stringResource(R.string.thirty_seconds),
                    60_000L to stringResource(R.string.one_minute),
                    300_000L to stringResource(R.string.five_minutes),
                    900_000L to stringResource(R.string.fifteen_minutes)
                )
                
                options.forEach { (timeout, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onTimeoutSelected(timeout) }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = currentTimeout == timeout,
                            onClick = { onTimeoutSelected(timeout) }
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun LanguageSelectionDialog(
    currentLanguage: String,
    onLanguageSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Language,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        },
        title = {
            Text(stringResource(R.string.language))
        },
        text = {
            Column {
                val languages = listOf(
                    "system" to stringResource(R.string.language_system),
                    "en" to stringResource(R.string.language_english),
                    "ar" to stringResource(R.string.language_arabic)
                )
                
                languages.forEach { (code, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onLanguageSelected(code) }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = currentLanguage == code,
                            onClick = { onLanguageSelected(code) }
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun SetPasswordDialog(
    onPasswordSet: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var confirmPasswordVisible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        },
        title = {
            Text(stringResource(R.string.set_password))
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.new_password)) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = {
                        confirmPassword = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.confirm_password)) },
                    singleLine = true,
                    visualTransformation = if (confirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { confirmPasswordVisible = !confirmPasswordVisible }) {
                            Icon(
                                imageVector = if (confirmPasswordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth()
                )

                if (error != null) {
                    Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        password.isEmpty() -> {
                            error = context.getString(R.string.password_cannot_be_empty)
                        }
                        password != confirmPassword -> {
                            error = context.getString(R.string.passwords_do_not_match)
                        }
                        else -> {
                            onPasswordSet(password)
                        }
                    }
                }
            ) {
                Text(stringResource(R.string.set_password))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun ChangePasswordDialog(
    appPasswordManager: AppPasswordManager,
    onPasswordChanged: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        },
        title = {
            Text(stringResource(R.string.change_password))
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = currentPassword,
                    onValueChange = {
                        currentPassword = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.current_password)) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = newPassword,
                    onValueChange = {
                        newPassword = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.new_password)) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = {
                        confirmPassword = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.confirm_password)) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth()
                )

                if (error != null) {
                    Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when {
                        !appPasswordManager.verifyPassword(currentPassword) -> {
                            error = context.getString(R.string.incorrect_password)
                        }
                        newPassword.isEmpty() -> {
                            error = context.getString(R.string.password_cannot_be_empty)
                        }
                        newPassword != confirmPassword -> {
                            error = context.getString(R.string.passwords_do_not_match)
                        }
                        else -> {
                            onPasswordChanged(newPassword)
                        }
                    }
                }
            ) {
                Text(stringResource(R.string.change_password))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

@Composable
private fun RemovePasswordDialog(
    appPasswordManager: AppPasswordManager,
    biometricAuthManager: com.obfs.encrypt.security.BiometricAuthManager,
    onPasswordRemoved: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var currentPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text(stringResource(R.string.remove_password))
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.remove_password_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = currentPassword,
                    onValueChange = {
                        currentPassword = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.current_password)) },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth()
                )

                if (error != null) {
                    Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (appPasswordManager.verifyPassword(currentPassword)) {
                        onPasswordRemoved()
                    } else {
                        error = context.getString(R.string.incorrect_password)
                    }
                },
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text(stringResource(R.string.remove))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

private val securityQuestions = listOf(
    "What is your mother's maiden name?",
    "What was the name of your first pet?",
    "What city were you born in?",
    "What is the name of your favorite childhood friend?",
    "What is the name of your first school?",
    "What is your favorite movie?",
    "What is your favorite color?",
    "What is the name of your favorite teacher?"
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun SecurityQuestionDialog(
    appPasswordManager: AppPasswordManager,
    onQuestionSet: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var selectedQuestion by remember { mutableStateOf(securityQuestions[0]) }
    var customQuestion by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var confirmAnswer by remember { mutableStateOf("") }
    var showCustomQuestion by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        },
        title = {
            Text(stringResource(R.string.set_security_question))
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (showCustomQuestion) {
                    OutlinedTextField(
                        value = customQuestion,
                        onValueChange = { customQuestion = it },
                        label = { Text(stringResource(R.string.custom_question)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    ExposedDropdownMenuBox(
                        expanded = expanded,
                        onExpandedChange = { expanded = !expanded }
                    ) {
                        OutlinedTextField(
                            value = selectedQuestion,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text(stringResource(R.string.select_question)) },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor()
                        )
                        ExposedDropdownMenu(
                            expanded = expanded,
                            onDismissRequest = { expanded = false }
                        ) {
                            securityQuestions.forEach { question ->
                                DropdownMenuItem(
                                    text = { Text(question) },
                                    onClick = {
                                        selectedQuestion = question
                                        expanded = false
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.custom_question_option)) },
                                onClick = {
                                    showCustomQuestion = true
                                    expanded = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = answer,
                    onValueChange = {
                        answer = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.your_answer)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = confirmAnswer,
                    onValueChange = {
                        confirmAnswer = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.confirm_answer)) },
                    singleLine = true,
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth()
                )

                if (error != null) {
                    Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val question = if (showCustomQuestion) customQuestion else selectedQuestion
                    when {
                        question.isEmpty() -> {
                            error = context.getString(R.string.question_required)
                        }
                        answer.isEmpty() -> {
                            error = context.getString(R.string.answer_required)
                        }
                        answer.lowercase().trim() != confirmAnswer.lowercase().trim() -> {
                            error = context.getString(R.string.answers_do_not_match)
                        }
                        else -> {
                            onQuestionSet(question, answer)
                        }
                    }
                }
            ) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

private fun showSettingsSaveFailure(context: android.content.Context) {
    android.widget.Toast.makeText(context, R.string.settings_save_failed, android.widget.Toast.LENGTH_LONG).show()
}
