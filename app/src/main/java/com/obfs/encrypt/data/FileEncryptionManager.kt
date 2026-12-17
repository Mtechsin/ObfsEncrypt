package com.obfs.encrypt.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.obfs.encrypt.crypto.DecryptionResult
import com.obfs.encrypt.crypto.EncryptionHelper
import com.obfs.encrypt.crypto.EncryptionMethod
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileEncryptionManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val encryptionHelper: EncryptionHelper,
    private val appDirectoryManager: AppDirectoryManager
) {
    suspend fun encryptUri(
        sourceUri: Uri,
        customOutputDirUri: Uri?,
        password: CharArray,
        method: EncryptionMethod = EncryptionMethod.STANDARD,
        enableIntegrityCheck: Boolean = true,
        keyfileBytes: ByteArray? = null,
        isPaused: StateFlow<Boolean> = MutableStateFlow(false),
        progressCallback: suspend (current: Long, total: Long, startTime: Long) -> Unit
    ) {
        stageOutput(sourceUri, customOutputDirUri, encrypt = true, isPaused, shouldPublish = { true }) { input, output, size ->
            encryptionHelper.encrypt(
                inputStream = input,
                outputStream = output,
                password = password,
                method = method,
                progressCallback = progressCallback,
                totalSize = size,
                keyfileBytes = keyfileBytes,
                enableIntegrityCheck = enableIntegrityCheck,
                isPaused = isPaused
            )
        }
    }

    suspend fun decryptUri(
        sourceUri: Uri,
        customOutputDirUri: Uri?,
        password: CharArray,
        verifyIntegrity: Boolean = true,
        keyfileBytes: ByteArray? = null,
        isPaused: StateFlow<Boolean> = MutableStateFlow(false),
        progressCallback: suspend (current: Long, total: Long, startTime: Long) -> Unit
    ): DecryptionResult =
        stageOutput(
            sourceUri, customOutputDirUri, encrypt = false, isPaused,
            shouldPublish = { result: DecryptionResult ->
                result.success && result.integrityResult?.isValid != false
            }
        ) { input, output, size ->
            encryptionHelper.decrypt(
                inputStream = input,
                outputStream = output,
                password = password,
                progressCallback = progressCallback,
                totalSize = size,
                keyfileBytes = keyfileBytes,
                verifyIntegrity = verifyIntegrity,
                isPaused = isPaused
            )
        }

    private suspend fun <T> stageOutput(
        sourceUri: Uri,
        customOutputDirUri: Uri?,
        encrypt: Boolean,
        isPaused: StateFlow<Boolean>,
        shouldPublish: (T) -> Boolean,
        transform: suspend (InputStream, OutputStream, Long) -> T
    ): T = withContext(Dispatchers.IO) {
        val source = sourceDocument(sourceUri)
        val resolver = context.contentResolver
        val staged = File.createTempFile("obfs_", ".tmp", context.cacheDir)
        try {
            val result = (resolver.openInputStream(sourceUri)
                ?: throw IllegalStateException("Could not open the source file")).use { input ->
                staged.outputStream().use { output -> transform(input, output, source.length()) }
            }
            if (shouldPublish(result)) {
                currentCoroutineContext().ensureActive()
                val destination = destinationLock.withLock { reserveDestination(source, customOutputDirUri, encrypt) }
                try {
                    val output = resolver.openOutputStream(destination, "w")
                        ?: throw IllegalStateException("Could not open the output file")
                    output.use { finalOutput ->
                        staged.inputStream().use { input ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            try {
                                while (true) {
                                    while (isPaused.value) delay(200)
                                    currentCoroutineContext().ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    finalOutput.write(buffer, 0, count)
                                }
                            } finally {
                                buffer.fill(0)
                            }
                        }
                    }
                    currentCoroutineContext().ensureActive()
                } catch (error: Exception) {
                    if (!removeOutput(destination)) {
                        error.addSuppressed(java.io.IOException("Could not remove the unfinished output"))
                    }
                    throw error
                }
            }
            result
        } finally {
            staged.delete()
        }
    }

    internal fun sourceDocument(uri: Uri): DocumentFile =
        if (uri.scheme == "file") {
            DocumentFile.fromFile(File(requireNotNull(uri.path) { "Missing file path" }))
        } else {
            DocumentFile.fromSingleUri(context, uri)
                ?: throw IllegalArgumentException("Could not read the source file")
        }

    private fun removeOutput(uri: Uri): Boolean = runCatching {
        if (uri.scheme == "file") {
            val file = File(requireNotNull(uri.path))
            file.delete() || !file.exists()
        } else {
            DocumentsContract.deleteDocument(context.contentResolver, uri)
        }
    }.getOrDefault(false)

    private val destinationLock = Mutex()

    private suspend fun reserveDestination(source: DocumentFile, outputDirectory: Uri?, encrypt: Boolean): Uri {
        val sourceName = source.name.orEmpty().ifBlank { "file_${System.currentTimeMillis()}" }
        val outputName = if (encrypt) {
            "$sourceName.obfs"
        } else {
            sourceName.dropLast(if (sourceName.endsWith(".obfs", ignoreCase = true)) 5 else 0)
                .ifBlank { "decrypted_${System.currentTimeMillis()}" }
        }
        val name = sanitizeFileName(outputName)
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mimeType = if (encrypt) "application/octet-stream" else
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"

        if (outputDirectory != null) {
            val folder = DocumentFile.fromTreeUri(context, outputDirectory)
                ?: throw IllegalStateException("Output directory could not be opened")
            check(folder.isDirectory && folder.canWrite()) { "Output directory is not writable" }
            return reserveDocument(folder, name, mimeType).uri
        }

        if (source.uri.scheme == "file") {
            val parent = File(requireNotNull(source.uri.path)).parentFile
            if (parent != null && parent.canWrite()) return Uri.fromFile(reserveFile(parent, name))
        } else {
            val parent = source.parentFile
            if (parent != null && parent.canWrite()) return reserveDocument(parent, name, mimeType).uri
        }

        val fallbackDirectory = appDirectoryManager.getOutputDirectory()
            ?: throw IllegalStateException("Could not access default output directory")
        return Uri.fromFile(reserveFile(fallbackDirectory, name))
    }

    private suspend fun reserveDocument(parent: DocumentFile, name: String, mimeType: String): DocumentFile {
        val names = HashSet<String>()
        forEachChild(parent.uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)) { row, columns ->
            row.getString(columns[0])?.let(names::add)
        }
        val availableName = candidateNames(name).first { it !in names }
        return parent.createFile(mimeType, availableName)
            ?: throw IllegalStateException("Failed to create output file")
    }

    internal suspend fun listTreeFiles(root: Uri): List<Uri> {
        val folders = ArrayDeque<Uri>()
        val visited = hashSetOf(root)
        val files = linkedSetOf<Uri>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        folders.add(root)
        while (folders.isNotEmpty()) {
            val directory = folders.removeFirst()
            forEachChild(directory, projection) { row, columns ->
                val child = DocumentsContract.buildDocumentUriUsingTree(directory, row.getString(columns[0]))
                if (row.getString(columns[1]) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (visited.add(child)) folders.add(child)
                } else {
                    files.add(child)
                }
            }
        }
        return files.toList()
    }

    // Read child metadata together, avoiding one provider call per DocumentFile property.
    private suspend fun forEachChild(directory: Uri, projection: Array<String>, visit: (android.database.Cursor, IntArray) -> Unit) {
        val job = currentCoroutineContext()
        job.ensureActive()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            directory, DocumentsContract.getDocumentId(directory)
        )
        val cursor = context.contentResolver.query(children, projection, null, null, null)
            ?: throw java.io.IOException("Could not list folder")
        cursor.use {
            val columns = IntArray(projection.size) { index -> cursor.getColumnIndexOrThrow(projection[index]) }
            while (it.moveToNext()) {
                job.ensureActive()
                visit(it, columns)
            }
        }
    }

    private fun reserveFile(parent: File, name: String): File =
        candidateNames(name).map { File(parent, it) }.first { it.createNewFile() }

    private fun candidateNames(name: String): Sequence<String> = sequence {
        yield(name)
        val extensionStart = name.lastIndexOf('.')
        val base = if (extensionStart > 0) name.substring(0, extensionStart) else name
        val extension = if (extensionStart > 0) name.substring(extensionStart) else ""
        var suffix = 1
        while (true) {
            yield("$base ($suffix)$extension")
            suffix++
        }
    }

    internal fun sanitizeFileName(name: String): String {
        val clean = name.substringAfterLast('/').substringAfterLast('\\')
            .filter { it.code >= 0x20 }
            .takeUnless { it.isBlank() || it == "." || it == ".." }
            ?: return "file_${System.currentTimeMillis()}"
        if (clean.toByteArray().size <= 200) return clean

        val extensionStart = clean.lastIndexOf('.')
        val suffix = if (extensionStart > 0) clean.substring(extensionStart)
            .takeIf { it.toByteArray().size <= 24 }.orEmpty() else ""
        val base = clean.removeSuffix(suffix)
        var end = 0
        var length = suffix.toByteArray().size
        while (end < base.length) {
            val next = base.offsetByCodePoints(end, 1)
            length += base.substring(end, next).toByteArray().size
            if (length > 200) break
            end = next
        }
        return base.substring(0, end) + suffix
    }
}
