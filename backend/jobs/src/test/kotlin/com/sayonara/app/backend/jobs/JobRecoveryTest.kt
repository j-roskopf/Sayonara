package com.sayonara.app.backend.jobs

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackCounts
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.TrackState
import com.sayonara.app.backend.BackendConfig
import com.sayonara.app.backend.DatabaseFactory
import com.sayonara.app.backend.SayonaraDb
import com.sayonara.app.backend.publish.StagingArea
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class JobRecoveryTest {
    @Test
    fun `running jobs resume, in-flight tracks restart and staging is cleared`() = runTest {
        val config = BackendConfig(
            libraryDir = Files.createTempDirectory("lib"),
            stagingDir = Files.createTempDirectory("stage"),
            configDir = Files.createTempDirectory("cfg"),
            testMode = true,
        )
        val db = SayonaraDb(DatabaseFactory(config).openInMemory())
        val store = JobStore(db)
        val staging = StagingArea(config.stagingDir)

        val running = JobTrackDto(
            id = "t1",
            index = 0,
            selected = true,
            metadata = TrackMetadataDto(title = "T", artists = "A"),
            plannedPath = "A/T.mp3",
            duplicate = DuplicateStatus.None,
            state = TrackState.Downloading(100, 200),
        )
        val review = JobTrackDto(
            id = "t2",
            index = 1,
            selected = true,
            metadata = TrackMetadataDto(title = "U", artists = "A"),
            plannedPath = "A/U.mp3",
            duplicate = DuplicateStatus.None,
            state = TrackState.NeedsReview(com.sayonara.app.api.ReviewReason.BelowThreshold),
        )
        val job = JobDto(
            id = "job-1",
            state = JobState.Running,
            source = SourceSummary(SourceKind.SpotifyAlbum, "Album", null, "x"),
            template = "{title}",
            quality = AudioQuality.V0,
            counts = TrackCounts(total = 2),
            plex = PlexJobStatus.NotConfigured,
            createdAt = "2026-12-12T00:00:00Z",
            updatedAt = "2026-12-12T00:00:00Z",
            tracks = listOf(running, review),
        )
        store.insert(job, listOf(StoredTrack(running, 1), StoredTrack(review, 0)))
        val trackDir = staging.trackDir(job.id, "t1")
        Files.writeString(trackDir.resolve("partial.mp3"), "partial")
        assertTrue(Files.isDirectory(staging.jobDir(job.id)))

        JobRecovery.recover(store, staging)

        val recovered = store.get(job.id)!!
        assertEquals(JobState.Queued, recovered.state)
        assertEquals(TrackState.Pending, recovered.tracks.first { it.id == "t1" }.state)
        assertTrue(recovered.tracks.first { it.id == "t2" }.state is TrackState.NeedsReview)
        assertFalse(Files.exists(staging.jobDir(job.id)))
    }

    @Test
    fun `completed job with leftover pending or matching tracks is repaired to completed with issues`() = runTest {
        val config = BackendConfig(
            libraryDir = Files.createTempDirectory("lib"),
            stagingDir = Files.createTempDirectory("stage"),
            configDir = Files.createTempDirectory("cfg"),
            testMode = true,
        )
        val db = SayonaraDb(DatabaseFactory(config).openInMemory())
        val store = JobStore(db)
        val staging = StagingArea(config.stagingDir)

        val published = JobTrackDto(
            id = "t1",
            index = 0,
            selected = true,
            metadata = TrackMetadataDto(title = "Done", artists = "A"),
            plannedPath = "A/Done.mp3",
            duplicate = DuplicateStatus.None,
            state = TrackState.Published("A/Done.mp3"),
        )
        val pending = JobTrackDto(
            id = "t2",
            index = 1,
            selected = true,
            metadata = TrackMetadataDto(title = "Pending", artists = "A"),
            plannedPath = "A/Pending.mp3",
            duplicate = DuplicateStatus.None,
            state = TrackState.Pending,
        )
        val matching = JobTrackDto(
            id = "t3",
            index = 2,
            selected = true,
            metadata = TrackMetadataDto(title = "Matching", artists = "A"),
            plannedPath = "A/Matching.mp3",
            duplicate = DuplicateStatus.None,
            state = TrackState.Matching,
        )
        val job = JobDto(
            id = "job-stuck",
            state = JobState.Completed,
            source = SourceSummary(SourceKind.YouTubeMusicPlaylist, "Album", null, "x"),
            template = "{title}",
            quality = AudioQuality.V0,
            counts = TrackCounts(total = 3, published = 1, pending = 1, matching = 1),
            plex = PlexJobStatus.NotConfigured,
            createdAt = "2026-12-12T00:00:00Z",
            updatedAt = "2026-12-12T00:00:00Z",
            tracks = listOf(published, pending, matching),
        )
        store.insert(job, listOf(StoredTrack(published, 0), StoredTrack(pending, 0), StoredTrack(matching, 0)))

        JobRecovery.recover(store, staging)

        val recovered = store.get(job.id)!!
        assertEquals(JobState.CompletedWithIssues, recovered.state)
        assertEquals(TrackState.Published("A/Done.mp3"), recovered.tracks.first { it.id == "t1" }.state)
        assertEquals(TrackState.Pending, recovered.tracks.first { it.id == "t2" }.state)
        assertEquals(TrackState.Pending, recovered.tracks.first { it.id == "t3" }.state)
    }
}
