package com.sayonara.app.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class AudioQuality {
    @SerialName("v0")
    V0,

    @SerialName("cbr320")
    Cbr320,

    @SerialName("cbr192")
    Cbr192,
    ;

    /** yt-dlp `--audio-quality` argument for this setting. */
    val ytDlpArgument: String
        get() = when (this) {
            V0 -> "0"
            Cbr320 -> "320K"
            Cbr192 -> "192K"
        }

    val label: String
        get() = when (this) {
            V0 -> "V0 VBR (best)"
            Cbr320 -> "320 kbps"
            Cbr192 -> "192 kbps"
        }

    val shortLabel: String
        get() = when (this) {
            V0 -> "V0 VBR"
            Cbr320 -> "320k"
            Cbr192 -> "192k"
        }
}

@Serializable
enum class JobState {
    @SerialName("draft")
    Draft,

    @SerialName("queued")
    Queued,

    @SerialName("running")
    Running,

    @SerialName("awaitingReview")
    AwaitingReview,

    @SerialName("completed")
    Completed,

    @SerialName("completedWithIssues")
    CompletedWithIssues,

    @SerialName("failed")
    Failed,

    @SerialName("cancelled")
    Cancelled,
    ;

    val isTerminal: Boolean
        get() = this == Completed || this == CompletedWithIssues || this == Failed || this == Cancelled
}

@Serializable
sealed interface TrackState {
    @Serializable
    @SerialName("pending")
    data object Pending : TrackState

    @Serializable
    @SerialName("matching")
    data object Matching : TrackState

    @Serializable
    @SerialName("needsReview")
    data class NeedsReview(val reason: ReviewReason) : TrackState

    @Serializable
    @SerialName("downloading")
    data class Downloading(val bytes: Long, val totalBytes: Long? = null) : TrackState

    @Serializable
    @SerialName("tagging")
    data object Tagging : TrackState

    @Serializable
    @SerialName("publishing")
    data object Publishing : TrackState

    @Serializable
    @SerialName("published")
    data class Published(val relativePath: String) : TrackState

    @Serializable
    @SerialName("skipped")
    data class Skipped(val reason: SkipReason, val existingPath: String? = null) : TrackState

    @Serializable
    @SerialName("failed")
    data class Failed(val code: String, val message: String, val hint: String? = null) : TrackState

    @Serializable
    @SerialName("cancelled")
    data object Cancelled : TrackState
}

@Serializable
enum class SkipReason {
    @SerialName("duplicate")
    Duplicate,

    @SerialName("deselected")
    Deselected,

    @SerialName("user")
    User,
}

@Serializable
enum class ReviewReason {
    @SerialName("below_threshold")
    BelowThreshold,

    @SerialName("duration_mismatch")
    DurationMismatch,

    @SerialName("no_candidates")
    NoCandidates,
}

@Serializable
sealed interface DuplicateStatus {
    @Serializable
    @SerialName("none")
    data object None : DuplicateStatus

    @Serializable
    @SerialName("exists_at_path")
    data class ExistsAtPath(val path: String) : DuplicateStatus

    @Serializable
    @SerialName("previously_published")
    data class PreviouslyPublished(
        val path: String,
        val jobId: String? = null,
        val publishedAt: String? = null,
    ) : DuplicateStatus
}

@Serializable
data class MatchDto(
    val videoId: String? = null,
    val url: String,
    val title: String? = null,
    val channel: String? = null,
    val score: Int,
    val reasons: List<String> = emptyList(),
)

@Serializable
data class CandidateDto(
    val videoId: String,
    val url: String,
    val title: String,
    val channel: String? = null,
    val durationMs: Long? = null,
    val viewCount: Long? = null,
    val thumbnailUrl: String? = null,
    val score: Int,
    val reasons: List<String> = emptyList(),
    val durationDeltaMs: Long? = null,
)

