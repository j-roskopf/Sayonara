package com.sayonara.app.updates

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class UpdatePlatform {
    Android,
    Ios,
    MacOs,
    Windows,
    LinuxDeb,
    LinuxFlatpak,
    Web,
    Other,
}

data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val digest: String?,
) {
    val sha256Digest: String?
        get() = digest.normalizedSha256Digest()
}

data class AvailableUpdate(
    val versionName: String,
    val releaseName: String?,
    val releaseNotes: String?,
    val releasePageUrl: String,
    val asset: ReleaseAsset?,
)

enum class UpdateInstallPhase {
    Downloading,
    ReadyToInstall,
    Installing,
}

data class UpdateInstallProgress(
    val phase: UpdateInstallPhase,
    val message: String,
    val fraction: Float? = null,
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data object Current : AppUpdateState
    data class Available(val update: AvailableUpdate) : AppUpdateState
    data class Installing(
        val update: AvailableUpdate,
        val message: String,
        val progress: Float? = null,
    ) : AppUpdateState
    data class Failed(val message: String, val lastKnownUpdate: AvailableUpdate? = null) : AppUpdateState
}

sealed interface UpdateInstallResult {
    val message: String

    data class Started(
        override val message: String,
    ) : UpdateInstallResult

    data class OpenedReleasePage(
        override val message: String,
    ) : UpdateInstallResult

    data class RequiresUserAction(
        override val message: String,
    ) : UpdateInstallResult
}

interface PlatformUpdateInstaller {
    val platform: UpdatePlatform
    val preferredArch: String?
        get() = null

    suspend fun install(
        update: AvailableUpdate,
        onProgress: (UpdateInstallProgress) -> Unit = {},
        confirmInstall: suspend (AvailableUpdate) -> Boolean = { true },
    ): UpdateInstallResult
}

expect fun createPlatformUpdateInstaller(): PlatformUpdateInstaller

@Serializable
internal data class GitHubReleaseDto(
    @SerialName("tag_name")
    val tagName: String,
    @SerialName("html_url")
    val htmlUrl: String,
    val name: String? = null,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList(),
)

@Serializable
internal data class GitHubAssetDto(
    val name: String,
    @SerialName("browser_download_url")
    val browserDownloadUrl: String,
    val size: Long = 0L,
    val digest: String? = null,
    val state: String? = null,
) {
    fun toReleaseAsset(): ReleaseAsset =
        ReleaseAsset(
            name = name,
            downloadUrl = browserDownloadUrl,
            sizeBytes = size,
            digest = digest,
        )
}

/**
 * Comparable release version supporting both Sayonara's UTC timestamp versions
 * (e.g. `2026.12.13.1848`, `2026.12.12`) and semantic versions (`1.2.3`, `v1.2.3`, `release/1.2.3`).
 */
internal data class ReleaseVersion(
    val parts: List<Int>,
    val normalized: String,
) : Comparable<ReleaseVersion> {
    override fun compareTo(other: ReleaseVersion): Int {
        val count = maxOf(parts.size, other.parts.size)
        for (i in 0 until count) {
            val left = parts.getOrElse(i) { 0 }
            val right = other.parts.getOrElse(i) { 0 }
            if (left != right) return left.compareTo(right)
        }
        return 0
    }

    override fun toString(): String = normalized

    companion object {
        private val VersionPattern = Regex("""(?:release/|v)?([0-9]+(?:\.[0-9]+){1,})(?:[-+].*)?""")

        fun parse(value: String?): ReleaseVersion? {
            val match = VersionPattern.matchEntire(value?.trim().orEmpty()) ?: return null
            val raw = match.groupValues[1]
            val parts = raw.split('.').map { segment -> segment.toIntOrNull() ?: return null }
            return ReleaseVersion(parts = parts, normalized = raw)
        }
    }
}

internal fun selectUpdateAsset(
    platform: UpdatePlatform,
    assets: List<GitHubAssetDto>,
    preferredArch: String? = null,
): ReleaseAsset? {
    val uploadedAssets = assets.filter { asset ->
        asset.browserDownloadUrl.isNotBlank() && asset.state?.equals("uploaded", ignoreCase = true) != false
    }
    val archTokens = archAliases(preferredArch)

    fun firstWithExtension(vararg extensions: String): ReleaseAsset? =
        extensions.firstNotNullOfOrNull { extension ->
            val matching = uploadedAssets.filter { asset ->
                asset.name.endsWith(extension, ignoreCase = true)
            }
            if (matching.isEmpty()) {
                null
            } else if (archTokens.isNotEmpty()) {
                matching.firstOrNull { asset ->
                    val lower = asset.name.lowercase()
                    archTokens.any { token -> token in lower }
                } ?: matching.first()
            } else {
                matching.first()
            }
        }?.toReleaseAsset()

    return when (platform) {
        UpdatePlatform.Android -> firstWithExtension(".apk")
        UpdatePlatform.MacOs -> firstWithExtension(".pkg", ".dmg")
        UpdatePlatform.Windows -> firstWithExtension(".msi")
        UpdatePlatform.LinuxFlatpak -> firstWithExtension(".flatpak")
        UpdatePlatform.LinuxDeb -> firstWithExtension(".deb")
        UpdatePlatform.Ios,
        UpdatePlatform.Web,
        UpdatePlatform.Other,
        -> null
    }
}

private fun archAliases(arch: String?): List<String> =
    when (arch?.trim()?.lowercase()) {
        "aarch64", "arm64" -> listOf("arm64", "aarch64")
        "x86_64", "amd64", "x64" -> listOf("x86_64", "amd64", "x64")
        else -> emptyList()
    }

internal fun String?.normalizedSha256Digest(): String? {
    val normalized = this?.trim()?.lowercase()?.removePrefix("sha256:") ?: return null
    return normalized.takeIf { it.length == 64 && it.all { char -> char in '0'..'9' || char in 'a'..'f' } }
}
