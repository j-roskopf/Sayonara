package com.sayonara.app.data.server

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.ReviewReason
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackCounts
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.TrackState
import com.sayonara.app.platform.BackgroundJobAlertKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackgroundJobTrackerTest {
    private fun summary(
        id: String,
        title: String,
        state: JobState,
        counts: TrackCounts = TrackCounts(total = 10),
    ) = JobSummaryDto(
        id = id,
        state = state,
        source = SourceSummary(SourceKind.SpotifyPlaylist, title, title, "https://open.spotify.com/playlist/$id"),
        quality = AudioQuality.V0,
        counts = counts,
        plex = PlexJobStatus.NotConfigured,
        createdAt = "2026-12-16T00:00:00Z",
        updatedAt = "2026-12-16T00:01:00Z",
    )

    private fun detail(
        id: String,
        title: String,
        state: JobState,
        tracks: List<JobTrackDto>,
    ) = JobDto(
        id = id,
        state = state,
        source = SourceSummary(SourceKind.SpotifyPlaylist, title, title, "https://open.spotify.com/playlist/$id"),
        template = "{artist}/{album}/{title}",
        quality = AudioQuality.V0,
        counts = TrackCounts(total = tracks.size),
        plex = PlexJobStatus.NotConfigured,
        createdAt = "2026-12-16T00:00:00Z",
        updatedAt = "2026-12-16T00:01:00Z",
        tracks = tracks,
    )

    private fun track(id: String, title: String, state: TrackState) = JobTrackDto(
        id = id,
        index = 0,
        selected = true,
        metadata = TrackMetadataDto(title = title, artists = "Artist"),
        plannedPath = "Artist/$title.mp3",
        duplicate = DuplicateStatus.None,
        state = state,
    )

    @Test
    fun `initial load does not alert for historical terminal or review jobs`() {
        val tracker = BackgroundJobTracker()
        val snapshot = tracker.update(
            jobs = listOf(
                summary("old-1", "Old Done", JobState.Completed, TrackCounts(total = 5, published = 5)),
                summary("old-2", "Old Failed", JobState.Failed, TrackCounts(total = 5, failed = 5)),
                summary("old-3", "Old Review", JobState.AwaitingReview, TrackCounts(total = 5, needsReview = 2)),
            ),
            details = emptyMap(),
            submission = JobSubmissionActivity.Idle,
            resolveProgress = null,
            submittedJobIds = emptySet(),
            initialListLoaded = true,
        )

        assertTrue(snapshot.alerts.isEmpty())
        assertNull(snapshot.progress)
    }

    @Test
    fun `active job progress includes track title and transitions emit alerts once`() {
        val tracker = BackgroundJobTracker()
        val running = summary(
            id = "job-1",
            title = "Road Trip",
            state = JobState.Running,
            counts = TrackCounts(total = 20, published = 4, downloading = 1, pending = 15),
        )
        val runningDetail = detail(
            id = "job-1",
            title = "Road Trip",
            state = JobState.Running,
            tracks = listOf(track("t5", "Midnight City", TrackState.Downloading(512, 1024))),
        )

        val activeSnapshot = tracker.update(
            jobs = listOf(running),
            details = mapOf("job-1" to runningDetail),
            submission = JobSubmissionActivity.Idle,
            resolveProgress = null,
            submittedJobIds = emptySet(),
            initialListLoaded = true,
        )

        val progress = assertNotNull(activeSnapshot.progress)
        assertEquals("Road Trip", progress.title)
        assertEquals("4/20 · Downloading Midnight City", progress.detail)
        assertEquals(4, progress.completed)
        assertEquals(20, progress.total)
        assertFalse(progress.indeterminate)
        assertTrue(progress.canCancelPrimaryJob)
        assertEquals("job-1", progress.primaryJobId)
        assertTrue(activeSnapshot.alerts.isEmpty())

        val done = running.copy(
            state = JobState.Completed,
            counts = TrackCounts(total = 20, published = 18, skipped = 2),
        )
        val doneSnapshot = tracker.update(
            jobs = listOf(done),
            details = emptyMap(),
            submission = JobSubmissionActivity.Idle,
            resolveProgress = null,
            submittedJobIds = emptySet(),
            initialListLoaded = true,
        )

        assertNull(doneSnapshot.progress)
        assertEquals(1, doneSnapshot.alerts.size)
        assertEquals(BackgroundJobAlertKind.Completed, doneSnapshot.alerts.first().kind)
        assertEquals("Download complete", doneSnapshot.alerts.first().title)
        assertEquals("Road Trip — 18 published, 2 skipped", doneSnapshot.alerts.first().body)

        // Subsequent snapshots in the same state must not re-alert.
        val repeatSnapshot = tracker.update(
            jobs = listOf(done),
            details = emptyMap(),
            submission = JobSubmissionActivity.Idle,
            resolveProgress = null,
            submittedJobIds = emptySet(),
            initialListLoaded = true,
        )
        assertTrue(repeatSnapshot.alerts.isEmpty())
    }

    @Test
    fun `needs review and failed transitions emit alerts while cancel stays silent`() {
        val tracker = BackgroundJobTracker()
        val jobA = summary("a", "Playlist A", JobState.Running, TrackCounts(total = 10, published = 7, pending = 3))
        val jobB = summary("b", "Playlist B", JobState.Queued, TrackCounts(total = 4, pending = 4))
        val jobC = summary("c", "Playlist C", JobState.Running, TrackCounts(total = 2, pending = 2))

        val initial = tracker.update(
            jobs = listOf(jobA, jobB, jobC),
            details = emptyMap(),
            submission = JobSubmissionActivity.Idle,
            resolveProgress = null,
            submittedJobIds = emptySet(),
            initialListLoaded = true,
        )
        assertEquals("Playlist A (+2 more)", initial.progress?.title)

        val updated = tracker.update(
            jobs = listOf(
                jobA.copy(state = JobState.AwaitingReview, counts = TrackCounts(total = 10, published = 8, needsReview = 2)),
                jobB.copy(state = JobState.Failed, counts = TrackCounts(total = 4, failed = 4)),
                jobC.copy(state = JobState.Cancelled, counts = TrackCounts(total = 2, cancelled = 2)),
            ),
            details = emptyMap(),
            submission = JobSubmissionActivity.Idle,
            resolveProgress = null,
            submittedJobIds = emptySet(),
            initialListLoaded = true,
        )

        assertNull(updated.progress)
        assertEquals(2, updated.alerts.size)
        assertEquals(BackgroundJobAlertKind.NeedsReview, updated.alerts[0].kind)
        assertTrue(updated.alerts[0].body.contains("2 tracks waiting for review"))
        assertEquals(BackgroundJobAlertKind.Failed, updated.alerts[1].kind)
    }

    @Test
    fun `in-flight resolve shows indeterminate progress before server job exists`() {
        val tracker = BackgroundJobTracker()
        val snapshot = tracker.update(
            jobs = emptyList(),
            details = emptyMap(),
            submission = JobSubmissionActivity.Resolving(label = "Starting Spotify playlist…", autoStart = true),
            resolveProgress = "Resolved 42 tracks…",
            submittedJobIds = emptySet(),
            initialListLoaded = true,
        )

        val progress = assertNotNull(snapshot.progress)
        assertEquals("Starting Spotify playlist…", progress.title)
        assertEquals("Resolved 42 tracks…", progress.detail)
        assertTrue(progress.indeterminate)
        assertFalse(progress.canCancelPrimaryJob)
    }

    @Test
    fun `fast submitted job still alerts even if already completed when first observed`() {
        val tracker = BackgroundJobTracker()
        val fast = summary("fast-1", "Single Track", JobState.Completed, TrackCounts(total = 1, published = 1))

        val snapshot = tracker.update(
            jobs = listOf(fast),
            details = emptyMap(),
            submission = JobSubmissionActivity.Idle,
            resolveProgress = null,
            submittedJobIds = setOf("fast-1"),
            initialListLoaded = true,
        )

        assertEquals(1, snapshot.alerts.size)
        assertEquals(BackgroundJobAlertKind.Completed, snapshot.alerts.first().kind)
        assertEquals(setOf("fast-1"), snapshot.handledSubmittedJobIds)
    }

    @Test
    fun `completed job with unfinished runnable tracks alerts as completed with issues`() {
        val tracker = BackgroundJobTracker()
        val running = summary("j1", "Album", JobState.Running, TrackCounts(total = 10, published = 6, pending = 4))
        tracker.update(listOf(running), emptyMap(), JobSubmissionActivity.Idle, null, emptySet(), true)

        val stuck = running.copy(state = JobState.Completed, counts = TrackCounts(total = 10, published = 6, pending = 4))
        val snapshot = tracker.update(listOf(stuck), emptyMap(), JobSubmissionActivity.Idle, null, emptySet(), true)

        assertEquals(1, snapshot.alerts.size)
        assertEquals(BackgroundJobAlertKind.CompletedWithIssues, snapshot.alerts.first().kind)
        assertTrue(snapshot.alerts.first().body.contains("4 pending"))
    }
}
