package com.obfs.encrypt.viewmodel

import android.app.Application
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.obfs.encrypt.crypto.DecryptionResult
import com.obfs.encrypt.crypto.EncryptionHelper
import com.obfs.encrypt.crypto.EncryptionMethod
import com.obfs.encrypt.data.FileEncryptionManager
import com.obfs.encrypt.data.EncryptionHistoryItem
import com.obfs.encrypt.data.EncryptionHistoryRepository
import com.obfs.encrypt.data.SecureDelete
import com.obfs.encrypt.data.ProgressState
import com.obfs.encrypt.data.SettingsRepository
import com.obfs.encrypt.data.createHistoryItem
import com.obfs.encrypt.security.AppPasswordManager
import com.obfs.encrypt.security.BiometricAuthManager
import com.obfs.encrypt.services.CryptoService
import com.obfs.encrypt.ui.theme.AppTheme
import com.obfs.encrypt.ui.theme.ThemeMode
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.obfs.encrypt.services.EncryptionWorker

enum class OperationOutcome { SUCCESS, FAILED, CANCELED }

@HiltViewModel
class MainViewModel @Inject constructor(
    private val application: Application,
    private val encryptionHelper: EncryptionHelper,
    private val settingsRepository: SettingsRepository,
    private val historyRepository: EncryptionHistoryRepository,
    val biometricAuthManager: BiometricAuthManager,
    val appPasswordManager: AppPasswordManager,
    private val batchEncryptionManager: com.obfs.encrypt.data.BatchEncryptionManager,
    private val fileEncryptionManager: FileEncryptionManager
) : AndroidViewModel(application) {

    private val BATCH_THRESHOLD = 5
    private val workManager = WorkManager.getInstance(application)

    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _progressState = MutableStateFlow(ProgressState())
    val progressState: StateFlow<ProgressState> = _progressState.asStateFlow()

    // WorkManager observation
    val batchWorkInfo: StateFlow<List<WorkInfo>> = workManager.getWorkInfosByTagFlow("batch_operation")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private val _progressBatchId = MutableStateFlow<String?>(null)
    val progressBatchId: StateFlow<String?> = _progressBatchId.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _statusMessage = MutableStateFlow("")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()
    private val _operationOutcome = MutableStateFlow<OperationOutcome?>(null)
    val operationOutcome: StateFlow<OperationOutcome?> = _operationOutcome.asStateFlow()

    private val _isOperationActive = MutableStateFlow(false)
    val isOperationActive: StateFlow<Boolean> = _isOperationActive.asStateFlow()

    private val _secureDeleteOriginals = MutableStateFlow(true)
    val secureDeleteOriginals: StateFlow<Boolean> = _secureDeleteOriginals.asStateFlow()

    private val _currentOutputUri = MutableStateFlow<Uri?>(null)
    val currentOutputUri: StateFlow<Uri?> = _currentOutputUri.asStateFlow()
    private var outputDirectoryChanged = false

    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _appTheme = MutableStateFlow(AppTheme.DEFAULT)
    val appTheme: StateFlow<AppTheme> = _appTheme.asStateFlow()

    private val _dynamicColor = MutableStateFlow(false)
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()

    private val _amoledMode = MutableStateFlow(false)
    val amoledMode: StateFlow<Boolean> = _amoledMode.asStateFlow()

    private val _quickAccessExpanded = MutableStateFlow(true)
    val quickAccessExpanded: StateFlow<Boolean> = _quickAccessExpanded.asStateFlow()
    private var quickAccessChanged = false

    // Keyfile support
    private val _keyfileUri = MutableStateFlow<Uri?>(null)
    val keyfileUri: StateFlow<Uri?> = _keyfileUri.asStateFlow()

    // Integrity check preference
    private val _enableIntegrityCheck = MutableStateFlow(false)
    val enableIntegrityCheck: StateFlow<Boolean> = _enableIntegrityCheck.asStateFlow()

    // Decryption result with integrity info
    private val _lastDecryptionResult = MutableStateFlow<DecryptionResult?>(null)
    val lastDecryptionResult: StateFlow<DecryptionResult?> = _lastDecryptionResult.asStateFlow()

    // App lock settings
    private val _appLockEnabled = MutableStateFlow(false)
    val appLockEnabled: StateFlow<Boolean> = _appLockEnabled.asStateFlow()

    private val _appLockTimeout = MutableStateFlow(0L)
    val appLockTimeout: StateFlow<Long> = _appLockTimeout.asStateFlow()

    // Language setting
    private val _language = MutableStateFlow("system")
    val language: StateFlow<String> = _language.asStateFlow()

    // Onboarding state
    private val _onboardingCompleted = MutableStateFlow(false)
    val onboardingCompleted: StateFlow<Boolean> = _onboardingCompleted.asStateFlow()

    // Encryption history
    private val _encryptionHistory = MutableStateFlow<List<EncryptionHistoryItem>>(emptyList())
    val encryptionHistory: StateFlow<List<EncryptionHistoryItem>> = _encryptionHistory.asStateFlow()

    // Biometric password save prompt (shown after successful encryption)
    private val _showPasswordSavePrompt = MutableStateFlow(false)
    val showPasswordSavePrompt: StateFlow<Boolean> = _showPasswordSavePrompt.asStateFlow()

    // Temporary password storage for pending save
    private var pendingPasswordToSave: CharArray? = null

    private var currentJob: Job? = null

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                CryptoService.ACTION_BROADCAST_CANCEL -> cancelOperation()
                CryptoService.ACTION_BROADCAST_PAUSE -> togglePause()
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(CryptoService.ACTION_BROADCAST_CANCEL)
            addAction(CryptoService.ACTION_BROADCAST_PAUSE)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            application.registerReceiver(serviceReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            application.registerReceiver(serviceReceiver, filter)
        }
        
        // Theme flows
        viewModelScope.launch {
            combine(
                settingsRepository.themeMode,
                settingsRepository.appTheme,
                settingsRepository.dynamicColor,
                settingsRepository.amoledMode
            ) { themeMode, appTheme, dynamicColor, amoledMode ->
                _themeMode.value = themeMode
                _appTheme.value = appTheme
                _dynamicColor.value = dynamicColor
                _amoledMode.value = amoledMode
            }.collect {}
        }
        // Security flows
        viewModelScope.launch {
            combine(
                settingsRepository.appLockEnabled,
                settingsRepository.appLockTimeout,
                settingsRepository.secureDeleteOriginals
            ) { lockEnabled, lockTimeout, secureDelete ->
                _appLockEnabled.value = lockEnabled
                _appLockTimeout.value = lockTimeout
                _secureDeleteOriginals.value = secureDelete
            }.collect {}
        }
        // UI & locale flows
        viewModelScope.launch {
            combine(
                settingsRepository.language,
                settingsRepository.onboardingCompleted
            ) { language, onboardingDone ->
                _language.value = language
                _onboardingCompleted.value = onboardingDone
            }.collect {}
        }
        viewModelScope.launch {
            val expanded = settingsRepository.quickAccessExpanded.first()
            if (!quickAccessChanged) _quickAccessExpanded.value = expanded
        }
        viewModelScope.launch {
            val uri = settingsRepository.outputDirectoryUri.first()
            if (!outputDirectoryChanged) _currentOutputUri.value = uri?.let(Uri::parse)
        }
        viewModelScope.launch {
            historyRepository.historyItems.collect { _encryptionHistory.value = it }
        }
    }

    override fun onCleared() {
        super.onCleared()
        try {
            application.unregisterReceiver(serviceReceiver)
        } catch (e: Exception) {}
    }

    fun toggleSecureDelete(enabled: Boolean) {
        _secureDeleteOriginals.value = enabled
        viewModelScope.launch { settingsRepository.setSecureDeleteOriginals(enabled) }
    }

    fun setCurrentOutputDirectory(uri: Uri?) {
        outputDirectoryChanged = true
        _currentOutputUri.value = uri
        viewModelScope.launch { settingsRepository.setOutputDirectoryUri(uri?.toString()) }
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    fun setAppTheme(theme: AppTheme) {
        _appTheme.value = theme
        viewModelScope.launch { settingsRepository.setAppTheme(theme) }
    }

    fun setLanguage(language: String) {
        _language.value = language
        viewModelScope.launch { settingsRepository.setLanguage(language) }
    }

    fun completeOnboarding() {
        _onboardingCompleted.value = true
        viewModelScope.launch { settingsRepository.setOnboardingCompleted(true) }
    }

    fun setDynamicColor(enabled: Boolean) {
        _dynamicColor.value = enabled
        viewModelScope.launch { settingsRepository.setDynamicColor(enabled) }
    }

    fun setAmoledMode(enabled: Boolean) {
        _amoledMode.value = enabled
        viewModelScope.launch { settingsRepository.setAmoledMode(enabled) }
    }

    fun setQuickAccessExpanded(expanded: Boolean) {
        quickAccessChanged = true
        _quickAccessExpanded.value = expanded
        viewModelScope.launch { settingsRepository.setQuickAccessExpanded(expanded) }
    }

    fun toggleQuickAccessExpanded() = setQuickAccessExpanded(!_quickAccessExpanded.value)

    fun setKeyfileUri(uri: Uri?) {
        _keyfileUri.value = uri
    }

    fun toggleIntegrityCheck(enabled: Boolean) {
        _enableIntegrityCheck.value = enabled
    }

    fun clearLastDecryptionResult() {
        _lastDecryptionResult.value = null
    }

    // App lock methods
    fun enableAppLock() {
        _appLockEnabled.value = true
        viewModelScope.launch { settingsRepository.setAppLockEnabled(true) }
    }

    fun disableAppLock() {
        _appLockEnabled.value = false
        viewModelScope.launch { settingsRepository.setAppLockEnabled(false) }
    }

    fun setAppLockTimeout(timeout: Long) {
        _appLockTimeout.value = timeout
        viewModelScope.launch { settingsRepository.setAppLockTimeout(timeout) }
    }

    fun cancelOperation() {
        _progressBatchId.value?.let(batchEncryptionManager::cancel)
        currentJob?.cancel()
        _statusMessage.value = "Operation Cancelled"
        _operationOutcome.value = OperationOutcome.CANCELED
        _progress.value = 0f
        _progressState.value = ProgressState()
        _isPaused.value = false
    }

    fun togglePause() {
        if (!_isOperationActive.value || _progressBatchId.value != null) return
        _isPaused.value = !_isPaused.value
        _progressState.value = _progressState.value.copy(isPaused = _isPaused.value)
    }

    private suspend fun updateProgressState(
        current: Long,
        total: Long,
        startTime: Long,
        fileName: String? = null,
        totalFiles: Int = 0,
        currentFileIndex: Int = 0,
        isIndeterminate: Boolean = false
    ) {
        currentCoroutineContext().ensureActive()
        val fileProgress = if (total > 0) (current.toFloat() / total).coerceIn(0f, 1f) else 0f
        val progress = if (totalFiles > 0 && currentFileIndex > 0) {
            (currentFileIndex - 1 + fileProgress) / totalFiles
        } else fileProgress
        _progress.value = progress

        val currentTime = System.currentTimeMillis()
        val elapsedTimeMs = currentTime - startTime
        
        val speed = if (elapsedTimeMs > 0) {
            (current * 1000) / elapsedTimeMs
        } else 0L

        val eta = if (speed > 0 && total > current) {
            (total - current) / speed
        } else -1L

        _progressState.value = _progressState.value.copy(
            progress = progress,
            etaSeconds = eta,
            speedBytesPerSecond = speed,
            currentFile = fileName ?: _progressState.value.currentFile,
            totalFiles = totalFiles,
            currentFileIndex = currentFileIndex,
            processedBytes = current,
            totalBytes = total,
            isIndeterminate = isIndeterminate,
            isPaused = _isPaused.value
        )
        
        // Update notification
        CryptoService.updateProgress(
            context = application,
            progress = (progress * 100).toInt(),
            status = if (totalFiles > 1) "File $currentFileIndex/$totalFiles: $fileName" else fileName ?: "Processing...",
            isPaused = _isPaused.value
        )
    }

    // ─── Biometric Password Management ─────────────────────────────────────────

    /**
     * Store the encryption password with biometric protection.
     * Call this after successful encryption when user wants to save password.
     */
    fun savePasswordWithBiometric(password: CharArray): Boolean {
        return biometricAuthManager.storePasswordWithBiometric(password)
    }

    /**
     * Retrieve the stored password after biometric authentication.
     * Returns the password as CharArray, or null if not available.
     */
    fun getStoredPassword(): CharArray? {
        return biometricAuthManager.retrieveStoredPassword()
    }

    /**
     * Check if a password is stored and ready for biometric unlock.
     */
    fun hasStoredPassword(): Boolean {
        return biometricAuthManager.hasStoredPassword()
    }

    /**
     * Clear the stored password.
     */
    fun clearStoredPassword() {
        biometricAuthManager.clearStoredPassword()
    }

    /**
     * Request to save password with biometric protection after encryption.
     * Call this when encryption completes and biometric is enabled.
     */
    fun requestPasswordSave(password: CharArray) {
        // Only show prompt if biometric is enabled and password is not empty
        if (biometricAuthManager.isBiometricEnabled() && password.isNotEmpty()) {
            pendingPasswordToSave = password.copyOf()
            _showPasswordSavePrompt.value = true
        } else {
            password.fill('0')
        }
    }

    /**
     * Confirm saving the password with biometric protection.
     */
    fun confirmSavePassword(): Boolean {
        val password = pendingPasswordToSave
        return if (password != null) {
            val success = savePasswordWithBiometric(password)
            password.fill('0')
            pendingPasswordToSave = null
            _showPasswordSavePrompt.value = false
            success
        } else {
            false
        }
    }

    /**
     * Dismiss the password save prompt without saving.
     */
    fun dismissPasswordSavePrompt() {
        pendingPasswordToSave?.fill('0')
        pendingPasswordToSave = null
        _showPasswordSavePrompt.value = false
    }

    // ─── Public entry points ───────────────────────────────────────────────────

    private fun resetProgressScreen() {
        _progressBatchId.value = null
        _statusMessage.value = ""
        _operationOutcome.value = null
        _progress.value = 0f
        _progressState.value = ProgressState()
    }

    private suspend fun completeOperation(message: String) {
        currentCoroutineContext().ensureActive()
        _statusMessage.value = message
        _progress.value = 1f
        _progressState.value = _progressState.value.copy(progress = 1f, isIndeterminate = false)
        _operationOutcome.value = OperationOutcome.SUCCESS
    }

    private fun launchFileOperation(
        password: CharArray?,
        foregroundService: Boolean = true,
        operation: suspend () -> Unit
    ) {
        if (_isOperationActive.value) {
            password?.fill('0')
            return
        }
        resetProgressScreen()
        _isPaused.value = false
        _lastDecryptionResult.value = null
        _isOperationActive.value = true
        currentJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                if (foregroundService) CryptoService.startService(application)
                withContext(Dispatchers.IO) { operation() }
            } catch (cancelled: CancellationException) {
                _progressBatchId.value?.let(batchEncryptionManager::cancel)
                _operationOutcome.value = OperationOutcome.CANCELED
                throw cancelled
            } catch (error: Exception) {
                _statusMessage.value = error.localizedMessage.orEmpty()
                _operationOutcome.value = OperationOutcome.FAILED
            } finally {
                password?.fill('0')
                _isOperationActive.value = false
                _isPaused.value = false
                if (foregroundService) CryptoService.stopService(application)
            }
        }
    }

    private fun launchBackgroundBatch(
        operation: String,
        uris: List<Uri>,
        password: CharArray,
        method: EncryptionMethod,
        deleteOriginal: Boolean,
        integrity: Boolean
    ) {
        val outputUri = _currentOutputUri.value
        val keyfileUri = _keyfileUri.value
        launchFileOperation(password, foregroundService = false) {
            withContext(NonCancellable) {
                _progressBatchId.value = batchEncryptionManager.enqueueBatch(
                    operation, uris, password, method, deleteOriginal, integrity, outputUri, keyfileUri,
                    shredOriginal = _secureDeleteOriginals.value
                )
            }
            currentCoroutineContext().ensureActive()
        }
    }

    fun encryptFiles(
        uris: List<Uri>,
        password: CharArray,
        method: EncryptionMethod = EncryptionMethod.STANDARD,
        deleteOriginal: Boolean = false,
        enableIntegrityCheck: Boolean = true
    ) {
        startPickedFiles(uris, password, method, deleteOriginal, enableIntegrityCheck)
    }

    fun decryptFiles(
        uris: List<Uri>,
        password: CharArray,
        deleteOriginal: Boolean = false,
        verifyIntegrity: Boolean = true
    ) {
        startPickedFiles(uris, password, null, deleteOriginal, verifyIntegrity)
    }

    private fun startPickedFiles(
        uris: List<Uri>,
        password: CharArray,
        method: EncryptionMethod?,
        deleteOriginal: Boolean,
        integrity: Boolean
    ) {
        val distinctUris = uris.distinct()
        if (distinctUris.isEmpty()) {
            password.fill('0')
            return
        }
        if (distinctUris.size > BATCH_THRESHOLD) {
            launchBackgroundBatch(
                if (method == null) EncryptionWorker.OPERATION_DECRYPT else EncryptionWorker.OPERATION_ENCRYPT,
                distinctUris, password, method ?: EncryptionMethod.STANDARD, deleteOriginal, integrity
            )
        } else {
            launchFileOperation(password) {
                processFiles(distinctUris, password, method, deleteOriginal, integrity)
            }
        }
    }

    fun encryptFolderTree(
        treeUri: Uri,
        password: CharArray,
        method: EncryptionMethod = EncryptionMethod.STANDARD,
        deleteOriginal: Boolean = false,
        enableIntegrityCheck: Boolean = true
    ) {
        launchFileOperation(password) {
            val root = DocumentFile.fromTreeUri(application, treeUri)?.takeIf { it.isDirectory }
                ?: throw IllegalArgumentException("Could not read the selected folder")
            val uris = fileEncryptionManager.listTreeFiles(root.uri)
            processFiles(uris, password, method, deleteOriginal, enableIntegrityCheck)
        }
    }

    fun encryptDirectFiles(
        files: List<File>,
        password: CharArray,
        method: EncryptionMethod = EncryptionMethod.STANDARD,
        deleteOriginal: Boolean = false,
        enableIntegrityCheck: Boolean = true
    ) {
        startDirectFiles(files, password, method, deleteOriginal, enableIntegrityCheck)
    }

    fun decryptDirectFiles(
        files: List<File>,
        password: CharArray,
        deleteOriginal: Boolean = false,
        verifyIntegrity: Boolean = true
    ) {
        startDirectFiles(files, password, null, deleteOriginal, verifyIntegrity)
    }

    private fun startDirectFiles(
        files: List<File>,
        password: CharArray,
        method: EncryptionMethod?,
        deleteOriginal: Boolean,
        integrity: Boolean
    ) {
        if (files.isEmpty()) {
            password.fill('0')
            return
        }
        launchFileOperation(password) {
            val visited = mutableSetOf<File>()
            val sources = linkedSetOf<Uri>()
            for (file in files) {
                currentCoroutineContext().ensureActive()
                require(file.exists()) { "File not found: ${file.name}" }
                val entries = file.walkTopDown()
                    .onEnter { visited.add(it.canonicalFile) }
                    .onFail { _, error -> throw error }
                for (entry in entries) {
                    currentCoroutineContext().ensureActive()
                    if (entry.isFile) sources.add(Uri.fromFile(entry.canonicalFile))
                }
            }
            processFiles(sources.toList(), password, method, deleteOriginal, integrity)
        }
    }

    fun generateKeyfile(outputUri: Uri, size: Int = 256) {
        launchFileOperation(password = null, foregroundService = false) {
            _statusMessage.value = "Generating keyfile..."
            val key = encryptionHelper.generateKeyfile(size)
            try {
                val outputDir = DocumentFile.fromTreeUri(application, outputUri)
                    ?: throw IllegalStateException("Output directory not accessible")
                val target = outputDir.createFile("application/octet-stream", "keyfile_${System.currentTimeMillis()}.key")
                    ?: throw IllegalStateException("Cannot create keyfile")
                try {
                    val output = application.contentResolver.openOutputStream(target.uri)
                        ?: throw IllegalStateException("Cannot open the keyfile for writing")
                    output.use { it.write(key) }
                    currentCoroutineContext().ensureActive()
                } catch (error: Exception) {
                    runCatching { target.delete() }
                    throw error
                }
                completeOperation("Keyfile generated successfully!")
            } finally {
                key.fill(0)
            }
        }
    }

    private suspend fun processFiles(
        uris: List<Uri>,
        password: CharArray,
        method: EncryptionMethod?,
        deleteOriginal: Boolean,
        integrity: Boolean
    ) {
        val encrypt = method != null
        require(uris.isNotEmpty()) { if (encrypt) "No files to encrypt" else "No files to decrypt" }
        val outputDirectory = _currentOutputUri.value
        val shred = deleteOriginal && _secureDeleteOriginals.value
        val keyfile = _keyfileUri.value?.let { encryptionHelper.readKeyfile(application.contentResolver, it) }
        _progressState.value = ProgressState(totalFiles = uris.size)
        val operation = if (encrypt) EncryptionHistoryItem.OperationType.ENCRYPT else EncryptionHistoryItem.OperationType.DECRYPT
        try {
            uris.forEachIndexed { index, uri ->
                currentCoroutineContext().ensureActive()
                val source = fileEncryptionManager.sourceDocument(uri)
                val name = source.name ?: "Unknown"
                val size = source.length()
                val number = index + 1
                _statusMessage.value = if (encrypt) "Encrypting file $number of ${uris.size}…" else "Decrypting file $number of ${uris.size}…"
                _progressState.value = _progressState.value.copy(currentFile = name, currentFileIndex = number)

                val reportProgress: suspend (Long, Long, Long) -> Unit = { current, total, started ->
                    updateProgressState(current, total, started, name, uris.size, number)
                }
                try {
                    if (method != null) {
                        fileEncryptionManager.encryptUri(uri, outputDirectory, password, method, integrity, keyfile,
                            _isPaused, reportProgress)
                    } else {
                        val result = fileEncryptionManager.decryptUri(uri, outputDirectory, password, integrity, keyfile,
                            _isPaused, reportProgress)
                        _lastDecryptionResult.value = result
                        if (!result.success || result.integrityResult?.isValid == false) {
                            throw SecurityException(result.integrityResult?.message ?: "Integrity verification failed")
                        }
                    }
                    if (deleteOriginal) {
                        SecureDelete.removeAfterSuccess(application, source, shred)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    historyRepository.recordOperation(
                        createHistoryItem(name, size, operation, method, success = false, errorMessage = error.localizedMessage)
                    )
                    throw error
                }
                historyRepository.recordOperation(createHistoryItem(name, size, operation, method, secureDelete = shred))
            }
            completeOperation(if (encrypt) "Encryption complete" else "Decryption complete")
            if (encrypt) requestPasswordSave(password)
        } finally {
            keyfile?.fill(0)
        }
    }
    /**
     * Clear all encryption history.
     */
    fun clearEncryptionHistory() {
        viewModelScope.launch {
            historyRepository.clearHistory()
        }
    }

    /**
     * Remove a specific item from history.
     */
    fun removeHistoryItem(itemId: String) {
        viewModelScope.launch {
            historyRepository.removeItem(itemId)
        }
    }

    fun cancelWork(id: java.util.UUID) {
        workManager.cancelWorkById(id)
    }
}
