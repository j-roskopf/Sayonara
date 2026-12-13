package com.sayonara.app.backend.jobs

import com.sayonara.app.api.JobState
import com.sayonara.app.api.TrackState
import com.sayonara.app.backend.publish.StagingArea

/** Restart recovery from SPEC §7.10 R8. */
object JobRecovery {
    suspend fun recover(store: JobStore, staging: StagingArea) {
        store.resumable().forEach { job ->
            val tracks = store.listRawTracks(job.id).map { stored ->
                val state = stored.dto.state
                if (state is TrackState.Downloading || state === TrackState.Tagging || state === TrackState.Publishing) {
                    staging.clearTrack(job.id, stored.dto.id)
                    stored.copy(dto = stored.dto.copy(state = TrackState.Pending))
                } else {
                    stored
                }
            }
            tracks.forEach { store.updateTrack(job.id, it) }
            val recoveredState = if (job.state == JobState.AwaitingReview) {
                JobState.AwaitingReview
            } else {
                JobState.Queued
            }
            store.setState(job.id, recoveredState)
        }
        // Every staging folder belongs to work that was interrupted; the pending tracks restart cleanly.
        staging.cleanupOrphans(emptySet())
    }
}
