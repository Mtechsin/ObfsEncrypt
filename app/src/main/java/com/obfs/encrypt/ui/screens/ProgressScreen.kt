package com.obfs.encrypt.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import com.obfs.encrypt.R
import com.obfs.encrypt.services.EncryptionWorker
import com.obfs.encrypt.ui.theme.Motion
import com.obfs.encrypt.viewmodel.MainViewModel
import com.obfs.encrypt.viewmodel.OperationOutcome

private enum class ProgressPhase(val title: Int) {
    PREPARING(R.string.progress_preparing),
    QUEUED(R.string.progress_queued),
    RUNNING(R.string.progress_running),
    PAUSED(R.string.progress_paused),
    SUCCESS(R.string.success),
    FAILED(R.string.failed),
    CANCELED(R.string.progress_canceled),
    IDLE(R.string.progress_no_operation);

    val inProgress: Boolean
        get() = this == PREPARING || this == QUEUED || this == RUNNING || this == PAUSED
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressScreen(
    viewModel: MainViewModel,
    onNavigateBack: () -> Unit
) {
    val progressState by viewModel.progressState.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val isActive by viewModel.isOperationActive.collectAsStateWithLifecycle()
    val isPaused by viewModel.isPaused.collectAsStateWithLifecycle()
    val outcome by viewModel.operationOutcome.collectAsStateWithLifecycle()
    val batchId by viewModel.progressBatchId.collectAsStateWithLifecycle()
    val workInfos by viewModel.batchWorkInfo.collectAsStateWithLifecycle()
    val work = workInfos.firstOrNull { it.id.toString() == batchId }
    val batchProgress = work?.progress
    val progress = batchProgress?.getFloat(EncryptionWorker.KEY_PROGRESS, 0f) ?: progressState.progress
    val phase = when (work?.state) {
        WorkInfo.State.SUCCEEDED -> ProgressPhase.SUCCESS
        WorkInfo.State.FAILED -> ProgressPhase.FAILED
        WorkInfo.State.CANCELLED -> ProgressPhase.CANCELED
        WorkInfo.State.RUNNING -> ProgressPhase.RUNNING
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> ProgressPhase.QUEUED
        null -> when {
            batchId != null -> ProgressPhase.QUEUED
            isActive && isPaused -> ProgressPhase.PAUSED
            isActive && progressState.currentFile == null -> ProgressPhase.PREPARING
            isActive -> ProgressPhase.RUNNING
            outcome == OperationOutcome.SUCCESS -> ProgressPhase.SUCCESS
            outcome == OperationOutcome.FAILED -> ProgressPhase.FAILED
            outcome == OperationOutcome.CANCELED -> ProgressPhase.CANCELED
            else -> ProgressPhase.IDLE
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.progress)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                }
            )
        }
    ) { padding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp)
            ) {
                AnimatedContent(
                    targetState = phase,
                    contentKey = { it.inProgress },
                    transitionSpec = {
                        (fadeIn(tween(Motion.Standard)) togetherWith fadeOut(tween(Motion.Fast)))
                            .using(SizeTransform { _, _ -> tween(Motion.Standard) })
                    },
                    label = "operation_result"
                ) { title ->
                    if (title.inProgress) {
                        val index = batchProgress?.getInt(EncryptionWorker.KEY_CURRENT_FILE_INDEX, 0)
                            ?: progressState.currentFileIndex
                        val count = batchProgress?.getInt(EncryptionWorker.KEY_TOTAL_FILES, 0)
                            ?: progressState.totalFiles
                        val file = batchProgress?.getString(EncryptionWorker.KEY_CURRENT_FILE)
                            ?: progressState.currentFile
                        val paused = title == ProgressPhase.PAUSED
                        val preparing = title == ProgressPhase.PREPARING || progressState.isIndeterminate
                        val animatedProgress = animateFloatAsState(
                            targetValue = progress.coerceIn(0f, 1f),
                            animationSpec = if (paused) snap() else tween(Motion.Standard),
                            label = "operation_progress"
                        )
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.extraLarge,
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(
                                    text = stringResource(title.title),
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (index > 0 && count > 1) {
                                    Text(stringResource(R.string.progress_file_number, index, count))
                                }
                                if (!file.isNullOrBlank()) {
                                    Text(file, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (preparing && !paused && phase.inProgress) {
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                } else {
                                    LinearProgressIndicator(
                                        progress = { animatedProgress.value },
                                        modifier = Modifier.fillMaxWidth().height(8.dp)
                                    )
                                }
                                if (!preparing && title != ProgressPhase.QUEUED) {
                                    Text(
                                        text = java.text.NumberFormat.getPercentInstance().format(progress.toDouble()),
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                }
                                if (progressState.etaSeconds >= 0 && !paused && batchId == null) {
                                    Text(
                                        stringResource(R.string.progress_eta, progressState.etaFormatted),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                        ) {
                            if (batchId == null && isActive) {
                                FilledTonalButton(onClick = viewModel::togglePause, enabled = phase.inProgress) {
                                    Text(stringResource(if (paused) R.string.progress_resume else R.string.progress_pause))
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    viewModel.cancelOperation()
                                    onNavigateBack()
                                },
                                enabled = phase.inProgress
                            ) {
                                Text(stringResource(R.string.cancel_operation))
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            if (title == ProgressPhase.SUCCESS || title == ProgressPhase.FAILED) {
                                val success = title == ProgressPhase.SUCCESS
                                Icon(
                                    imageVector = if (success) Icons.Default.CheckCircle else Icons.Default.Cancel,
                                    contentDescription = null,
                                    modifier = Modifier.size(64.dp),
                                    tint = if (success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                            }
                            Text(
                                text = stringResource(title.title),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.headlineMedium,
                                textAlign = TextAlign.Center
                            )
                            if (statusMessage.isNotBlank() && title != ProgressPhase.CANCELED) {
                                Text(
                                    statusMessage,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                            FilledTonalButton(onClick = onNavigateBack) {
                                Text(stringResource(R.string.return_home))
                            }
                        }
                    }
                }
            }
        }
    }
}
