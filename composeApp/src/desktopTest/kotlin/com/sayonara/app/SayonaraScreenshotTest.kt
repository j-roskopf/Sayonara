package com.sayonara.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.github.takahirom.roborazzi.RoborazziOptions
import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.CandidateDto
import com.sayonara.app.api.CheckReport
import com.sayonara.app.api.CheckResult
import com.sayonara.app.api.DownloadSettings
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.LayoutSettings
import com.sayonara.app.api.MatchingSettings
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.PlexSettings
import com.sayonara.app.api.PublishedTrackDto
import com.sayonara.app.api.ReviewReason
import com.sayonara.app.api.SecretKeys
import com.sayonara.app.api.SecretSource
import com.sayonara.app.api.SecretStatus
import com.sayonara.app.api.ServerInfo
import com.sayonara.app.api.ServerSettingsDto
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackCounts
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.TrackState
import com.sayonara.app.api.YtDlpSettings
import com.sayonara.app.api.YtDlpStatus
import com.sayonara.app.api.YtDlpUpdateResult
import com.sayonara.app.domain.SettingsCategory
import com.sayonara.app.domain.ThemePreference
import com.sayonara.app.domain.toTrackCounts
import com.sayonara.app.feature.connect.ConnectActions
import com.sayonara.app.feature.connect.ConnectScreen
import com.sayonara.app.feature.connect.ConnectUiState
import com.sayonara.app.feature.jobs.JobDetailActions
import com.sayonara.app.feature.jobs.JobDetailScreen
import com.sayonara.app.feature.jobs.JobDetailUiState
import com.sayonara.app.feature.jobs.JobsListActions
import com.sayonara.app.feature.jobs.JobsListScreen
import com.sayonara.app.feature.jobs.JobsListUiState
import com.sayonara.app.feature.library.DownloadedActions
import com.sayonara.app.feature.library.DownloadedScreen
import com.sayonara.app.feature.library.LibraryUiState
import com.sayonara.app.feature.newjob.NewJobActions
import com.sayonara.app.feature.newjob.NewJobScreen
import com.sayonara.app.feature.newjob.NewJobUiState
import com.sayonara.app.feature.settings.SettingsActions
import com.sayonara.app.feature.settings.SettingsScreen
import com.sayonara.app.feature.settings.SettingsUiState
import com.sayonara.app.ui.SayonaraTheme
import io.github.takahirom.roborazzi.captureRoboImage
import kotlin.test.Test

class SayonaraScreenshotTest {
    private val light = ThemePreference.Light
    private val dark = ThemePreference.Dark

    private fun track(index: Int, state: TrackState = TrackState.Published("Artist/Album/$index.mp3")): JobTrackDto =
        JobTrackDto(
            id = "track-$index",
            index = index,
            selected = true,
            metadata = TrackMetadataDto(
                title = "Track ${index + 1}",
                artists = "Test Artist",
                album = "Test Album",
                year = 2020,
                trackNumber = index + 1,
                durationMs = 180_000L + index * 1000,
            ),
            plannedPath = "Test Artist/Test Album/${(index + 1).toString().padStart(2, '0')} - Track ${index + 1}.mp3",
            duplicate = if (index % 4 == 0) {
                DuplicateStatus.ExistsAtPath("Test Artist/Test Album/${(index + 1).toString().padStart(2, '0')} - Track ${index + 1}.mp3")
            } else {
                DuplicateStatus.None
            },
            state = state,
        )

    private fun job(
        tracks: List<JobTrackDto>,
        state: JobState = JobState.Draft,
        playlistTitle: String? = null,
        plex: PlexJobStatus = PlexJobStatus.NotConfigured,
    ): JobDto = JobDto(
        id = "job-1",
        state = state,
        source = SourceSummary(SourceKind.SpotifyAlbum, "Test Album", playlistTitle, "https://open.spotify.com/album/test"),
        template = "{artist}/{album}/{track:02} - {title}",
        quality = AudioQuality.V0,
        counts = tracks.toTrackCounts(),
        plex = plex,
        createdAt = "2026-12-12T10:00:00Z",
        updatedAt = "2026-12-12T10:05:00Z",
        tracks = tracks,
    )

