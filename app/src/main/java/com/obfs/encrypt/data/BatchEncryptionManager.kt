package com.obfs.encrypt.data

import android.content.Context
import android.net.Uri
import androidx.work.*
import com.google.gson.Gson
import com.obfs.encrypt.crypto.EncryptionMethod
import com.obfs.encrypt.security.SecureKeyStore
import com.obfs.encrypt.services.EncryptionWorker
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Singleton
class BatchEncryptionManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val secureKeyStore: SecureKeyStore
) {
    private val workManager = WorkManager.getInstance(context)
    private val gson = Gson()

    fun enqueueBatch(
        operation: String,
        uris: List<Uri>,
        password: CharArray,
        method: EncryptionMethod = EncryptionMethod.STANDARD,
        deleteOriginal: Boolean = false,
        enableIntegrity: Boolean = false,
        outputDirectory: Uri? = null,
        keyfileUri: Uri? = null,
        shredOriginal: Boolean = true
    ): String {
        // Initialize KeyStore if not already
        if (!secureKeyStore.isInitialized()) {
            secureKeyStore.initialize()
        }

        // Encrypt password securely
        val encryptedPassword = secureKeyStore.encryptPassword(password)
            ?: throw SecurityException("Failed to encrypt password for batch operation")

        // Save encrypted password to a temporary file
        val tempPasswordFile = File.createTempFile("obfs_batch_", ".bin", context.cacheDir)
        var urisFile: File? = null
        try {
            tempPasswordFile.writeText(gson.toJson(encryptedPassword))

            // Large URI lists can exceed WorkManager's 10 KB input limit.
            urisFile = File.createTempFile("obfs_uris_", ".json", context.cacheDir)
            urisFile.writeText(gson.toJson(uris.map { it.toString() }))

            val inputData = workDataOf(
                EncryptionWorker.KEY_OPERATION to operation,
                EncryptionWorker.KEY_FILE_URIS_FILE to urisFile.absolutePath,
                EncryptionWorker.KEY_PASSWORD_FILE to tempPasswordFile.absolutePath,
                EncryptionWorker.KEY_METHOD to method.name,
                EncryptionWorker.KEY_DELETE_ORIGINAL to deleteOriginal,
                EncryptionWorker.KEY_SHRED_ORIGINAL to shredOriginal,
                EncryptionWorker.KEY_ENABLE_INTEGRITY to enableIntegrity,
                EncryptionWorker.KEY_OUTPUT_DIRECTORY to outputDirectory?.toString(),
                EncryptionWorker.KEY_KEYFILE_URI to keyfileUri?.toString()
            )

            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()

            val workRequest = OneTimeWorkRequestBuilder<EncryptionWorker>()
                .setInputData(inputData)
                .setConstraints(constraints)
                .addTag("batch_operation")
                .addTag(operation)
                .build()

            workManager.enqueue(workRequest).result.get()
            return workRequest.id.toString()
        } catch (error: Exception) {
            tempPasswordFile.delete()
            urisFile?.delete()
            throw error
        }
    }

    fun getWorkInfoById(id: String): Flow<WorkInfo?> {
        return workManager.getWorkInfoByIdFlow(java.util.UUID.fromString(id))
    }

    fun cancelAll() {
        workManager.cancelAllWorkByTag("batch_operation")
    }

    fun cancel(id: String) {
        workManager.cancelWorkById(java.util.UUID.fromString(id))
    }

    fun pruneWork() {
        workManager.pruneWork()
    }
}
