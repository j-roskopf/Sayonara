package com.sayonara.app.api

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * JSON configuration used by both the server and every client.
 * `explicitNulls = false` keeps payloads small; `ignoreUnknownKeys = true` makes additive
 * contract changes non-breaking.
 */
val SayonaraJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    classDiscriminator = "type"
}

@Serializable
data class ApiError(
    val code: String,
    val message: String,
    val details: Map<String, String> = emptyMap(),
)

object ApiErrorCodes {
    const val Unauthorized = "unauthorized"
    const val NotFound = "not_found"
    const val ValidationFailed = "validation_failed"
    const val UnsupportedSource = "unsupported_source"
    const val SpotifyCredentialsMissing = "spotify_credentials_missing"
    const val SpotifyError = "spotify_error"
    const val ListenBrainzError = "listenbrainz_error"
    const val YtDlpError = "ytdlp_error"
    const val CsvInvalid = "csv_invalid"
    const val UploadExpired = "upload_expired"
    const val TemplateInvalid = "template_invalid"
    const val InvalidState = "invalid_state"
    const val JobsRunning = "jobs_running"
    const val SecretEnvLocked = "secret_env_locked"
    const val SettingsConflict = "settings_conflict"
    const val PathOutsideLibrary = "path_outside_library"
    const val Internal = "internal"
}

object ApiRoutes {
    const val Base = "/api"
    const val Health = "$Base/health"
    const val ServerInfo = "$Base/server/info"
    const val SourcesCsv = "$Base/sources/csv"
    const val JobsResolve = "$Base/jobs/resolve"
    const val Jobs = "$Base/jobs"
    const val JobsBulkDelete = "$Jobs/bulk-delete"
    const val Events = "$Base/events"
    const val LibraryTracks = "$Base/library/tracks"
    const val Settings = "$Base/settings"
    const val SettingsSecrets = "$Base/settings/secrets"
    const val SettingsCookies = "$Base/settings/cookies"
    const val SpotifyTest = "$Base/settings/spotify/test"
    const val PlexTest = "$Base/settings/plex/test"
    const val PlexPlaylists = "$Base/plex/playlists"
    const val LayoutPreview = "$Base/layout/preview"
    const val LayoutPresets = "$Base/layout/presets"
    const val YtDlp = "$Base/ytdlp"
    const val YtDlpUpdate = "$Base/ytdlp/update"

    fun job(id: String) = "$Jobs/$id"
    fun cancelJob(id: String) = "$Jobs/$id/cancel"
    fun retryFailed(id: String) = "$Jobs/$id/retry-failed"
    fun resumeJob(id: String) = "$Jobs/$id/resume"
    fun finishJob(id: String) = "$Jobs/$id/finish"
    fun plexSync(id: String) = "$Jobs/$id/plex-sync"
    fun reviewTrack(jobId: String, trackId: String) = "$Jobs/$jobId/tracks/$trackId/review"
    fun retryTrack(jobId: String, trackId: String) = "$Jobs/$jobId/tracks/$trackId/retry"
    fun rematchTrack(jobId: String, trackId: String) = "$Jobs/$jobId/tracks/$trackId/rematch"
    fun redownloadTrack(id: String) = "$LibraryTracks/$id/redownload"
    fun libraryTrack(id: String) = "$LibraryTracks/$id"
    fun secret(key: String) = "$SettingsSecrets/$key"
}

@Serializable
data class Health(
    val status: String,
    val version: String,
)

@Serializable
data class Page<T>(
    val items: List<T>,
    val nextCursor: String? = null,
)

@Serializable
data class ServerInfo(
    val version: String,
    val ytDlp: YtDlpStatus,
    val libraryDir: String,
    val stagingDir: String,
    val sameFilesystem: Boolean,
    val uid: Int?,
    val gid: Int?,
    val umask: String,
    val warnings: List<String> = emptyList(),
)

@Serializable
data class CheckReport(
    val passed: Boolean,
    val checks: List<CheckResult>,
)

@Serializable
data class CheckResult(
    val name: String,
    val passed: Boolean,
    val detail: String? = null,
)

@Serializable
data class CsvUpload(
    val uploadId: String,
    val filename: String,
    val rowCount: Int,
    val expiresAt: String,
)

@Serializable
data class SecretValue(val value: String)

@Serializable
data class SecretStatus(
    val key: String,
    val isSet: Boolean,
    val source: SecretSource,
    val updatedAt: String? = null,
)

@Serializable
enum class SecretSource {
    @kotlinx.serialization.SerialName("env")
    Env,

    @kotlinx.serialization.SerialName("app")
    App,

    @kotlinx.serialization.SerialName("none")
    None,
}

object SecretKeys {
    const val SpotifyClientId = "spotify.clientId"
    const val SpotifyClientSecret = "spotify.clientSecret"
    const val PlexUrl = "plex.url"
    const val PlexToken = "plex.token"
    const val YoutubeCookies = "youtube.cookies"

    val all = listOf(SpotifyClientId, SpotifyClientSecret, PlexUrl, PlexToken, YoutubeCookies)
}
