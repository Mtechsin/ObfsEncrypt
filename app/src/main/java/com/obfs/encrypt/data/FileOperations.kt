package com.obfs.encrypt.data

import java.io.File
import java.io.IOException

/** Copy before deleting a source, and never silently replace an existing file. */
internal object FileOperations {
    fun transfer(source: File, destination: File, move: Boolean): File {
        require(destination.isDirectory && destination.canWrite()) { "Destination is not writable" }
        val target = File(destination, source.name)
        val sourcePath = source.canonicalPath
        val targetPath = target.canonicalPath
        require(sourcePath != targetPath) { "Source and destination are the same" }
        require(!source.isDirectory || !targetPath.startsWith(sourcePath + File.separator)) {
            "Cannot copy a folder into itself"
        }
        require(!target.exists()) { "A file with this name already exists" }
        val created = if (source.isDirectory) target.mkdir() else target.createNewFile()
        if (!created) throw IOException("Could not create destination")
        try {
            if (source.isDirectory) {
                if (!source.copyRecursively(target, overwrite = false)) {
                    throw IOException("Could not copy folder")
                }
            } else {
                source.inputStream().use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        } catch (error: Exception) {
            target.deleteRecursively()
            throw error
        }
        if (move && !source.deleteRecursively()) {
            throw IOException("File copied, but the original could not be removed")
        }
        return target
    }
}
