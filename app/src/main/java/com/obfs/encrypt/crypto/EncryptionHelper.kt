package com.obfs.encrypt.crypto

import android.net.Uri
import com.lambdapioneer.argon2kt.Argon2Kt
import com.lambdapioneer.argon2kt.Argon2Mode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Core Encryption Logic — Chunked AES-256-GCM with Integrity Verification
 *
 * WHY CHUNKED ENCRYPTION:
 * Android's Conscrypt AES-GCM implementation buffers the *entire* ciphertext internally
 * until doFinal() is called (to verify the authentication tag at the end). This means
 * calling cipher.update() on a 160MB file tries to hold 160MB+tag in RAM, causing OOM.
 *
 * The fix: split the plaintext into fixed-size chunks (CHUNK_SIZE = 1MB). Each chunk
 * is independently encrypted with AES-256-GCM using its own nonce (base_nonce XOR chunk_index).
 * Each encrypted chunk is prefixed by a 4-byte big-endian length so the decryptor knows
 * exactly how many bytes to read for each chunk.
 *
 * FILE FORMAT (OBFSv4):
 *   [6 bytes]  magic   = "OBFSv4"
 *   [16 bytes] argon2 salt
 *   [12 bytes] base nonce
 *   [1 byte]  encryption method ordinal (0=FAST, 1=STANDARD, 2=STRONG)
 *   [1 byte]  integrity check enabled flag
 *   [1 byte]  header HMAC enabled flag (always 1 for v4)
 *   [32 bytes] HMAC-SHA256 of header (for tamper detection)
 *   [N chunks] each chunk:
 *       [4 bytes] big-endian ciphertext length (including 16-byte GCM tag)
 *       [M bytes] AES-GCM ciphertext + tag
 *   [if integrity check enabled:]
 *       [32 bytes] SHA-256 checksum of plaintext
 *       [32 bytes] HMAC-SHA256 of checksum
 *
 * FILE FORMAT (OBFSv3):
 *   [6 bytes]  magic   = "OBFSv3"
 *   [16 bytes] argon2 salt
 *   [12 bytes] base nonce
 *   [1 byte]  encryption method ordinal (0=FAST, 1=STANDARD, 2=STRONG)
 *   [1 byte]  integrity check enabled flag
 *   [N chunks] each chunk:
 *       [4 bytes] big-endian ciphertext length (including 16-byte GCM tag)
 *       [M bytes] AES-GCM ciphertext + tag
 *   [if integrity check enabled:]
 *       [32 bytes] SHA-256 checksum of plaintext
 *       [32 bytes] HMAC-SHA256 of checksum
 *
 * LEGACY FORMAT (OBFSv2):
 *   [6 bytes]  magic   = "OBFSv2"
 *   [16 bytes] argon2 salt
 *   [12 bytes] base nonce
 *   [N chunks] each chunk (method defaults to STANDARD)
 *
 * NONCE DERIVATION:
 *   chunk_nonce = base_nonce XOR little-endian(chunk_index as 8 bytes padded to 12)
 *   This is safe because each (key, nonce) pair is unique per chunk.
 */
class EncryptionHelper(private val argon2Kt: Argon2Kt = Argon2Kt()) {

    companion object {
        const val MAGIC_HEADER = "OBFSv4"  // Updated to v4 with header HMAC
        const val MAGIC_HEADER_V3 = "OBFSv3"
        const val MAGIC_HEADER_V2 = "OBFSv2"
        const val SALT_LENGTH = 16
        const val NONCE_LENGTH = 12
        const val METHOD_LENGTH = 1
        const val GCM_TAG_LENGTH = 128 // bits
        const val CHUNK_SIZE = 1 * 1024 * 1024 // 1 MB per chunk — safe for GCM buffering

        // Integrity verification constants
        const val SHA256_CHECKSUM_LENGTH = 32
        const val HMAC_SHA256_LENGTH = 32
        const val HEADER_HMAC_LENGTH = 32

        // Keyfile constants
        const val KEYFILE_MIN_SIZE = 16
        const val KEYFILE_MAX_SIZE = 1024 * 1024 // 1MB max keyfile size
    }