    private val draftTracks = (0 until 12).map { index -> track(index, TrackState.Pending) }
    private val newJobState = NewJobUiState(
        input = "https://open.spotify.com/album/test",
        draft = job(draftTracks),
        selectedIds = draftTracks.filter { it.duplicate is DuplicateStatus.None }.map { it.id }.toSet(),
        template = "{artist}/{album}/{track:02} - {title}",
        presets = listOf(
            com.sayonara.app.api.LayoutPreset("artist-album-numbered", "Artist / Album / NN - Title", "{artist}/{album}/{track:02} - {title}"),
        ),
        previewRows = listOf(com.sayonara.app.feature.newjob.LayoutPreviewRow("Example 1", "Test Artist/Test Album/01 - Track One.mp3")),
    )

    private val runningTracks = listOf(
        track(0, TrackState.Published("Test Artist/Test Album/01 - Track 1.mp3")),
        track(1, TrackState.Downloading(2_500_000, 8_000_000)),
        track(2, TrackState.Tagging),
        track(3, TrackState.Skipped(com.sayonara.app.api.SkipReason.Duplicate, "Test Artist/Test Album/04 - Track 4.mp3")),
        track(4, TrackState.Failed("RateLimited", "HTTP Error 429: Too Many Requests", "Wait a little or turn on polite mode.")),
        track(5, TrackState.Skipped(com.sayonara.app.api.SkipReason.Deselected)),
    )

    private val candidate = CandidateDto(
        videoId = "v1",
        url = "https://www.youtube.com/watch?v=v1",
        title = "Test Artist - Track One (Official Audio)",
        channel = "Test Artist",
        durationMs = 181_000,
        viewCount = 1_000_000,
        score = 42,
        reasons = listOf("partial-artist", "duration-exact", "official-ish"),
        durationDeltaMs = 1000,
    )

    private val reviewTracks = listOf(
        track(0, TrackState.NeedsReview(ReviewReason.BelowThreshold)).copy(
            candidates = listOf(candidate, candidate.copy(videoId = "v2", title = "Unrelated Upload", score = 30)),
        ),
        track(1, TrackState.NeedsReview(ReviewReason.DurationMismatch)).copy(
            candidates = listOf(candidate.copy(durationDeltaMs = 42_000, score = 8)),
        ),
    )

    private val jobs = (0 until 6).map { index ->
        JobSummaryDto(
            id = "job-$index",
            state = listOf(JobState.Running, JobState.Completed, JobState.AwaitingReview, JobState.Failed)[index % 4],
            source = SourceSummary(
                listOf(SourceKind.SpotifyAlbum, SourceKind.YouTubeMusicPlaylist, SourceKind.ListenBrainzWeekly)[index % 3],
                "Source ${index + 1}",
                null,
                "input",
            ),
            quality = AudioQuality.V0,
            counts = TrackCounts(
                total = 10,
                published = 4,
                needsReview = if (index % 3 == 2) 2 else 0,
                failed = if (index % 4 == 3) 1 else 0,
            ),
            plex = PlexJobStatus.NotConfigured,
            createdAt = "2026-12-1${index}T10:00:00Z",
            updatedAt = "2026-12-1${index}T10:05:00Z",
        )
    }

    private val published = (0 until 8).map { index ->
        PublishedTrackDto(
            id = "published-$index",
            relativePath = "Test Artist/Test Album/${(index + 1).toString().padStart(2, '0')} - Track ${index + 1}.mp3",
            title = "Track ${index + 1}",
            artists = if (index == 2) "Test Artist; Guest Artist" else "Test Artist",
            album = "Test Album",
            jobId = "job-1",
            template = "{artist}/{album}/{track:02} - {title}",
            quality = AudioQuality.V0,
            sizeBytes = 7_500_000,
            publishedAt = "2026-12-12T10:0${index}:00Z",
        )
    }

    private val settings = ServerSettingsDto(
        version = 3,
        layout = LayoutSettings("{artist}/{album}/{track:02} - {title}"),
        downloads = DownloadSettings(AudioQuality.V0, 2, false),
        matching = MatchingSettings(10, 50),
        plex = PlexSettings(
            enabled = true,
            sectionId = "1",
            pathMaps = listOf("/music=/data/Music"),
        ),
        ytDlp = YtDlpSettings(true),
    )

