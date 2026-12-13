package com.sayonara.app.backend

import com.sayonara.app.api.ServerInfo
import com.sayonara.app.api.YtDlpStatus
import java.nio.file.FileStore
import java.nio.file.Files
import java.nio.file.Path

class ServerInfoProvider(
    private val config: BackendConfig,
    private val ytDlpStatus: () -> YtDlpStatus,
    private val extraWarnings: () -> List<String> = { emptyList() },
    private val ownerUid: (Path) -> Int? = ::unixUid,
    private val processUid: () -> Int? = ::currentUid,
    private val processGid: () -> Int? = ::currentGid,
) {
    fun serverInfo(): ServerInfo {
        val warnings = mutableListOf<String>()
        warnings += checkOwnership()
        if (!sameFilesystem()) {
            warnings += "Staging and library are on different filesystems; publishes fall back to copy-verify-rename."
        }
        warnings += extraWarnings()
        return ServerInfo(
            version = config.version,
            ytDlp = ytDlpStatus(),
            libraryDir = config.libraryDir.toString(),
            stagingDir = config.stagingDir.toString(),
            sameFilesystem = sameFilesystem(),
            uid = processUid(),
            gid = processGid(),
            umask = effectiveUmask(config.umask),
            warnings = warnings.filter { it.isNotBlank() },
        )
    }

    fun sameFilesystem(): Boolean = runCatching {
        // Docker bind mounts report different FileStores even for the same host dataset.
        // Compare the underlying device first, then fall back to FileStore.
        val libraryDevice = Files.getAttribute(config.libraryDir, "unix:dev")
        val stagingDevice = Files.getAttribute(config.stagingDir, "unix:dev")
        if (libraryDevice != null && stagingDevice != null) {
            libraryDevice == stagingDevice
        } else {
            val libraryStore: FileStore = Files.getFileStore(config.libraryDir)
            val stagingStore: FileStore = Files.getFileStore(config.stagingDir)
            libraryStore == stagingStore
        }
    }.getOrDefault(false)

    fun checkOwnership(): List<String> = runCatching {
        val probe = config.libraryDir.resolve(".sayonara-owner-probe")
        Files.writeString(probe, "sayonara")
        try {
            val owner = ownerUid(probe)
            val runningUid = processUid()
            if (owner != null && runningUid != null && owner != runningUid) {
                listOf(
                    "The library probe file is owned by uid $owner but the server runs as uid $runningUid. " +
                        "Check PUID/PGID and the volume permissions.",
                )
            } else {
                emptyList()
            }
        } finally {
            Files.deleteIfExists(probe)
        }
    }.getOrDefault(emptyList())
}
