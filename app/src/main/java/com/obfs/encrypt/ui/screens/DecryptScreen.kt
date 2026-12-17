package com.obfs.encrypt.ui.screens

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.obfs.encrypt.R
import com.obfs.encrypt.security.BiometricResult
import com.obfs.encrypt.ui.components.ActionCard
import com.obfs.encrypt.ui.components.FilePickerLauncher
import com.obfs.encrypt.ui.components.PickType
import com.obfs.encrypt.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class DecryptDialogStep { OUTPUT, AUTHENTICATE, PASSWORD }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DecryptScreen(
    viewModel: MainViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToProgress: (String) -> Unit,
    incomingFile: Uri? = null,
    onIncomingFileHandled: (Uri) -> Unit = {}
) {
    val activity = LocalContext.current as ComponentActivity
    var pickType by remember { mutableStateOf(PickType.NONE) }
    var selectedUris by rememberSaveable { mutableStateOf(arrayListOf<Uri>()) }
    var dialogStep by rememberSaveable { mutableStateOf<DecryptDialogStep?>(null) }
    var pickedUris by rememberSaveable { mutableStateOf<ArrayList<Uri>?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(incomingFile, pickedUris) {
        val candidates = incomingFile?.let(::listOf) ?: pickedUris ?: return@LaunchedEffect
        val valid = withContext(Dispatchers.IO) { candidates.filter { activity.isObfsUri(it) } }
        selectedUris = ArrayList(valid)
        dialogStep = if (valid.isNotEmpty()) DecryptDialogStep.OUTPUT else null
        // Keep the snackbar coroutine alive when the pending request is acknowledged.
        if (valid.size != candidates.size) {
            snackbarHostState.showSnackbar(activity.getString(R.string.invalid_obfs_selection))
        }
        pickedUris = null
        incomingFile?.let(onIncomingFileHandled)
    }

    // Biometric quick decrypt
    val biometricAvailable = viewModel.biometricAuthManager.canAuthenticate() ==
            com.obfs.encrypt.security.BiometricStatus.AVAILABLE
    val hasStoredPassword = viewModel.biometricAuthManager.hasStoredPassword()
    val isBiometricEnabled = viewModel.biometricAuthManager.isBiometricEnabled()
    var biometricError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(dialogStep) {
        if (dialogStep == DecryptDialogStep.AUTHENTICATE) {
            // If biometric quick decrypt is enabled and files are selected, authenticate immediately
            if (biometricAvailable && hasStoredPassword && isBiometricEnabled && selectedUris.isNotEmpty()) {
                // Authenticate and decrypt
                biometricError = null

                val result = viewModel.biometricAuthManager.authenticate(
                    activity = activity as androidx.fragment.app.FragmentActivity,
                    title = activity.getString(R.string.quick_decrypt),
                    subtitle = activity.getString(R.string.auth_stored_password_subtitle)
                )

                when (result) {
                    is BiometricResult.Success -> {
                        val storedPassword = viewModel.getStoredPassword()
                        if (storedPassword != null) {
                            // Start decryption with stored password
                            viewModel.decryptFiles(selectedUris, storedPassword, deleteOriginal = false)
                            selectedUris = arrayListOf()
                            dialogStep = null
                            onNavigateToProgress("decrypt")
                        } else {
                            biometricError = activity.getString(R.string.failed)
                                dialogStep = DecryptDialogStep.PASSWORD
                        }
                    }
                    is BiometricResult.Cancelled,
                    is BiometricResult.UserCancelled -> {
                        biometricError = activity.getString(R.string.cancel)
                        dialogStep = DecryptDialogStep.PASSWORD
                    }
                    is BiometricResult.NotEnrolled -> {
                        biometricError = activity.getString(R.string.not_available)
                        dialogStep = DecryptDialogStep.PASSWORD
                    }
                    is BiometricResult.Error -> {
                        biometricError = result.message
                        dialogStep = DecryptDialogStep.PASSWORD
                    }
                    else -> {
                        biometricError = activity.getString(R.string.failed)
                        dialogStep = DecryptDialogStep.PASSWORD
                    }
                }
            } else {
                dialogStep = DecryptDialogStep.PASSWORD
            }
        }
    }

    FilePickerLauncher(pickType = pickType) { uris ->
        pickType = PickType.NONE
        if (uris.isNotEmpty()) pickedUris = ArrayList(uris)
    }

    if (dialogStep == DecryptDialogStep.OUTPUT) {
        val currentOutputUri by viewModel.currentOutputUri.collectAsStateWithLifecycle()

        OutputLocationDialog(
            currentOutputUri = currentOutputUri,
            onDismiss = {
                selectedUris = arrayListOf()
                dialogStep = null
            },
            onConfirm = { uri ->
                viewModel.setCurrentOutputDirectory(uri)
                dialogStep = DecryptDialogStep.AUTHENTICATE
            }
        )
    }

    if (dialogStep == DecryptDialogStep.PASSWORD) {
        PasswordDialog(
             uris = selectedUris,
             isFolder = false,
             onDismiss = { dialogStep = DecryptDialogStep.OUTPUT },
             onConfirm = { password, deleteOriginal ->
                  dialogStep = null
                  viewModel.decryptFiles(selectedUris, password, deleteOriginal)
                  selectedUris = arrayListOf()
                  onNavigateToProgress("decrypt")
             },
             showDeleteOption = true,
             isDecryption = true,
             viewModel = viewModel
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.decrypt_files),
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.8f)
                ),
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
    ) { paddingVals ->
        Column(
             modifier = Modifier
                 .fillMaxSize()
                 .padding(paddingVals)
                 .padding(horizontal = 24.dp)
                 .verticalScroll(rememberScrollState())
        ) {
             Spacer(modifier = Modifier.height(16.dp))

             // Quick Decrypt with Biometric (if available)
             if (biometricAvailable && hasStoredPassword && isBiometricEnabled && selectedUris.isEmpty()) {
                 ElevatedCard(
                     modifier = Modifier.fillMaxWidth(),
                     shape = MaterialTheme.shapes.large
                 ) {
                     Column(
                         modifier = Modifier
                             .fillMaxWidth()
                             .padding(16.dp)
                     ) {
                         Row(
                             modifier = Modifier.fillMaxWidth(),
                             horizontalArrangement = Arrangement.SpaceBetween,
                             verticalAlignment = Alignment.CenterVertically
                         ) {
                             Row(
                                 verticalAlignment = Alignment.CenterVertically,
                                 modifier = Modifier.weight(1f)
                             ) {
                                 Icon(
                                     imageVector = Icons.Filled.Fingerprint,
                                     contentDescription = null,
                                     tint = MaterialTheme.colorScheme.primary,
                                     modifier = Modifier.size(32.dp)
                                 )
                                 Spacer(modifier = Modifier.width(12.dp))
                                 Column {
                                     Text(
                                         text = stringResource(R.string.quick_decrypt),
                                         style = MaterialTheme.typography.titleMedium,
                                         fontWeight = FontWeight.Bold
                                     )
                                     Text(
                                         text = stringResource(R.string.quick_decrypt_subtitle),
                                         style = MaterialTheme.typography.bodySmall,
                                         color = MaterialTheme.colorScheme.onSurfaceVariant
                                     )
                                 }
                             }
                         }
                         
                         Spacer(modifier = Modifier.height(12.dp))
                         
                         // Show error if biometric failed
                         if (biometricError != null) {
                             Text(
                                 text = biometricError!!,
                                 style = MaterialTheme.typography.bodySmall,
                                 color = MaterialTheme.colorScheme.error,
                                 modifier = Modifier.padding(bottom = 8.dp)
                             )
                         }
                         
                         Text(
                             text = stringResource(R.string.quick_decrypt_description),
                             style = MaterialTheme.typography.bodySmall,
                             color = MaterialTheme.colorScheme.onSurfaceVariant,
                             modifier = Modifier.padding(bottom = 12.dp)
                         )
                         
                         Button(
                             onClick = { pickType = PickType.OBFS_MULTIPLE },
                             modifier = Modifier.fillMaxWidth()
                         ) {
                             Icon(
                                 imageVector = Icons.Filled.FileOpen,
                                 contentDescription = null,
                                 modifier = Modifier.padding(end = 8.dp)
                             )
                             Text(stringResource(R.string.select_files_to_decrypt))
                         }
                     }
                 }
                 
                 Spacer(modifier = Modifier.height(16.dp))
             }

             ActionCard(
                 title = stringResource(R.string.select_obfs_files),
                 subtitle = stringResource(R.string.select_obfs_files_subtitle),
                 icon = Icons.Default.FileOpen,
                 onClick = { pickType = PickType.OBFS_MULTIPLE }
             )
        }
    }
}

private fun android.content.Context.isObfsUri(uri: Uri): Boolean {
    return try {
        val displayName = contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        contentResolver.getType(uri) == "application/x-obfs" ||
            (displayName ?: uri.lastPathSegment.orEmpty()).endsWith(".obfs", ignoreCase = true)
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