    private val settingsState = SettingsUiState(
        draft = settings,
        presets = listOf(com.sayonara.app.api.LayoutPreset("artist-album-numbered", "Artist / Album / NN - Title", "{artist}/{album}/{track:02} - {title}")),
        secrets = listOf(
            SecretStatus(SecretKeys.SpotifyClientId, true, SecretSource.Env),
            SecretStatus(SecretKeys.SpotifyClientSecret, true, SecretSource.Env),
            SecretStatus(SecretKeys.PlexUrl, true, SecretSource.Env),
            SecretStatus(SecretKeys.PlexToken, true, SecretSource.App, "2026-12-12T10:00:00Z"),
            SecretStatus(SecretKeys.YoutubeCookies, false, SecretSource.None),
        ),
        ytDlp = YtDlpStatus("2026.12.01", "2026-12-12T09:00:00Z", YtDlpUpdateResult.UpToDate),
        serverInfo = ServerInfo(
            version = "2026.12.12",
            ytDlp = YtDlpStatus("2026.12.01"),
            libraryDir = "/music",
            stagingDir = "/staging",
            sameFilesystem = true,
            uid = 568,
            gid = 568,
            umask = "002",
            warnings = emptyList(),
        ),
        serverUrl = "http://192.168.1.10:8080",
        previewRows = listOf(com.sayonara.app.layout.PreviewRow("Example 1", "Test Artist/Test Album/01 - Track 1.mp3")),
        spotifyReport = CheckReport(true, listOf(CheckResult("token", true, "read a public album"))),
        plexReport = CheckReport(false, listOf(CheckResult("section", false, "Section 1 was not found."))),
    )

    private fun noOpNewJobActions() = NewJobActions(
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

    private fun noOpJobsActions() = JobsListActions({}, {}, {}, {}, {}, {})

    private fun noOpDetailActions() = JobDetailActions({ _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {}, {}, {})

    private fun noOpSettingsActions() = SettingsActions(
        onSelectCategory = {},
        onSave = {},
        onDefaultTemplate = {},
        onQuality = {},
        onConcurrency = {},
        onPoliteMode = {},
        onSearchResults = {},
        onMinScore = {},
        onPlexEnabled = {},
        onPlexSection = {},
        onPlexPathMaps = {},
        onPlexLockTitles = {},
        onPlexCreatePlaylists = {},
        onPlexReplacePlaylists = {},
        onPlexScanWait = {},
        onPlexMatchWait = {},
        onPlexMatchTimeout = {},
        onSetSecret = { _, _ -> },
        onClearSecret = {},
        onUploadCookies = {},
        onTestSpotify = {},
        onTestPlex = {},
        onUpdateYtDlp = {},
        onAutoUpdate = {},
        onTheme = {},
        onReplaceToken = {},
        onDisconnect = {},
    )

    @OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
    @Test
    fun desktopScreensLightAndDark() = runDesktopComposeUiTest(width = 1200, height = 900) {
        val screens: List<Screen> = listOf(
            Screen("connect") {
                ConnectScreen(
                    ConnectUiState(serverUrl = "http://192.168.1.10:8080", token = "token", isWeb = false),
                    ConnectActions({}, {}, {}),
                )
            },
            Screen("new-job-empty") {
                NewJobScreen(NewJobUiState(template = "{artist}/{album}/{title}"), noOpNewJobActions(), { it.title }) {}
            },
            Screen("new-job-preview") {
                NewJobScreen(newJobState, noOpNewJobActions(), { it.title }) {}
            },
            Screen("jobs") {
                JobsListScreen(JobsListUiState(jobs = jobs), noOpJobsActions())
            },
            Screen("job-running") {
                JobDetailScreen(
                    JobDetailUiState(job = job(runningTracks, JobState.Running, plex = PlexJobStatus.Running)),
                    noOpDetailActions(),
                )
            },
            Screen("job-review") {
                JobDetailScreen(
                    JobDetailUiState(job = job(reviewTracks, JobState.AwaitingReview)),
                    noOpDetailActions(),
                )
            },
            Screen("downloaded") {
                DownloadedScreen(LibraryUiState(tracks = published, loading = false), DownloadedActions({}, {}, {}, {}))
            },
        ) + SettingsCategory.entries.map { category ->
            Screen("settings-${category.routeId}") {
                SettingsScreen(settingsState.copy(category = category), noOpSettingsActions())
            }
        }

        listOf(light, dark).forEach { theme ->
            screens.forEach { screen ->
                setContent {
                    SayonaraTheme(theme) {
                        Box(Modifier.fillMaxSize()) { screen.content() }
                    }
                }
                waitForIdle()
                onRoot().captureScreen(
                    "src/screenshotTest/roborazzi/${screen.name}-${if (theme == light) "light" else "dark"}.png",
                )
            }
        }
    }
}

private data class Screen(val name: String, val content: @Composable () -> Unit)

private val screenshotOptions = RoborazziOptions(
    compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.015F),
)

private fun SemanticsNodeInteraction.captureScreen(filePath: String) {
    captureRoboImage(filePath = filePath, roborazziOptions = screenshotOptions)
}