    suspend fun deriveKey(
        password: CharArray,
        salt: ByteArray,
        method: EncryptionMethod = EncryptionMethod.STANDARD
    ): ByteArray = withContext(Dispatchers.Default) {
        val passwordBytes = String(password).toByteArray(Charsets.UTF_8)

        try {
            argon2Kt.hash(
                mode = Argon2Mode.ARGON2_ID,
                password = passwordBytes,
                salt = salt,
                tCostInIterations = method.tCostInIterations,
                mCostInKibibyte = method.mCostInKibibyte,
                parallelism = method.parallelism,
                hashLengthInBytes = 32
            ).rawHashAsByteArray()
        } finally {
            passwordBytes.fill(0)
        }
    }
    
    /**
     * Derive a key from a keyfile.
     * The keyfile bytes are hashed with SHA-256, then run through Argon2id
     * with the per-file salt — ALWAYS, even when no password is supplied.
     *
     * Fixed HIGH-01: the old path returned the raw SHA-256(keyfile) when
     * password == null, skipping salt and Argon2id, so every file encrypted
     * with the same keyfile shared one identical AES key. Now the salt
     * diversifies each file's key.
     */
    suspend fun deriveKeyFromKeyfile(
        keyfileBytes: ByteArray,
        password: CharArray? = null,
        salt: ByteArray,
        method: EncryptionMethod = EncryptionMethod.STANDARD
    ): ByteArray = withContext(Dispatchers.Default) {
        // First, hash the keyfile bytes with SHA-256
        val keyfileHash = MessageDigest.getInstance("SHA-256").run {
            update(keyfileBytes)
            digest()
        }
        
        // Always run Argon2id with the per-file salt so each file gets a unique key.
        val argonInput: ByteArray = if (password != null) {
            String(password).toByteArray(Charsets.UTF_8) + keyfileHash
        } else {
            // Keyfile-only mode: keyfile hash is the Argon2 password input.
            keyfileHash.copyOf()
        }
        try {
            val result = argon2Kt.hash(
                mode = Argon2Mode.ARGON2_ID,
                password = argonInput,
                salt = salt,
                tCostInIterations = method.tCostInIterations,
                mCostInKibibyte = method.mCostInKibibyte,
                parallelism = method.parallelism,
                hashLengthInBytes = 32
            )
            return@withContext result.rawHashAsByteArray()
        } finally {
            Arrays.fill(argonInput, 0.toByte())
            keyfileHash.fill(0)
        }
    }

    /**
     * Derive a unique per-chunk nonce by XOR-ing the base nonce with the chunk index.
     * chunk_index fits in 8 bytes; the remaining 4 bytes stay zero-padded (safe for up to
     * 2^64 chunks which is astronomically large).
     *
     * Visible for testing.
     */
    internal fun chunkNonce(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
        val nonce = baseNonce.copyOf()
        // XOR the last 8 bytes with the chunk index (little-endian)
        val indexBytes = ByteBuffer.allocate(8).putLong(chunkIndex).array()
        for (i in 0 until 8) {
            nonce[NONCE_LENGTH - 8 + i] = (nonce[NONCE_LENGTH - 8 + i].toInt() xor indexBytes[i].toInt()).toByte()
        }
        return nonce
    }
    
    /**
     * Compute SHA-256 checksum of data.
     */
    suspend fun computeChecksum(data: ByteArray): ByteArray = withContext(Dispatchers.Default) {
        MessageDigest.getInstance("SHA-256").run {
            update(data)
            digest()
        }
    }
    
