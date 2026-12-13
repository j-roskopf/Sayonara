package com.sayonara.app.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Every event emitted by the server, both over SSE and through the in-process event bus.
 * `seq` is monotonic; clients resume with the last seq they saw.
 */
@Serializable
sealed interface ServerEvent {
    val seq: Long

    @Serializable
    @SerialName("jobCreated")
    data class JobCreated(
        override val seq: Long,
        val job: JobSummaryDto,
    ) : ServerEvent

    @Serializable
    @SerialName("jobUpdated")
    data class JobUpdated(
        override val seq: Long,
        val job: JobSummaryDto,
    ) : ServerEvent

    @Serializable
    @SerialName("jobDeleted")
    data class JobDeleted(
        override val seq: Long,
        val jobId: String,
    ) : ServerEvent

    @Serializable
    @SerialName("trackUpdated")
    data class TrackUpdated(
        override val seq: Long,
        val jobId: String,
        val track: JobTrackDto,
    ) : ServerEvent

    @Serializable
    @SerialName("trackProgress")
    data class TrackProgress(
        override val seq: Long,
        val jobId: String,
        val trackId: String,
        val bytes: Long,
        val totalBytes: Long? = null,
    ) : ServerEvent

    @Serializable
    @SerialName("resolveProgress")
    data class ResolveProgress(
        override val seq: Long,
        val requestId: String,
        val resolvedCount: Int,
        val message: String? = null,
    ) : ServerEvent

    @Serializable
    @SerialName("ytDlpStatus")
    data class YtDlpStatusChanged(
        override val seq: Long,
        val status: YtDlpStatus,
    ) : ServerEvent

    @Serializable
    @SerialName("settingsChanged")
    data class SettingsChanged(
        override val seq: Long,
        val version: Int,
    ) : ServerEvent

    @Serializable
    @SerialName("heartbeat")
    data class Heartbeat(
        override val seq: Long = 0,
    ) : ServerEvent
}

/** The SSE `event:` name for an event, matching its serial discriminator. */
val ServerEvent.eventType: String
    get() = when (this) {
        is ServerEvent.JobCreated -> "jobCreated"
        is ServerEvent.JobUpdated -> "jobUpdated"
        is ServerEvent.JobDeleted -> "jobDeleted"
        is ServerEvent.TrackUpdated -> "trackUpdated"
        is ServerEvent.TrackProgress -> "trackProgress"
        is ServerEvent.ResolveProgress -> "resolveProgress"
        is ServerEvent.YtDlpStatusChanged -> "ytDlpStatus"
        is ServerEvent.SettingsChanged -> "settingsChanged"
        is ServerEvent.Heartbeat -> "heartbeat"
    }
