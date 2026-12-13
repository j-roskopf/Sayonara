package com.sayonara.app.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ServerSettingsDto(
    val version: Int = 1,
    val layout: LayoutSettings = LayoutSettings(),
    val downloads: DownloadSettings = DownloadSettings(),
    val matching: MatchingSettings = MatchingSettings(),
    val plex: PlexSettings = PlexSettings(),
    val ytDlp: YtDlpSettings = YtDlpSettings(),
)

@Serializable
data class LayoutSettings(
    val defaultTemplate: String = "{artist}/{album}/{title}",
    val customPresets: List<LayoutPreset> = emptyList(),
)

@Serializable
data class LayoutPreset(
    val id: String,
    val name: String,
    val template: String,
)

@Serializable
data class DownloadSettings(
    val defaultQuality: AudioQuality = AudioQuality.V0,
    val concurrency: Int = 2,
    val politeMode: Boolean = false,
)

@Serializable
data class MatchingSettings(
    val searchResults: Int = 10,
    val minScore: Int = 50,
)

@Serializable
data class PlexSettings(
    val enabled: Boolean = false,
    val sectionId: String? = null,
    val pathMaps: List<String> = emptyList(),
    val lockTitles: Boolean = true,
    val createPlaylists: Boolean = true,
    val replacePlaylists: Boolean = true,
    val scanWaitSeconds: Int = 60,
    val matchWaitSeconds: Int = 60,
    val matchTimeoutSeconds: Int = 900,
)

@Serializable
data class YtDlpSettings(
    val autoUpdate: Boolean = true,
)

@Serializable
data class YtDlpStatus(
    val version: String? = null,
    val lastCheckAt: String? = null,
    val lastResult: YtDlpUpdateResult? = null,
    val updating: Boolean = false,
)

@Serializable
sealed interface YtDlpUpdateResult {
    @Serializable
    @SerialName("up_to_date")
    data object UpToDate : YtDlpUpdateResult

    @Serializable
    @SerialName("updated")
    data class Updated(val from: String?, val to: String) : YtDlpUpdateResult

    @Serializable
    @SerialName("failed")
    data class Failed(val message: String) : YtDlpUpdateResult
}

@Serializable
data class LayoutPreviewRequest(
    val template: String,
    val jobId: String? = null,
)

@Serializable
data class LayoutPreview(
    val template: String,
    val rows: List<PreviewRow> = emptyList(),
    val errors: List<LayoutError> = emptyList(),
)

@Serializable
data class PreviewRow(
    val label: String,
    val relativePath: String,
)

@Serializable
data class LayoutError(
    val code: String,
    val message: String,
)

@Serializable
data class PublishedTrackDto(
    val id: String,
    val relativePath: String,
    val title: String,
    val artists: String,
    val album: String? = null,
    val jobId: String? = null,
    val template: String,
    val quality: AudioQuality,
    val sizeBytes: Long,
    val publishedAt: String,
    val missing: Boolean = false,
)
