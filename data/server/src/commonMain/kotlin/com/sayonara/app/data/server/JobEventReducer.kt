package com.sayonara.app.data.server

import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.ServerEvent
import com.sayonara.app.api.TrackState
import com.sayonara.app.api.toSummary
import com.sayonara.app.domain.toTrackCounts

data class JobEventState(
    val jobs: List<JobSummaryDto>,
    val details: Map<String, JobDto>,
    val lastUpdated: String?,
)

/** Pure event application so the same rules power the repository and its tests. */
fun reduceJobEvent(state: JobEventState, event: ServerEvent): JobEventState = when (event) {
    is ServerEvent.JobCreated -> upsert(state, event.job)
    is ServerEvent.JobUpdated -> mergeSummary(state, event.job)
    is ServerEvent.JobDeleted -> state.copy(
        jobs = state.jobs.filterNot { it.id == event.jobId },
        details = state.details - event.jobId,
    )
    is ServerEvent.TrackUpdated -> {
        val details = state.details.toMutableMap()
        val job = details[event.jobId]
        var jobs = state.jobs
        if (job != null) {
            val tracks = job.tracks.map { track -> if (track.id == event.track.id) event.track else track }
            val updatedCounts = tracks.toTrackCounts()
            details[event.jobId] = job.copy(tracks = tracks, counts = updatedCounts)
            val summaryIndex = jobs.indexOfFirst { it.id == event.jobId }
            if (summaryIndex >= 0) {
                jobs = jobs.toMutableList().apply {
                    set(summaryIndex, get(summaryIndex).copy(counts = updatedCounts))
                }
            }
        }
        state.copy(jobs = jobs, details = details)
    }
    is ServerEvent.TrackProgress -> {
        val details = state.details.toMutableMap()
        val job = details[event.jobId]
        if (job != null) {
            val tracks = job.tracks.map { track ->
                if (track.id == event.trackId) {
                    track.copy(state = TrackState.Downloading(event.bytes, event.totalBytes))
                } else {
                    track
                }
            }
            details[event.jobId] = job.copy(tracks = tracks, counts = tracks.toTrackCounts())
        }
        state.copy(details = details)
    }
    else -> state
}

private fun upsert(state: JobEventState, summary: JobSummaryDto): JobEventState {
    val jobs = state.jobs.toMutableList()
    val index = jobs.indexOfFirst { it.id == summary.id }
    if (index >= 0) jobs[index] = summary else jobs.add(0, summary)
    return state.copy(
        jobs = jobs,
        lastUpdated = maxOf(state.lastUpdated ?: summary.updatedAt, summary.updatedAt),
    )
}

private fun mergeSummary(state: JobEventState, summary: JobSummaryDto): JobEventState {
    val withSummary = upsert(state, summary)
    val details = withSummary.details.toMutableMap()
    val job = details[summary.id]
    if (job != null) {
        details[summary.id] = job.copy(
            state = summary.state,
            counts = summary.counts,
            plex = summary.plex,
            updatedAt = summary.updatedAt,
        )
    }
    return withSummary.copy(details = details)
}
