package com.sayonara.app.feature.jobs

import com.sayonara.app.api.ApiError
import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackCounts
import com.sayonara.app.data.server.SayonaraApiException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class JobsCleanupAndStatusTest {
    private fun summary(
        id: String,
        state: JobState,
        counts: TrackCounts = TrackCounts(total = 8, published = 8),
    ) = JobSummaryDto(
        id = id,
        state = state,
        source = SourceSummary(SourceKind.YouTubeMusicPlaylist, "Job $id", null, "input"),
        quality = AudioQuality.V0,
        counts = counts,
        plex = PlexJobStatus.NotConfigured,
        createdAt = "2026-12-13T10:00:00Z",
        updatedAt = "2026-12-13T10:05:00Z",
    )

    @Test
    fun `completed job with pending tracks displays as completed with issues and is resumable`() {
        val stuck = summary(
            id = "stuck",
            state = JobState.Completed,
            counts = TrackCounts(total = 8, published = 3, pending = 5),
        )
        assertEquals(JobState.CompletedWithIssues, stuck.displayState)
        assertTrue(stuck.hasStuckPending)
        assertEquals(JobCleanupBucket.FailedOrIncomplete, stuck.cleanupBucket())
    }

    @Test
    fun `draft and running jobs are not flagged as stuck pending`() {
        val draft = summary("draft", JobState.Draft, TrackCounts(total = 8, pending = 8))
        val running = summary("running", JobState.Running, TrackCounts(total = 8, published = 3, pending = 5))
        val queued = summary("queued", JobState.Queued, TrackCounts(total = 8, pending = 8))

        assertFalse(draft.hasStuckPending)
        assertFalse(running.hasStuckPending)
        assertFalse(queued.hasStuckPending)
        assertTrue(draft.canDelete)
        assertFalse(running.canDelete)
        assertFalse(queued.canDelete)
    }

    @Test
    fun `cleanup buckets separate completed, cancelled, drafts, and incomplete jobs`() {
        val completed = summary("ok", JobState.Completed, TrackCounts(total = 4, published = 4))
        val stuck = summary("stuck", JobState.Completed, TrackCounts(total = 8, published = 3, pending = 5))
        val cancelled = summary("cancelled", JobState.Cancelled, TrackCounts(total = 4, cancelled = 4))
        val draft = summary("draft", JobState.Draft, TrackCounts(total = 4, pending = 4))
        val failed = summary("failed", JobState.Failed, TrackCounts(total = 4, failed = 4))
        val running = summary("running", JobState.Running, TrackCounts(total = 4, downloading = 1, pending = 3))

        val all = listOf(completed, stuck, cancelled, draft, failed, running)
        val defaultBuckets = JobCleanupBucket.entries.filter { it.defaultSelected }.toSet()

        assertEquals(
            listOf("ok", "cancelled", "draft"),
            all.jobsForCleanup(defaultBuckets).map { it.id },
        )
        assertEquals(
            listOf("stuck", "failed"),
            all.jobsForCleanup(setOf(JobCleanupBucket.FailedOrIncomplete)).map { it.id },
        )
    }

    @Test
    fun `resume 404 explains that the server needs an update`() {
        val message = resumeErrorMessage(
            SayonaraApiException(ApiError("not_found", "No such endpoint."), status = 404),
        )
        assertTrue(message.text.contains("server needs to be updated"))
        assertTrue(message.hint?.contains("restart the Sayonara server") == true)
    }
}
