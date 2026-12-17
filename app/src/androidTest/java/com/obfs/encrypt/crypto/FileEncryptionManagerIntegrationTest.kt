package com.obfs.encrypt.crypto

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obfs.encrypt.data.AppDirectoryManager
import com.obfs.encrypt.data.FileEncryptionManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class FileEncryptionManagerIntegrationTest {
    @get:Rule val folder = TemporaryFolder()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = FileEncryptionManager(context, EncryptionHelper(), AppDirectoryManager(context))
    private val password = "disposable-test-password".toCharArray()

    @Test fun directRoundTripPreservesExistingFiles() = runBlocking {
        val source = folder.newFile("sample.txt").apply { writeText("Round-trip fixture") }
        val archive = encrypt(source)
        try {
            manager.decryptUri(Uri.fromFile(archive), null, "wrong-password".toCharArray()) { _, _, _ -> }
            fail("Expected decryption to reject a wrong password")
        } catch (_: SecurityException) {
            assertEquals(setOf("sample.txt", "sample.txt.obfs"), folder.root.list()!!.toSet())
        }

        assertTrue(manager.decryptUri(Uri.fromFile(archive), null, password) { _, _, _ -> }.success)
        val copy = File(folder.root, "sample (1).txt")
        assertEquals("Round-trip fixture", copy.readText())
        assertEquals(copy.readText(), source.readText())
    }

    @Test fun corruptedFooterDoesNotPublishPlaintext() = runBlocking {
        val archive = encrypt(folder.newFile("sample.txt").apply { writeText("Unpublished fixture") })
        val damaged = archive.readBytes()
        damaged[damaged.lastIndex] = (damaged.last().toInt() xor 1).toByte()
        archive.writeBytes(damaged)

        val result = manager.decryptUri(Uri.fromFile(archive), null, password) { _, _, _ -> }

        assertFalse(result.success)
        assertFalse(File(folder.root, "sample (1).txt").exists())
        assertTrue(archive.exists())
    }

    @Test fun cancelledEncryptionLeavesOnlyTheSource() = runBlocking {
        val source = folder.newFile("sample.txt").apply { writeText("Cancellation fixture") }
        val started = CompletableDeferred<Unit>()
        val operation = launch {
            manager.encryptUri(Uri.fromFile(source), null, password, EncryptionMethod.FAST) { _, _, _ ->
                started.complete(Unit)
                awaitCancellation()
            }
        }
        try {
            withTimeout(10_000) { started.await() }
        } finally {
            operation.cancelAndJoin()
        }
        assertEquals(setOf("sample.txt"), folder.root.list()!!.toSet())
    }

    private suspend fun encrypt(source: File): File {
        manager.encryptUri(Uri.fromFile(source), null, password, EncryptionMethod.FAST) { _, _, _ -> }
        return File(source.parentFile, "${source.name}.obfs")
    }
}
