package com.obfs.encrypt.services

import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.obfs.encrypt.MainActivity
import com.obfs.encrypt.data.AppDirectoryManager
import com.obfs.encrypt.data.BatchEncryptionManager
import com.obfs.encrypt.data.PermissionHelper
import com.obfs.encrypt.security.SecureKeyStore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackgroundEncryptionIntegrationTest {
    @Test
    fun backgroundWorkerEncryptsFileAndKeepsOriginal() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("Requires storage access to write the batch output", PermissionHelper.hasStoragePermission(context))

        val sourceDirectory = checkNotNull(context.externalCacheDir)
        val outputDirectory = checkNotNull(AppDirectoryManager(context).getOutputDirectory())
        val source = File.createTempFile("batch-input-", ".txt", sourceDirectory)
        val output = File(outputDirectory, "${source.name}.obfs")
        val password = "background-encryption-test".toCharArray()
        var workId: String? = null

        try {
            source.writeText("Background encryption regression test")
            val sourceUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", source)
            ActivityScenario.launch(MainActivity::class.java).use {
                val manager = BatchEncryptionManager(context, SecureKeyStore())
                val id = manager.enqueueBatch(EncryptionWorker.OPERATION_ENCRYPT, listOf(sourceUri), password)
                workId = id
                val result = withTimeout(30_000) {
                    manager.getWorkInfoById(id).filterNotNull().first { it.state.isFinished }
                }

                assertEquals(WorkInfo.State.SUCCEEDED, result.state)
                assertTrue(output.length() > source.length())
                assertTrue(source.isFile)
            }
        } finally {
            workId?.let { WorkManager.getInstance(context).cancelWorkById(UUID.fromString(it)) }
            password.fill('\u0000')
            source.delete()
            output.delete()
        }
    }
}
