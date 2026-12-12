package com.sayonara.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.PublishedTrackDto
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.TrackState
import com.sayonara.app.domain.ThemePreference
import com.sayonara.app.domain.toTrackCounts
import com.sayonara.app.feature.library.DownloadedActions
import com.sayonara.app.feature.library.DownloadedScreen
import com.sayonara.app.feature.library.LibraryUiState
import com.sayonara.app.feature.newjob.NewJobActions
import com.sayonara.app.feature.newjob.NewJobScreen
import com.sayonara.app.feature.newjob.NewJobUiState
import com.sayonara.app.ui.SayonaraTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NewJobInteractionTest {
    private val toggled = mutableListOf<String>()
    private var started = false
    private val selected = mutableSetOf("track-0", "track-1")

    private fun track(index: Int) = JobTrackDto(
        id = "track-$index",
        index = index,
        selected = true,
        metadata = TrackMetadataDto(
            title = "Track ${index + 1}",
            artists = "Artist",
            album = "Album",
            durationMs = 180_000,
        ),
        plannedPath = "Artist/Album/Track ${index + 1}.mp3",
        duplicate = DuplicateStatus.None,
        state = TrackState.Pending,
    )

    private val tracks = (0 until 3).map(::track)
    private val state = NewJobUiState(
        input = "spotify:album:x",
        draft = JobDto(
            id = "job-1",
            state = JobState.Draft,
            source = SourceSummary(SourceKind.SpotifyAlbum, "Album", null, "input"),
            template = "{artist}/{album}/{title}",
            quality = AudioQuality.V0,
            counts = tracks.toTrackCounts(),
            plex = PlexJobStatus.NotConfigured,
            createdAt = "2026-12-12T00:00:00Z",
            updatedAt = "2026-12-12T00:00:00Z",
            tracks = tracks,
        ),
        selectedIds = selected,
        template = "{artist}/{album}/{title}",
    )

    private fun actions() = NewJobActions(
        onInputChange = {},
        onResolve = {},
        onStart = { started = true },
        onUploadCsv = {},
        onToggleTrack = { toggled += it },
        onSelectAll = {},
        onSelectNone = {},
        onSelectNewOnly = {},
        onTemplateChange = {},
        onQualityChange = {},
        onForceRedownloadChange = {},
        onDownloadImmediatelyChange = {},
        onUseClipboard = {},
    )

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun clickingATrackTogglesItAndDownloadRunsTheAction() = runDesktopComposeUiTest(width = 1200, height = 1000) {
        setContent {
            SayonaraTheme(ThemePreference.Light) {
                NewJobScreen(state, actions(), { it.title }) {}
            }
        }
        onAllNodesWithText("Track 2", useUnmergedTree = true).onFirst().performClick()
        assertEquals(listOf("track-1"), toggled)
        onNodeWithText("Download 2 tracks").performClick()
        assertTrue(started)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun deleteFromLibraryAsksForConfirmation() = runDesktopComposeUiTest(width = 1200, height = 900) {
        val deleted = mutableListOf<String>()
        val record = PublishedTrackDto(
            id = "p1",
            relativePath = "Artist/Album/Track.mp3",
            title = "Track",
            artists = "Artist",
            album = "Album",
            template = "{title}",
            quality = AudioQuality.V0,
            sizeBytes = 10,
            publishedAt = "2026-12-12T00:00:00Z",
        )
        setContent {
            SayonaraTheme(ThemePreference.Light) {
                DownloadedScreen(
                    LibraryUiState(tracks = listOf(record), loading = false),
                    DownloadedActions({}, {}, {}, { deleted += it }),
                )
            }
        }
        onAllNodesWithText("Delete", useUnmergedTree = true).onFirst().performClick()
        onNodeWithText("Delete from library?").assertExists()
        assertTrue(deleted.isEmpty())
        onAllNodesWithText("Delete", useUnmergedTree = true).onLast().performClick()
        assertEquals(listOf("p1"), deleted)
    }
}
