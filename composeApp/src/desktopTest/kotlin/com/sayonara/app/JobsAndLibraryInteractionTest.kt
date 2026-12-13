package com.sayonara.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.PublishedTrackDto
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackCounts
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.TrackState
import com.sayonara.app.domain.ThemePreference
import com.sayonara.app.domain.toTrackCounts
import com.sayonara.app.feature.jobs.JobDetailActions
import com.sayonara.app.feature.jobs.JobDetailScreen
import com.sayonara.app.feature.jobs.JobDetailUiState
import com.sayonara.app.feature.jobs.JobsListActions
import com.sayonara.app.feature.jobs.JobsListScreen
import com.sayonara.app.feature.jobs.JobsListUiState
import com.sayonara.app.feature.library.DownloadedActions
import com.sayonara.app.feature.library.DownloadedScreen
import com.sayonara.app.feature.library.LibraryUiState
import com.sayonara.app.ui.SayonaraTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JobsAndLibraryInteractionTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun compactDownloadedScreenUsesOverflowMenuAndTriggersActions() = runDesktopComposeUiTest(width = 430, height = 900) {
        val redownloaded = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        val openedJobs = mutableListOf<String>()
        val track = PublishedTrackDto(
            id = "p1",
            relativePath = "Zach Bryan/Young Manhood and Other Donatable Organs/01 - Plainsman.mp3",
            title = "Plainsman",
            artists = "Zach Bryan",
            album = "Young Manhood and Other Donatable Organs",
            jobId = "job-1",
            template = "{artist}/{album}/{track:02} - {title}",
            quality = AudioQuality.V0,
            sizeBytes = 7_500_000,
            publishedAt = "2026-12-13T15:30:00Z",
        )
        setContent {
            SayonaraTheme(ThemePreference.Dark) {
                DownloadedScreen(
                    state = LibraryUiState(tracks = listOf(track), loading = false),
                    actions = DownloadedActions(
                        onQueryChange = {},
                        onSearch = {},
                        onRedownload = { redownloaded += it },
                        onDelete = { deleted += it },
                        onOpenJob = { openedJobs += it },
                    ),
                )
            }
        }

        // Inline buttons are replaced by a compact overflow menu on mobile widths.
        onNodeWithText("Re-download").assertDoesNotExist()
        onNodeWithContentDescription("Actions for Plainsman").performClick()
        onNodeWithText("Source job").performClick()
        assertEquals(listOf("job-1"), openedJobs)

        onNodeWithContentDescription("Actions for Plainsman").performClick()
        onNodeWithText("Re-download").performClick()
        assertEquals(listOf("p1"), redownloaded)

        onNodeWithContentDescription("Actions for Plainsman").performClick()
        onNodeWithText("Delete").performClick()
        onNodeWithText("Delete from library?").assertExists()
        onAllNodesWithText("Delete", useUnmergedTree = true).onLast().performClick()
        assertEquals(listOf("p1"), deleted)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun jobsListSupportsClearOldJobsAndResumingStuckJob() = runDesktopComposeUiTest(width = 430, height = 900) {
        val bulkDeleted = mutableListOf<List<String>>()
        val resumed = mutableListOf<String>()
        val jobs = listOf(
            JobSummaryDto(
                id = "stuck",
                state = JobState.Completed,
                source = SourceSummary(SourceKind.YouTubeMusicPlaylist, "Stuck Album", null, "input"),
                quality = AudioQuality.V0,
                counts = TrackCounts(total = 8, published = 3, pending = 5),
                plex = PlexJobStatus.NotConfigured,
                createdAt = "2026-12-13T15:00:00Z",
                updatedAt = "2026-12-13T15:05:00Z",
            ),
            JobSummaryDto(
                id = "draft",
                state = JobState.Draft,
                source = SourceSummary(SourceKind.SpotifyAlbum, "Draft Album", null, "input"),
                quality = AudioQuality.V0,
                counts = TrackCounts(total = 5, pending = 5),
                plex = PlexJobStatus.NotConfigured,
                createdAt = "2026-12-13T14:00:00Z",
                updatedAt = "2026-12-13T14:00:00Z",
            ),
            JobSummaryDto(
                id = "cancelled",
                state = JobState.Cancelled,
                source = SourceSummary(SourceKind.SpotifyAlbum, "Cancelled Album", null, "input"),
                quality = AudioQuality.V0,
                counts = TrackCounts(total = 5, cancelled = 5),
                plex = PlexJobStatus.NotConfigured,
                createdAt = "2026-12-12T14:00:00Z",
                updatedAt = "2026-12-12T14:05:00Z",
            ),
            JobSummaryDto(
                id = "done",
                state = JobState.Completed,
                source = SourceSummary(SourceKind.SpotifyAlbum, "Done Album", null, "input"),
                quality = AudioQuality.V0,
                counts = TrackCounts(total = 5, published = 5),
                plex = PlexJobStatus.NotConfigured,
                createdAt = "2026-12-11T14:00:00Z",
                updatedAt = "2026-12-11T14:05:00Z",
            ),
        )
        setContent {
            SayonaraTheme(ThemePreference.Dark) {
                JobsListScreen(
                    state = JobsListUiState(jobs = jobs),
                    actions = JobsListActions(
                        onOpen = {},
                        onFilter = {},
                        onRefresh = {},
                        onCancel = {},
                        onRetryFailed = {},
                        onDelete = {},
                        onResume = { resumed += it },
                        onDeleteMany = { bulkDeleted += it },
                    ),
                )
            }
        }

        // Stuck job renders as Completed with issues and exposes Resume in its menu.
        onNodeWithText("Completed with issues").assertExists()
        onNodeWithContentDescription("Actions for Stuck Album").performClick()
        onNodeWithText("Resume (5)").performClick()
        assertEquals(listOf("stuck"), resumed)

        // Clear… selects Completed, Cancelled, and Drafts by default (3 jobs), keeping Stuck Album.
        onNodeWithText("Clear…").performClick()
        onNodeWithText("Clear old jobs").assertExists()
        onNodeWithText("Delete 3 jobs").performClick()
        assertEquals(listOf(listOf("draft", "cancelled", "done")), bulkDeleted)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun jobDetailShowsResumeAndDeleteForStuckPendingJob() = runDesktopComposeUiTest(width = 430, height = 900) {
        var resumed = false
        var deleted = false
        val tracks = (0 until 8).map { index ->
            JobTrackDto(
                id = "t-$index",
                index = index,
                selected = true,
                metadata = TrackMetadataDto(title = "Track ${index + 1}", artists = "Artist"),
                plannedPath = "Artist/Track ${index + 1}.mp3",
                state = if (index < 3) TrackState.Published("Artist/Track ${index + 1}.mp3") else TrackState.Pending,
            )
        }
        val job = JobDto(
            id = "job-stuck",
            state = JobState.Completed,
            source = SourceSummary(SourceKind.YouTubeMusicPlaylist, "Album", null, "input"),
            template = "{artist}/{title}",
            quality = AudioQuality.V0,
            counts = tracks.toTrackCounts(),
            plex = PlexJobStatus.NotConfigured,
            createdAt = "2026-12-13T15:00:00Z",
            updatedAt = "2026-12-13T15:05:00Z",
            tracks = tracks,
        )
        setContent {
            SayonaraTheme(ThemePreference.Dark) {
                JobDetailScreen(
                    state = JobDetailUiState(job = job, loading = false),
                    actions = JobDetailActions(
                        onReviewChoice = { _, _ -> },
                        onReviewUrlChange = { _, _ -> },
                        onReviewUrlSubmit = {},
                        onRetryTrack = {},
                        onRematch = {},
                        onCancelJob = {},
                        onFinishJob = {},
                        onPlexSync = {},
                        onBack = {},
                        onResume = { resumed = true },
                        onDeleteJob = { deleted = true },
                    ),
                )
            }
        }

        onNodeWithText("Completed with issues").assertExists()
        onNodeWithText("Resume (5 pending)").performClick()
        assertTrue(resumed)

        onNodeWithText("Delete").performClick()
        onNodeWithText("Delete this job?").assertExists()
        onAllNodesWithText("Delete", useUnmergedTree = true).onLast().performClick()
        assertTrue(deleted)
    }
}
