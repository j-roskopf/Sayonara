package com.sayonara.app

import com.github.takahirom.roborazzi.RoborazziComposeOptions
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.size
import com.sayonara.app.api.ApiErrorCodes
import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.TrackState
import com.sayonara.app.domain.ThemePreference
import com.sayonara.app.domain.toTrackCounts
import com.sayonara.app.feature.jobs.JobDetailActions
import com.sayonara.app.feature.jobs.JobDetailScreen
import com.sayonara.app.feature.jobs.JobDetailUiState
import com.sayonara.app.feature.newjob.NewJobActions
import com.sayonara.app.feature.newjob.NewJobScreen
import com.sayonara.app.feature.newjob.NewJobUiState
import com.sayonara.app.ui.SayonaraTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SayonaraAndroidScreenshotTest {
    private fun track(index: Int) = JobTrackDto(
        id = "track-$index",
        index = index,
        selected = true,
        metadata = TrackMetadataDto(
            title = "Track ${index + 1}",
            artists = "Test Artist",
            album = "Test Album",
            year = 2020,
            trackNumber = index + 1,
            durationMs = 180_000L,
        ),
        plannedPath = "Test Artist/Test Album/0${index + 1} - Track ${index + 1}.mp3",
        duplicate = if (index == 0) DuplicateStatus.ExistsAtPath("Test Artist/Test Album/01 - Track 1.mp3") else DuplicateStatus.None,
        state = TrackState.Pending,
    )

    private fun state() = NewJobUiState(
        input = "https://open.spotify.com/album/test",
        draft = JobDto(
            id = "job-1",
            state = JobState.Draft,
            source = SourceSummary(SourceKind.SpotifyAlbum, "Test Album", null, "input"),
            template = "{artist}/{album}/{track:02} - {title}",
            quality = AudioQuality.V0,
            counts = (0 until 5).map { track(it) }.toTrackCounts(),
            plex = PlexJobStatus.NotConfigured,
            createdAt = "2026-12-12T10:00:00Z",
            updatedAt = "2026-12-12T10:00:00Z",
            tracks = (0 until 5).map { track(it) },
        ),
        selectedIds = (1 until 5).map { "track-$it" }.toSet(),
    )

    private fun actions() = NewJobActions(
        onInputChange = {},
        onResolve = {},
        onStart = {},
        onUploadCsv = {},
        onToggleTrack = {},
        onSelectAll = {},
        onSelectNone = {},
        onSelectNewOnly = {},
        onTemplateChange = {},
        onQualityChange = {},
        onForceRedownloadChange = {},
        onDownloadImmediatelyChange = {},
        onUseClipboard = {},
    )

    @Test
    fun newJobPreviewLight() = capture("android-new-job-preview-light", ThemePreference.Light) {
        NewJobScreen(state(), actions(), { it.title }) {}
    }

    @Test
    fun newJobPreviewDark() = capture("android-new-job-preview-dark", ThemePreference.Dark) {
        NewJobScreen(state(), actions(), { it.title }) {}
    }

    @Test
    fun jobDetailFailedLight() = capture("android-job-detail-failed-light", ThemePreference.Light) {
        JobDetailScreen(failedJobState(), jobDetailActions())
    }

    @Test
    fun jobDetailFailedDark() = capture("android-job-detail-failed-dark", ThemePreference.Dark) {
        JobDetailScreen(failedJobState(), jobDetailActions())
    }

    private fun failedJobState(): JobDetailUiState {
        val failure = TrackState.Failed(
            code = ApiErrorCodes.Internal,
            message = "Permission denied writing to /music/Zach Bryan/Young Manhood and Other Donatable Organs.",
            hint = "Check the server's PUID/PGID and folder permissions or ACLs on the music share.",
        )
        val tracks = listOf(
            JobTrackDto(
                id = "t1",
                index = 0,
                selected = true,
                metadata = TrackMetadataDto(
                    title = "Plainsman (feat. Turnpike Troubadours)",
                    artists = "Zach Bryan; Turnpike Troubadours",
                    album = "Young Manhood and Other Donatable Organs",
                ),
                plannedPath = "Zach Bryan/Young Manhood and Other Donatable Organs/01 - Plainsman.mp3",
                state = failure,
            ),
            JobTrackDto(
                id = "t2",
                index = 1,
                selected = true,
                metadata = TrackMetadataDto(
                    title = "Is The Bluebonnet Still Growing",
                    artists = "Zach Bryan",
                    album = "Young Manhood and Other Donatable Organs",
                ),
                plannedPath = "Zach Bryan/Young Manhood and Other Donatable Organs/02 - Is The Bluebonnet Still Growing.mp3",
                state = failure,
            ),
            JobTrackDto(
                id = "t3",
                index = 2,
                selected = true,
                metadata = TrackMetadataDto(
                    title = "You'll Get By",
                    artists = "Zach Bryan",
                    album = "Young Manhood and Other Donatable Organs",
                ),
                plannedPath = "Zach Bryan/Young Manhood and Other Donatable Organs/03 - You'll Get By.mp3",
                state = TrackState.Failed(
                    code = ApiErrorCodes.YtDlpError,
                    message = "SignInRequired: Sign in to confirm you're not a bot",
                    hint = "Upload a cookies.txt in Settings › Credentials.",
                ),
            ),
        )
        return JobDetailUiState(
            job = JobDto(
                id = "job-failed",
                state = JobState.CompletedWithIssues,
                source = SourceSummary(
                    SourceKind.YouTubeMusicPlaylist,
                    "Young Manhood and Other Donatable Organs",
                    "Young Manhood and Other Donatable Organs",
                    "https://music.youtube.com/playlist?list=test",
                ),
                template = "{artist}/{album}/{track:02} - {title}",
                quality = AudioQuality.V0,
                counts = tracks.toTrackCounts(),
                plex = PlexJobStatus.NotConfigured,
                createdAt = "2026-12-13T14:15:00Z",
                updatedAt = "2026-12-13T14:20:00Z",
                tracks = tracks,
            ),
            loading = false,
        )
    }

    private fun jobDetailActions() = JobDetailActions(
        onReviewChoice = { _, _ -> },
        onReviewUrlChange = { _, _ -> },
        onReviewUrlSubmit = {},
        onRetryTrack = {},
        onRematch = {},
        onCancelJob = {},
        onFinishJob = {},
        onPlexSync = {},
        onBack = {},
        onRetryFailed = {},
    )

    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    private fun capture(
        name: String,
        theme: ThemePreference,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) {
        captureRoboImage(
            filePath = "src/screenshotTest/roborazzi/$name.png",
            roborazziOptions = RoborazziOptions(
                compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.001F),
            ),
            roborazziComposeOptions = RoborazziComposeOptions {
                size(widthDp = 430, heightDp = 932)
            },
        ) {
            SayonaraTheme(theme) {
                content()
            }
        }
    }
}
