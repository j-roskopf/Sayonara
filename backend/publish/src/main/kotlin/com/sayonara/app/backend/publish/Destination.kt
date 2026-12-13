package com.sayonara.app.backend.publish

import com.sayonara.app.backend.FileModes
import com.sayonara.app.layout.RelativePath
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

class AlreadyExistsException(val path: RelativePath) : RuntimeException("Already exists: $path")

class PathOutsideLibraryException(val path: RelativePath) :
    com.sayonara.app.backend.ApiException(
        com.sayonara.app.api.ApiErrorCodes.PathOutsideLibrary,
        "Path escapes the library root: $path",
        io.ktor.http.HttpStatusCode.BadRequest,
    )

data class PublishedLocation(
    val relativePath: RelativePath,
    val absolutePath: Path,
    val sizeBytes: Long,
)

interface Destination {
    suspend fun exists(rel: RelativePath): Boolean

    suspend fun publish(staged: Path, rel: RelativePath, overwrite: Boolean): PublishedLocation

    suspend fun delete(rel: RelativePath)

    suspend fun pruneEmptyParents(rel: RelativePath)
}

/**
 * Publishes into a mounted library path. Same-filesystem moves are atomic; a cross-filesystem
 * publish copies to `{target}.sayonara-part`, verifies the size, then atomically renames.
 * Partial downloads never appear at the final path.
 */
class MountedPathDestination(
    private val root: Path,
    private val umask: String = "002",
    private val sameFileStore: (Path, Path) -> Boolean = { left, right ->
        Files.getFileStore(left) == Files.getFileStore(right)
    },
) : Destination {
    private val rootReal: Path by lazy { root.toRealPath() }

    override suspend fun exists(rel: RelativePath): Boolean =
        resolve(rel).let { Files.isRegularFile(it) }

    override suspend fun publish(staged: Path, rel: RelativePath, overwrite: Boolean): PublishedLocation {
        val target = resolve(rel)
        if (Files.exists(target) && !overwrite) throw AlreadyExistsException(rel)
        val parent = target.parent
        Files.createDirectories(parent)
        FileModes.applyDirectory(parent, umask)

        if (sameFileStore(staged, parent)) {
            try {
                if (overwrite) {
                    Files.move(
                        staged,
                        target,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } else {
                    Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE)
                }
                FileModes.applyFile(target, umask)
            } catch (error: java.nio.file.AtomicMoveNotSupportedException) {
                copyVerifyRename(staged, target, rel, overwrite)
            } catch (error: java.nio.file.FileSystemException) {
                if (error.reason?.contains("cross-device", ignoreCase = true) == true) {
                    copyVerifyRename(staged, target, rel, overwrite)
                } else {
                    throw error
                }
            }
        } else {
            copyVerifyRename(staged, target, rel, overwrite)
        }
        return PublishedLocation(rel, target, Files.size(target))
    }

    private fun copyVerifyRename(
        staged: Path,
        target: Path,
        rel: RelativePath,
        overwrite: Boolean,
    ) {
        val temp = target.resolveSibling(target.fileName.toString() + ".sayonara-part")
        try {
            Files.copy(staged, temp, StandardCopyOption.REPLACE_EXISTING)
            FileModes.applyFile(temp, umask)
            val sourceSize = Files.size(staged)
            val copiedSize = Files.size(temp)
            if (sourceSize != copiedSize) {
                throw java.io.IOException("Copy verification failed: $sourceSize != $copiedSize")
            }
            java.io.FileOutputStream(temp.toFile(), true).use { it.fd.sync() }
            if (overwrite) {
                Files.move(
                    temp,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } else {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE)
            }
            FileModes.applyFile(target, umask)
        } catch (error: Throwable) {
            Files.deleteIfExists(temp)
            if (error is FileAlreadyExistsException && !overwrite) throw AlreadyExistsException(rel)
            throw error
        }
        Files.deleteIfExists(staged)
    }

    override suspend fun delete(rel: RelativePath) {
        val target = resolve(rel)
        if (Files.isRegularFile(target)) {
            Files.delete(target)
            pruneEmptyParents(rel)
        }
    }

    override suspend fun pruneEmptyParents(rel: RelativePath) {
        var current = resolve(rel).parent
        while (current != null && current != rootReal && current.startsWith(rootReal)) {
            val empty = runCatching {
                Files.newDirectoryStream(current).use { stream -> !stream.iterator().hasNext() }
            }.getOrDefault(false)
            if (!empty) break
            Files.deleteIfExists(current)
            current = current.parent
        }
    }

    /** Resolves a relative path, rejecting anything that escapes through `..` or a symlink. */
    fun resolve(rel: RelativePath): Path {
        val candidate = rootReal.resolve(rel.value).normalize()
        if (!candidate.startsWith(rootReal)) throw PathOutsideLibraryException(rel)

        var ancestor: Path? = candidate
        while (ancestor != null && !Files.exists(ancestor, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            ancestor = ancestor.parent
        }
        if (ancestor != null) {
            val realAncestor = runCatching { ancestor.toRealPath() }.getOrNull()
            if (realAncestor == null || !realAncestor.startsWith(rootReal)) {
                throw PathOutsideLibraryException(rel)
            }
        }
        if (Files.isSymbolicLink(candidate)) {
            val real = runCatching { candidate.toRealPath() }.getOrNull()
            if (real == null || !real.startsWith(rootReal)) throw PathOutsideLibraryException(rel)
        }
        return candidate
    }
}
