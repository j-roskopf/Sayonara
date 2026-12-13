package com.sayonara.app.backend.jobs

import com.sayonara.app.api.JobState
import com.sayonara.app.api.TrackState
import com.sayonara.app.backend.publish.StagingArea

/** Restart recovery from SPEC §7.10 R8. */
object JobRecovery {
    suspend fun recover(store: JobStore, staging: StagingArea) {
        store.listNonDraft().forEach { job ->
            val rawTracks = store.listRawTracks(job.id)
            var resetAny = false
            rawTracks.forEach { stored ->
                val state = stored.dto.state
                if (state.isInFlight()) {
                    staging.clearTrack(job.id, stored.dto.id)
                    store.updateTrack(job.id, stored.copy(dto = stored.dto.copy(state = TrackState.Pending)))
                    resetAny = true
                }
            }
            when (job.state) {
                JobState.Running, JobState.Queued -> {
                    store.setState(job.id, JobState.Queued)
                }
                JobState.Completed -> {
                    // Older builds could mark a job Completed while tracks remained Pending/in-flight.
                    val hasUnfinished = resetAny || rawTracks.any { it.dto.state === TrackState.Pending }
                    if (hasUnfinished) {
                        store.setState(job.id, JobState.CompletedWithIssues)
                    }
                }
                else -> Unit
            }
        }
        // Every staging folder belongs to work that was interrupted; the pending tracks restart cleanly.
        staging.cleanupOrphans(emptySet())
    }

    private fun TrackState.isInFlight(): Boolean =
        this === TrackState.Matching ||
            this is TrackState.Downloading ||
            this === TrackState.Tagging ||
            this === TrackState.Publishing
}
