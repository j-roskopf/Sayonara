package com.sayonara.app.backend.publish

import com.sayonara.app.backend.FileModes
import java.nio.file.Files
import java.nio.file.Path

class StagingArea(
    private val root: Path,
    private val umask: String = "002",
) {
    fun jobDir(jobId: String): Path = root.resolve(jobId)

    fun trackDir(jobId: String, trackId: String): Path {
        val dir = jobDir(jobId).resolve(trackId)
        Files.createDirectories(dir)
        FileModes.applyDirectory(dir, umask)
        return dir
    }

    fun clearTrack(jobId: String, trackId: String) {
        deleteRecursively(jobDir(jobId).resolve(trackId))
    }

    fun clearJob(jobId: String) {
        deleteRecursively(jobDir(jobId))
    }

    /** On startup, staging folders whose job is not running are removed. */
    fun cleanupOrphans(activeJobIds: Set<String>) {
        if (!Files.isDirectory(root)) return
        Files.newDirectoryStream(root).use { stream ->
            stream.forEach { dir ->
                if (Files.isDirectory(dir) && dir.fileName.toString() !in activeJobIds) {
                    deleteRecursively(dir)
                }
            }
        }
    }

    fun isEmpty(jobId: String): Boolean {
        val dir = jobDir(jobId)
        if (!Files.isDirectory(dir)) return true
        return Files.list(dir).use { stream -> !stream.findAny().isPresent }
    }

    private fun deleteRecursively(path: Path) {
        if (!Files.exists(path)) return
        Files.walk(path).use { stream ->
            stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }
}