    /**
     * Compute SHA-256 checksum of an input stream.
     */
    suspend fun computeChecksum(inputStream: InputStream): ByteArray = withContext(Dispatchers.Default) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        var bytesRead: Int
        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
            digest.update(buffer, 0, bytesRead)
        }
        digest.digest()
    }
    
    /**
     * Compute HMAC-SHA256 for data integrity verification.
     */
    suspend fun computeHmac(data: ByteArray, key: ByteArray): ByteArray = withContext(Dispatchers.Default) {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        mac.doFinal(data)
    }
    
    /**
     * Verify HMAC-SHA256.
     */
    suspend fun verifyHmac(data: ByteArray, key: ByteArray, expectedHmac: ByteArray): Boolean = 
        withContext(Dispatchers.Default) {
            val computedHmac = computeHmac(data, key)
            java.security.MessageDigest.isEqual(computedHmac, expectedHmac)
        }
    
    /**
     * Read a keyfile and return its contents.
     * Validates file size constraints.
     */
    suspend fun readKeyfile(file: File): ByteArray = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.canRead()) {
            throw IllegalArgumentException("Keyfile does not exist or cannot be read")
        }
        if (file.length() < KEYFILE_MIN_SIZE) {
            throw IllegalArgumentException("Keyfile too small (minimum $KEYFILE_MIN_SIZE bytes)")
        }
        if (file.length() > KEYFILE_MAX_SIZE) {
            throw IllegalArgumentException("Keyfile too large (maximum $KEYFILE_MAX_SIZE bytes)")
        }
        file.readBytes()
    }
    
    /**
     * Read a keyfile from a URI and return its contents.
     */
    suspend fun readKeyfile(contentResolver: android.content.ContentResolver, uri: Uri): ByteArray = 
        withContext(Dispatchers.IO) {
            contentResolver.openInputStream(uri)?.use { stream ->
                val buffer = ByteArray(KEYFILE_MAX_SIZE + 1)
                try {
                    val count = readFully(stream, buffer)
                    require(count >= KEYFILE_MIN_SIZE) { "Keyfile too small (minimum $KEYFILE_MIN_SIZE bytes)" }
                    require(count <= KEYFILE_MAX_SIZE) { "Keyfile too large (maximum $KEYFILE_MAX_SIZE bytes)" }
                    buffer.copyOf(count)
                } finally {
                    buffer.fill(0)
                }
            } ?: throw IllegalArgumentException("Cannot read keyfile from URI")
        }
    
    /**
     * Generate a random keyfile.
     */
    fun generateKeyfile(size: Int = 256): ByteArray {
        require(size in KEYFILE_MIN_SIZE..KEYFILE_MAX_SIZE) {
            "Keyfile size must be between $KEYFILE_MIN_SIZE and $KEYFILE_MAX_SIZE bytes"
        }
        return ByteArray(size).apply { SecureRandom().nextBytes(this) }
    }

    suspend fun encrypt(
        inputStream: InputStream,
        outputStream: OutputStream,
        password: CharArray,
        method: EncryptionMethod = EncryptionMethod.STANDARD,
        progressCallback: suspend (Long, Long, Long) -> Unit,
        totalSize: Long = 0L,
        keyfileBytes: ByteArray? = null,
        enableIntegrityCheck: Boolean = false,
        isPaused: StateFlow<Boolean> = MutableStateFlow(false)
    ) = withContext(Dispatchers.IO) {
        var derivedKey: ByteArray? = null
        var plainBuf = ByteArray(0)
        try {
            val salt = ByteArray(SALT_LENGTH).apply { SecureRandom().nextBytes(this) }
            val baseNonce = ByteArray(NONCE_LENGTH).apply { SecureRandom().nextBytes(this) }

            // Derive key (Argon2 — slow by design, or from keyfile)
            val key = if (keyfileBytes != null) {
                deriveKeyFromKeyfile(keyfileBytes, password, salt, method)
            } else {
                deriveKey(password, salt, method)
            }
            derivedKey = key
            val secretKey = SecretKeySpec(key, "AES")

            // Build header data for HMAC computation
            val headerData = ByteArrayOutputStream()
            headerData.write(MAGIC_HEADER.toByteArray(Charsets.UTF_8)) // 6 bytes
            headerData.write(salt)                                       // 16 bytes
            headerData.write(baseNonce)                                  // 12 bytes
            headerData.write(method.ordinal)                             // 1 byte
            headerData.write(if (enableIntegrityCheck) 1 else 0)        // 1 byte
            headerData.write(1) // Header HMAC enabled flag (always 1 for v4)

            // Compute HMAC of header data
            val header = headerData.toByteArray()
            val headerHmac = computeHmac(header, key)

            // Write header + HMAC
            outputStream.write(header)
            outputStream.write(headerHmac) // 32 bytes

            val fileSize = if (totalSize > 0) totalSize else null
            val startTime = System.currentTimeMillis()
            var totalBytesRead = 0L
            var chunkIndex = 0L
            var lastUpdateTime = startTime

            // For integrity check, use streaming digest to avoid OOM
            val checksumDigest = if (enableIntegrityCheck) {
                MessageDigest.getInstance("SHA-256")
            } else null

            progressCallback(0, fileSize ?: 1L, startTime)

            // Read and encrypt chunk by chunk
            // Size is only a hint. Probe one extra byte before growing to a full chunk.
            val initialSize = when {
                fileSize == null -> DEFAULT_BUFFER_SIZE
                fileSize >= CHUNK_SIZE -> CHUNK_SIZE
                else -> fileSize.toInt() + 1
            }
            plainBuf = ByteArray(initialSize)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val prefix = ByteBuffer.allocate(Int.SIZE_BYTES)
            var encrypted = ByteArray(0)
            while (true) {
                while (isPaused.value) delay(200)
                yield()
                var bytesRead = readFully(inputStream, plainBuf)
                if (bytesRead == 0) break
                if (bytesRead == plainBuf.size && bytesRead < CHUNK_SIZE) {
                    val small = plainBuf
                    plainBuf = small.copyOf(CHUNK_SIZE)
                    small.fill(0)
                    bytesRead = readFully(inputStream, plainBuf, start = bytesRead)
                }

                // Update checksum digest before encryption to ensure original data is hashed
                checksumDigest?.update(plainBuf, 0, bytesRead)

                val nonce = chunkNonce(baseNonce, chunkIndex)
                cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH, nonce))

                // doFinal on ≤1MB — safe, bounded memory
                val capacity = cipher.getOutputSize(bytesRead)
                if (encrypted.size < capacity) encrypted = ByteArray(capacity)
                val written = cipher.doFinal(plainBuf, 0, bytesRead, encrypted)

                // Write 4-byte big-endian length prefix then ciphertext+tag
                outputStream.write(prefix.putInt(0, written).array())
                outputStream.write(encrypted, 0, written)

                totalBytesRead += bytesRead
                chunkIndex++

                val currentTime = System.currentTimeMillis()
                if (currentTime - lastUpdateTime >= 100) {
                    val reportTotal = fileSize ?: (totalBytesRead * 1.2).toLong().coerceAtLeast(1)
                    progressCallback(totalBytesRead, reportTotal, startTime)
                    lastUpdateTime = currentTime
                }
            }

            // Write integrity check if enabled
            if (enableIntegrityCheck && checksumDigest != null) {
                val checksum = checksumDigest.digest()
                val hmac = computeHmac(checksum, key)

                outputStream.write(checksum)
                outputStream.write(hmac)
            }

            outputStream.flush()
            headerData.close()

            val finalSize = fileSize ?: totalBytesRead
            progressCallback(finalSize, finalSize, startTime)

        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            com.obfs.encrypt.diagnostics.AppLogger.e("EncryptionHelper", "Encryption failed", e)
            throw e
        } finally {
            plainBuf.fill(0)
            derivedKey?.fill(0)
            inputStream.close()
            outputStream.close()
        }
    }

    suspend fun decrypt(
        inputStream: InputStream,
        outputStream: OutputStream,
        password: CharArray,
        @Suppress("UNUSED_PARAMETER") method: EncryptionMethod = EncryptionMethod.STANDARD,
        progressCallback: suspend (Long, Long, Long) -> Unit,
        totalSize: Long = 0L,
        keyfileBytes: ByteArray? = null,
        @Suppress("UNUSED_PARAMETER") verifyIntegrity: Boolean = false,
        isPaused: StateFlow<Boolean> = MutableStateFlow(false)
    ): DecryptionResult = withContext(Dispatchers.IO) {
        val stream = BufferedInputStream(inputStream)
        var derivedKey: ByteArray? = null
        try {
            val magic = stream.readExact(MAGIC_HEADER.length, "file header")
            val version = String(magic, Charsets.UTF_8)
            require(version == MAGIC_HEADER || version == MAGIC_HEADER_V3 || version == MAGIC_HEADER_V2) {
                "Invalid OBFS file format"
            }
            val salt = stream.readExact(SALT_LENGTH, "salt")
            val baseNonce = stream.readExact(NONCE_LENGTH, "nonce")
            val storedMethod: EncryptionMethod
            val hasIntegrityCheck: Boolean
            if (version == MAGIC_HEADER_V2) {
                storedMethod = EncryptionMethod.STANDARD
                hasIntegrityCheck = false
            } else {
                storedMethod = EncryptionMethod.entries.getOrNull(stream.read())
                    ?: throw IllegalArgumentException("Corrupted file: invalid encryption method")
                val flag = stream.read()
                require(flag == 0 || flag == 1) { "Corrupted file: invalid integrity flag" }
                hasIntegrityCheck = flag == 1
            }
            val expectedHeaderHmac = if (version == MAGIC_HEADER) {
                require(stream.read() == 1) { "Corrupted file: missing header authentication" }
                stream.readExact(HEADER_HMAC_LENGTH, "header authentication")
            } else {
                null
            }

            val key = if (keyfileBytes != null) {
                deriveKeyFromKeyfile(keyfileBytes, password, salt, storedMethod)
            } else {
                deriveKey(password, salt, storedMethod)
            }
            derivedKey = key
            if (expectedHeaderHmac != null) {
                val header = magic + salt + baseNonce +
                    byteArrayOf(storedMethod.ordinal.toByte(), if (hasIntegrityCheck) 1 else 0, 1)
                if (!verifyHmac(header, key, expectedHeaderHmac)) {
                    throw SecurityException("Incorrect password or corrupted file header")
                }
            }

            val startTime = System.currentTimeMillis()
            val fileSize = totalSize.takeIf { it > 0 }
            val digest = if (hasIntegrityCheck) MessageDigest.getInstance("SHA-256") else null
            val trailer = digest?.let { ByteArray(SHA256_CHECKSUM_LENGTH + HMAC_SHA256_LENGTH) }
            val secretKey = SecretKeySpec(key, "AES")
            val prefix = ByteBuffer.allocate(Int.SIZE_BYTES)
            val chunkLength = prefix.array()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            var encrypted = ByteArray(0)
            var plain = ByteArray(0)
            val tagBytes = GCM_TAG_LENGTH / Byte.SIZE_BITS
            var chunkIndex = 0L
            var encryptedBytesRead = 0L
            var lastUpdateTime = startTime
            progressCallback(0, fileSize ?: 1L, startTime)

            while (true) {
                while (isPaused.value) delay(200)
                yield()

                if (trailer != null) {
                    // A footer is exactly the last 64 bytes, even when a provider has no size metadata.
                    stream.mark(trailer.size + 1)
                    if (readFully(stream, trailer) != trailer.size) {
                        throw IllegalArgumentException("Corrupted file: missing integrity footer")
                    }
                    if (stream.read() == -1) break
                    stream.reset()
                }

                val lengthBytes = readFully(stream, chunkLength)
                if (lengthBytes == 0) break
                require(lengthBytes == chunkLength.size) { "Corrupted file: truncated chunk length" }
                val length = prefix.getInt(0)
                require(length in tagBytes..CHUNK_SIZE + tagBytes) { "Corrupted file: invalid chunk length" }
                if (encrypted.size < length) encrypted = ByteArray(length)
                require(readFully(stream, encrypted, length) == length) { "Corrupted file: truncated encrypted chunk" }
                cipher.init(
                    Cipher.DECRYPT_MODE, secretKey,
                    GCMParameterSpec(GCM_TAG_LENGTH, chunkNonce(baseNonce, chunkIndex))
                )
                val capacity = cipher.getOutputSize(length)
                if (plain.size < capacity) plain = ByteArray(capacity)
                try {
                    val written = cipher.doFinal(encrypted, 0, length, plain)
                    outputStream.write(plain, 0, written)
                    digest?.update(plain, 0, written)
                } finally {
                    plain.fill(0)
                }
                encryptedBytesRead += length + chunkLength.size
                chunkIndex++

                val now = System.currentTimeMillis()
                if (now - lastUpdateTime >= 100) {
                    progressCallback(encryptedBytesRead, fileSize ?: encryptedBytesRead, startTime)
                    lastUpdateTime = now
                }
            }

            val integrity = if (trailer != null && digest != null) {
                val checksum = trailer.copyOfRange(0, SHA256_CHECKSUM_LENGTH)
                val hmac = trailer.copyOfRange(SHA256_CHECKSUM_LENGTH, trailer.size)
                val validHmac = verifyHmac(checksum, key, hmac)
                val validChecksum = validHmac && MessageDigest.isEqual(checksum, digest.digest())
                IntegrityResult(
                    hmacValid = validHmac,
                    checksumValid = validChecksum,
                    message = when {
                        !validHmac -> "Integrity authentication failed"
                        !validChecksum -> "Integrity checksum mismatch"
                        else -> "Integrity verified"
                    }
                )
            } else {
                null
            }
            outputStream.flush()
            val finalSize = fileSize ?: encryptedBytesRead
            progressCallback(finalSize, finalSize, startTime)
            DecryptionResult(success = integrity?.isValid != false, integrityResult = integrity)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: javax.crypto.AEADBadTagException) {
            throw SecurityException("Incorrect password or corrupted encrypted data", error)
        } catch (error: java.security.GeneralSecurityException) {
            throw SecurityException("Decryption failed due to a security error", error)
        } finally {
            derivedKey?.fill(0)
            stream.close()
        }
    }

    private fun InputStream.readExact(size: Int, name: String): ByteArray {
        val bytes = ByteArray(size)
        require(readFully(this, bytes) == size) { "Corrupted file: truncated $name" }
        return bytes
    }
    /** Fill [start, end) up to EOF and return the first unfilled offset. */
    private fun readFully(stream: InputStream, buf: ByteArray, end: Int = buf.size, start: Int = 0): Int {
        var offset = start
        while (offset < end) {
            val read = stream.read(buf, offset, end - offset)
            if (read < 0) break
            if (read == 0) {
                val byte = stream.read()
                if (byte < 0) break
                buf[offset++] = byte.toByte()
            } else {
                offset += read
            }
        }
        return offset
    }
}

/**
 * Result of a decryption operation including integrity verification status.
 */
data class DecryptionResult(
    val success: Boolean,
    val integrityResult: IntegrityResult? = null
)

/**
 * Integrity verification result.
 */
data class IntegrityResult(
    val hmacValid: Boolean,
    val checksumValid: Boolean,
    val message: String
) {
    val isValid: Boolean get() = hmacValid && checksumValid
}
