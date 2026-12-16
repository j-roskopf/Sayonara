package com.sayonara.app.data.server

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.ServerEvent
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackCounts
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.TrackState
import com.sayonara.app.api.toSummary
import kotlin.test.Test
import kotlin.test.assertEquals

class JobEventReducerTest {
    private fun track(id: String, state: TrackState) = JobTrackDto(
        id = id,
        index = 0,
        selected = true,
        metadata = TrackMetadataDto(title = id, artists = "A"),
        plannedPath = "$id.mp3",
        duplicate = DuplicateStatus.None,
        state = state,
    )

    private fun job(tracks: List<JobTrackDto>, state: JobState = JobState.Draft) = JobDto(
        id = "job-1",
        state = state,
        source = SourceSummary(SourceKind.SpotifyAlbum, "Album", null, "input"),
        template = "{title}",
        quality = AudioQuality.V0,
        counts = TrackCounts(total = tracks.size),
        plex = PlexJobStatus.NotConfigured,
        createdAt = "2026-12-12T00:00:00Z",
        updatedAt = "2026-12-12T00:00:00Z",
        tracks = tracks,
    )

    @Test
    fun `applying an event sequence gives the expected repository state`() {
        val initialJob = job(listOf(track("t1", TrackState.Pending), track("t2", TrackState.Pending)))
        var state = JobEventState(
            jobs = listOf(initialJob.toSummary()),
            details = mapOf(initialJob.id to initialJob),
            lastUpdated = initialJob.updatedAt,
        )

        state = reduceJobEvent(state, ServerEvent.JobCreated(1, initialJob.toSummary()))
        state = reduceJobEvent(state, ServerEvent.TrackUpdated(2, "job-1", track("t1", TrackState.Published("t1.mp3"))))
        state = reduceJobEvent(
            state,
            ServerEvent.TrackProgress(3, "job-1", "t2", bytes = 10, totalBytes = 100),
        )
        state = reduceJobEvent(
            state,
            ServerEvent.JobUpdated(
                4,
                initialJob.copy(
                    state = JobState.Running,
                    counts = TrackCounts(total = 2, published = 1, downloading = 1),
                    updatedAt = "2026-12-12T00:01:00Z",
                ).toSummary(),
            ),
        )

        assertEquals(1, state.jobs.size)
        assertEquals(JobState.Running, state.jobs.first().state)
        assertEquals(1, state.jobs.first().counts.published)
        val detail = state.details.getValue("job-1")
        assertEquals(JobState.Running, detail.state)
        assertEquals(1, detail.counts.published)
        assertEquals(1, detail.counts.downloading)
        assertEquals(
            TrackState.Downloading(10, 100),
            detail.tracks.first { it.id == "t2" }.state,
        )
        assertEquals("2026-12-12T00:01:00Z", state.lastUpdated)
    }

    @Test
    fun `a job created event is prepended to the list`() {
        val job = job(emptyList())
        val state = reduceJobEvent(
            JobEventState(emptyList(), emptyMap(), null),
            ServerEvent.JobCreated(1, job.toSummary()),
        )
        assertEquals(listOf("job-1"), state.jobs.map { it.id })
    }

    @Test
    fun `a job deleted event removes the job from both list and details`() {
        val initialJob = job(emptyList(), state = JobState.Cancelled)
        val state = reduceJobEvent(
            JobEventState(
                jobs = listOf(initialJob.toSummary()),
                details = mapOf(initialJob.id to initialJob),
                lastUpdated = initialJob.updatedAt,
            ),
            ServerEvent.JobDeleted(5, initialJob.id),
        )
        assertEquals(emptyList(), state.jobs)
        assertEquals(emptyMap(), state.details)
    }

    @Test
    fun `track updates also refresh summary counts on the jobs list`() {
        val initialJob = job(
            listOf(track("t1", TrackState.Pending), track("t2", TrackState.Pending)),
            state = JobState.Running,
        )
        val state = reduceJobEvent(
            JobEventState(
                jobs = listOf(initialJob.toSummary()),
                details = mapOf(initialJob.id to initialJob),
                lastUpdated = initialJob.updatedAt,
            ),
            ServerEvent.TrackUpdated(2, "job-1", track("t1", TrackState.Published("t1.mp3"))),
        )
        assertEquals(1, state.jobs.first().counts.published)
        assertEquals(1, state.jobs.first().counts.pending)
        assertEquals(1, state.details.getValue("job-1").counts.published)
    }
}
