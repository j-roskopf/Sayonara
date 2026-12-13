package com.sayonara.app.backend

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions

object FileModes {
    fun directoryPermissions(umask: String): Set<PosixFilePermission> =
        permissions(0b111_111_111 and umaskMask(umask))

    fun filePermissions(umask: String): Set<PosixFilePermission> =
        permissions(0b110_110_110 and umaskMask(umask))

    fun applyDirectory(path: Path, umask: String) {
        runCatching { Files.setPosixFilePermissions(path, directoryPermissions(umask)) }
    }

    fun applyFile(path: Path, umask: String) {
        runCatching { Files.setPosixFilePermissions(path, filePermissions(umask)) }
    }

    private fun umaskMask(umask: String): Int {
        val parsed = umask.trim().removePrefix("0").toIntOrNull(8) ?: 2
        return parsed.inv() and 0b111_111_111
    }

    private fun permissions(bits: Int): Set<PosixFilePermission> {
        val permissions = mutableSetOf<PosixFilePermission>()
        if (bits and 0b100_000_000 != 0) permissions += PosixFilePermission.OWNER_READ
        if (bits and 0b010_000_000 != 0) permissions += PosixFilePermission.OWNER_WRITE
        if (bits and 0b001_000_000 != 0) permissions += PosixFilePermission.OWNER_EXECUTE
        if (bits and 0b000_100_000 != 0) permissions += PosixFilePermission.GROUP_READ
        if (bits and 0b000_010_000 != 0) permissions += PosixFilePermission.GROUP_WRITE
        if (bits and 0b000_001_000 != 0) permissions += PosixFilePermission.GROUP_EXECUTE
        if (bits and 0b000_000_100 != 0) permissions += PosixFilePermission.OTHERS_READ
        if (bits and 0b000_000_010 != 0) permissions += PosixFilePermission.OTHERS_WRITE
        if (bits and 0b000_000_001 != 0) permissions += PosixFilePermission.OTHERS_EXECUTE
        return permissions
    }
}
