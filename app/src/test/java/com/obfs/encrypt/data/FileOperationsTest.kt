package com.obfs.encrypt.data

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileOperationsTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun copyPreservesOriginalAndContents() {
        val source = temporaryFolder.newFile("source.txt").apply { writeText("keep me") }
        val destination = temporaryFolder.newFolder("destination")
        val result = FileOperations.transfer(source, destination, move = false)
        assertEquals("keep me", source.readText())
        assertEquals("keep me", result.readText())
    }

    @Test fun moveRemovesOriginalAfterCopy() {
        val source = temporaryFolder.newFile("source.txt").apply { writeText("move me") }
        val result = FileOperations.transfer(source, temporaryFolder.newFolder("destination"), move = true)
        assertFalse(source.exists())
        assertEquals("move me", result.readText())
    }

    @Test fun copyingToSameFolderKeepsOriginal() {
        val source = temporaryFolder.newFile("source.txt").apply { writeText("original") }
        assertThrows(IllegalArgumentException::class.java) {
            FileOperations.transfer(source, source.parentFile!!, move = true)
        }
        assertEquals("original", source.readText())
    }

    @Test fun existingDestinationIsNeverOverwritten() {
        val source = temporaryFolder.newFile("source.txt").apply { writeText("original") }
        val destination = temporaryFolder.newFolder("destination")
        val existing = File(destination, source.name).apply { writeText("existing") }
        assertThrows(IllegalArgumentException::class.java) {
            FileOperations.transfer(source, destination, move = true)
        }
        assertEquals("existing", existing.readText())
        assertEquals("original", source.readText())
    }

    @Test fun cannotCopyFolderIntoItsChild() {
        val source = temporaryFolder.newFolder("source")
        val child = File(source, "child").apply { mkdir() }
        assertThrows(IllegalArgumentException::class.java) {
            FileOperations.transfer(source, child, move = false)
        }
        assertFalse(File(child, source.name).exists())
    }

    @Test fun failedCopyRemovesPartialDestination() {
        val missing = File(temporaryFolder.root, "missing.txt")
        val destination = temporaryFolder.newFolder("destination")
        assertThrows(java.io.IOException::class.java) {
            FileOperations.transfer(missing, destination, move = false)
        }
        assertFalse(File(destination, missing.name).exists())
    }

    @Test fun folderCopyIncludesNestedFiles() {
        val source = temporaryFolder.newFolder("source")
        File(source, "nested").mkdir()
        File(source, "nested/file.txt").writeText("nested content")
        val result = FileOperations.transfer(source, temporaryFolder.newFolder("destination"), move = false)
        assertEquals("nested content", File(result, "nested/file.txt").readText())
        assertTrue(File(source, "nested/file.txt").exists())
    }
}