@Serializable
data class TrackCounts(
    val total: Int = 0,
    val pending: Int = 0,
    val matching: Int = 0,
    val needsReview: Int = 0,
    val downloading: Int = 0,
    val tagging: Int = 0,
    val publishing: Int = 0,
    val published: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val cancelled: Int = 0,
) {
    val unfinishedRunnable: Int
        get() = pending + matching + downloading + tagging + publishing
}

@Serializable
data class JobTrackDto(
    val id: String,
    val index: Int,
    val selected: Boolean,
    val metadata: TrackMetadataDto,
    val plannedPath: String,
    val duplicate: DuplicateStatus = DuplicateStatus.None,
    val state: TrackState = TrackState.Pending,
    val match: MatchDto? = null,
    val candidates: List<CandidateDto> = emptyList(),
    val warnings: List<String> = emptyList(),
)

@Serializable
data class JobDto(
    val id: String,
    val state: JobState,
    val source: SourceSummary,
    val template: String,
    val quality: AudioQuality,
    val forceRedownload: Boolean = false,
    val counts: TrackCounts,
    val plex: PlexJobStatus,
    val plexReport: PlexReport? = null,
    val plexPlaylist: PlexPlaylistTarget? = null,
    val createdAt: String,
    val updatedAt: String,
    val tracks: List<JobTrackDto> = emptyList(),
)

@Serializable
data class JobSummaryDto(
    val id: String,
    val state: JobState,
    val source: SourceSummary,
    val quality: AudioQuality,
    val counts: TrackCounts,
    val plex: PlexJobStatus,
    val createdAt: String,
    val updatedAt: String,
)

fun JobDto.toSummary(): JobSummaryDto = JobSummaryDto(
    id = id,
    state = state,
    source = source,
    quality = quality,
    counts = counts,
    plex = plex,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

@Serializable
sealed interface PlexJobStatus {
    @Serializable
    @SerialName("not_configured")
    data object NotConfigured : PlexJobStatus

    @Serializable
    @SerialName("pending")
    data object Pending : PlexJobStatus

    @Serializable
    @SerialName("running")
    data object Running : PlexJobStatus

    @Serializable
    @SerialName("done")
    data object Done : PlexJobStatus

    @Serializable
    @SerialName("failed")
    data class Failed(val message: String) : PlexJobStatus
}

@Serializable
data class PlexPlaylistDto(
    val ratingKey: String,
    val title: String,
    val trackCount: Int? = null,
)

@Serializable
data class PlexPlaylistTarget(
    val ratingKey: String,
    val title: String,
)

@Serializable
data class PlexReport(
    val refreshedFolders: List<String> = emptyList(),
    val matched: Int = 0,
    val unmatched: List<String> = emptyList(),
    val playlistTitle: String? = null,
    val playlistCreated: Boolean = false,
    val message: String? = null,
    val playlistUpdated: Boolean = false,
)

@Serializable
data class ResolveRequest(
    val source: SourceInput,
    val template: String? = null,
)

@Serializable
data class CreateJobRequest(
    val source: SourceInput,
    val autoStart: Boolean = true,
    val template: String? = null,
    val quality: AudioQuality? = null,
    val forceRedownload: Boolean = false,
    val plexPlaylist: PlexPlaylistTarget? = null,
)

@Serializable
data class StartJobRequest(
    val selectedTrackIds: List<String>,
    val template: String,
    val quality: AudioQuality,
    val forceRedownload: Boolean = false,
    val plexPlaylist: PlexPlaylistTarget? = null,
)

@Serializable
sealed interface ReviewChoice {
    @Serializable
    @SerialName("candidate")
    data class Candidate(val videoId: String) : ReviewChoice

    @Serializable
    @SerialName("url")
    data class Url(val url: String) : ReviewChoice

    @Serializable
    @SerialName("skip")
    data object Skip : ReviewChoice
}

@Serializable
data class BulkDeleteJobsRequest(
    val ids: List<String> = emptyList(),
    val states: List<JobState> = emptyList(),
)

@Serializable
data class BulkDeleteJobsResponse(
    val deletedIds: List<String> = emptyList(),
)
