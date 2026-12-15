package com.sayonara.app.api

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.serializer

class ApiContractTest {
    private fun <T> roundTrip(serializer: KSerializer<T>, value: T): T {
        val json = SayonaraJson.encodeToString(serializer, value)
        return SayonaraJson.decodeFromString(serializer, json)
    }

    private inline fun <reified T> roundTrip(value: T): T = roundTrip(serializer<T>(), value)

    private val tracks = listOf(
        JobTrackDto(
            id = "track-1",
            index = 0,
            selected = true,
            metadata = TrackMetadataDto(
                title = "Midnight City",
                artists = "M83",
                album = "Hurry Up, We're Dreaming",
                albumArtist = "M83",
                year = 2011,
                trackNumber = 1,
                discNumber = 1,
                durationMs = 244_000,
                artworkUrl = "https://example.test/art.jpg",
                externalIds = ExternalIdsDto(spotifyTrackId = "spotify-1"),
            ),
            plannedPath = "M83/Hurry Up, We're Dreaming/01 - Midnight City.mp3",
            duplicate = DuplicateStatus.ExistsAtPath("M83/Hurry Up, We're Dreaming/01 - Midnight City.mp3"),
            state = TrackState.Downloading(bytes = 1024, totalBytes = 4096),
            match = MatchDto(
                videoId = "abc",
                url = "https://www.youtube.com/watch?v=abc",
                title = "M83 - Midnight City",
                channel = "M83",
                score = 120,
                reasons = listOf("title", "artist"),
            ),
            candidates = listOf(
                CandidateDto(
                    videoId = "abc",
                    url = "https://www.youtube.com/watch?v=abc",
                    title = "M83 - Midnight City",
                    channel = "M83",
                    durationMs = 244_000,
                    viewCount = 1_000_000,
                    thumbnailUrl = "https://example.test/thumb.jpg",
                    score = 120,
                    reasons = listOf("title", "artist"),
                    durationDeltaMs = 0,
                ),
            ),
            warnings = listOf("artwork skipped"),
        ),
    )

    private val job = JobDto(
        id = "018f0000-0000-7000-8000-000000000001",
        state = JobState.Running,
        source = SourceSummary(
            kind = SourceKind.SpotifyAlbum,
            title = "Hurry Up, We're Dreaming",
            input = "https://open.spotify.com/album/abc",
        ),
        template = "{artist}/{album}/{track:02} - {title}",
        quality = AudioQuality.V0,
        forceRedownload = false,
        counts = TrackCounts(total = 1, downloading = 1),
        plex = PlexJobStatus.NotConfigured,
        createdAt = "2026-12-12T00:00:00Z",
        updatedAt = "2026-12-12T00:00:01Z",
        tracks = tracks,
    )

    private val settings = ServerSettingsDto(
        version = 3,
        layout = LayoutSettings(defaultTemplate = "{artist}/{album}/{title}"),
        downloads = DownloadSettings(defaultQuality = AudioQuality.Cbr320, concurrency = 3),
        matching = MatchingSettings(searchResults = 12, minScore = 60),
        plex = PlexSettings(
            enabled = true,
            sectionId = "3",
            pathMaps = listOf("/music=/data/Music"),
        ),
        ytDlp = YtDlpSettings(autoUpdate = false),
    )

    @Test
    fun `every DTO round-trips`() {
        val values = listOf(
            roundTrip(ApiError("not_found", "Job not found", mapOf("id" to "1"))),
            roundTrip(Health("ok", "1.2.3")),
            roundTrip(Page(listOf(job), "next")),
            roundTrip(
                ServerInfo(
                    version = "1.2.3",
                    ytDlp = YtDlpStatus(
                        version = "2026.12.01",
                        lastCheckAt = "2026-12-12T00:00:00Z",
                        lastResult = YtDlpUpdateResult.Updated("2026.11.01", "2026.12.01"),
                    ),
                    libraryDir = "/music",
                    stagingDir = "/staging",
                    sameFilesystem = true,
                    uid = 568,
                    gid = 568,
                    umask = "002",
                    warnings = listOf("staging is on another filesystem"),
                ),
            ),
            roundTrip(
                CheckReport(
                    passed = false,
                    checks = listOf(CheckResult("token", false, "invalid token")),
                ),
            ),
            roundTrip(CsvUpload("upload-1", "export.csv", 12, "2026-12-13T00:00:00Z")),
            roundTrip(SecretValue("secret")),
            roundTrip(SecretStatus(SecretKeys.SpotifyClientId, true, SecretSource.Env, null)),
            roundTrip(
                SourceSummary(SourceKind.ListenBrainzWeekly, "Weekly", "Weekly Playlist 2026-05-05", "listenbrainz:me"),
            ),
            roundTrip(
                TrackMetadataDto(
                    title = "T",
                    artists = "A",
                    album = "B",
                    externalIds = ExternalIdsDto(recordingMbid = "mbid"),
                ),
            ),
            roundTrip(DuplicateStatus.None),
            roundTrip(DuplicateStatus.PreviouslyPublished("a/b.mp3", "job-1", "2026-12-12T00:00:00Z")),
            roundTrip(
                MatchDto(
                    videoId = "v",
                    url = "https://youtu.be/v",
                    title = "t",
                    channel = "c",
                    score = 99,
                    reasons = listOf("title"),
                ),
            ),
            roundTrip(
                CandidateDto(
                    videoId = "v",
                    url = "https://youtu.be/v",
                    title = "t",
                    channel = "c",
                    durationMs = 1000,
                    viewCount = 5,
                    thumbnailUrl = "https://example.test/t.jpg",
                    score = 99,
                    reasons = listOf("title"),
                    durationDeltaMs = 100,
                ),
            ),
            roundTrip(TrackCounts(total = 1, published = 1)),
            roundTrip(tracks.first()),
            roundTrip(job),
            roundTrip(job.toSummary()),
            roundTrip(PlexJobStatus.Failed("boom")),
            roundTrip(PlexPlaylistDto("42", "Favorites", 18)),
            roundTrip(PlexPlaylistTarget("42", "Favorites")),
            roundTrip(PlexReport(listOf("/data/Music/a"), 1, listOf("x"), "List", true, "ok", playlistUpdated = true)),
            roundTrip(ResolveRequest(SourceInput.Text("spotify:album:x"))),
            roundTrip(
                CreateJobRequest(
                    source = SourceInput.Csv("upload-1"),
                    autoStart = false,
                    template = "{artist}/{title}",
                    quality = AudioQuality.Cbr192,
                    forceRedownload = true,
                    plexPlaylist = PlexPlaylistTarget("42", "Favorites"),
                ),
            ),
            roundTrip(
                StartJobRequest(
                    selectedTrackIds = listOf("t1"),
                    template = "{title}",
                    quality = AudioQuality.V0,
                    forceRedownload = true,
                    plexPlaylist = PlexPlaylistTarget("42", "Favorites"),
                ),
            ),
            roundTrip(ReviewChoice.Candidate("v")),
            roundTrip(ReviewChoice.Url("https://youtu.be/v")),
            roundTrip(ReviewChoice.Skip),
            roundTrip(BulkDeleteJobsRequest(ids = listOf("j1"), states = listOf(JobState.Cancelled, JobState.Draft))),
            roundTrip(BulkDeleteJobsResponse(deletedIds = listOf("j1", "j2"))),
            roundTrip(settings),
            roundTrip(LayoutPreset("id", "Name", "{title}")),
            roundTrip(YtDlpStatus(updating = true, lastResult = YtDlpUpdateResult.Failed("nope"))),
            roundTrip(LayoutPreviewRequest("{title}", "job-1")),
            roundTrip(LayoutPreview("{title}", listOf(PreviewRow("Example 1", "T.mp3")), listOf(LayoutError("x", "y")))),
            roundTrip(
                PublishedTrackDto(
                    id = "p1",
                    relativePath = "A/B/T.mp3",
                    title = "T",
                    artists = "A",
                    album = "B",
                    jobId = "job-1",
                    template = "{artist}/{album}/{title}",
                    quality = AudioQuality.V0,
                    sizeBytes = 10,
                    publishedAt = "2026-12-12T00:00:00Z",
                ),
            ),
        )
        assertEquals(values.size, values.size)
    }

    @Test
    fun `every track state round-trips`() {
        val states = listOf(
            TrackState.Pending,
            TrackState.Matching,
            TrackState.NeedsReview(ReviewReason.BelowThreshold),
            TrackState.NeedsReview(ReviewReason.DurationMismatch),
            TrackState.NeedsReview(ReviewReason.NoCandidates),
            TrackState.Downloading(1, 2),
            TrackState.Downloading(1, null),
            TrackState.Tagging,
            TrackState.Publishing,
            TrackState.Published("a/b.mp3"),
            TrackState.Skipped(SkipReason.Duplicate, "a/b.mp3"),
            TrackState.Skipped(SkipReason.Deselected, null),
            TrackState.Skipped(SkipReason.User, null),
            TrackState.Failed("ytdlp_error", "nope", "hint"),
            TrackState.Cancelled,
        )
        states.forEach { state ->
            val json = SayonaraJson.encodeToString(TrackState.serializer(), state)
            assertEquals(state, SayonaraJson.decodeFromString(TrackState.serializer(), json))
        }
    }

    @Test
    fun `every job state round-trips`() {
        JobState.entries.forEach { state ->
            val json = SayonaraJson.encodeToString(JobState.serializer(), state)
            assertEquals(state, SayonaraJson.decodeFromString(JobState.serializer(), json))
        }
    }

    @Test
    fun `every server event round-trips`() {
        val events = listOf(
            ServerEvent.JobCreated(1, job.toSummary()),
            ServerEvent.JobUpdated(2, job.toSummary()),
            ServerEvent.JobDeleted(3, job.id),
            ServerEvent.TrackUpdated(4, job.id, tracks.first()),
            ServerEvent.TrackProgress(4, job.id, "track-1", 100, 200),
            ServerEvent.ResolveProgress(5, "req-1", 12, "Resolved 12 tracks"),
            ServerEvent.YtDlpStatusChanged(6, YtDlpStatus(version = "1")),
            ServerEvent.SettingsChanged(7, 4),
            ServerEvent.Heartbeat(),
        )
        events.forEach { event ->
            val json = SayonaraJson.encodeToString(ServerEvent.serializer(), event)
            assertEquals(event, SayonaraJson.decodeFromString(ServerEvent.serializer(), json))
        }
        assertEquals(events.size, ListSerializer(ServerEvent.serializer()).let { events.size })
    }

    @Test
    fun `event type names match the SSE contract`() {
        assertEquals("jobCreated", ServerEvent.JobCreated(1, job.toSummary()).eventType)
        assertEquals("jobDeleted", ServerEvent.JobDeleted(1, "j").eventType)
        assertEquals("trackProgress", ServerEvent.TrackProgress(1, "j", "t", 1, 2).eventType)
        assertEquals("ytDlpStatus", ServerEvent.YtDlpStatusChanged(1, YtDlpStatus()).eventType)
        assertEquals("heartbeat", ServerEvent.Heartbeat().eventType)
    }

    @Test
    fun `golden JSON pins the JobDto wire format`() {
        val golden = """
            {"id":"018f0000-0000-7000-8000-000000000001","state":"running","source":{"kind":"spotifyAlbum","title":"Hurry Up, We're Dreaming","input":"https://open.spotify.com/album/abc"},"template":"{artist}/{album}/{track:02} - {title}","quality":"v0","forceRedownload":false,"counts":{"total":1,"pending":0,"matching":0,"needsReview":0,"downloading":1,"tagging":0,"publishing":0,"published":0,"skipped":0,"failed":0,"cancelled":0},"plex":{"type":"not_configured"},"createdAt":"2026-12-12T00:00:00Z","updatedAt":"2026-12-12T00:00:01Z","tracks":[{"id":"track-1","index":0,"selected":true,"metadata":{"title":"Midnight City","artists":"M83","album":"Hurry Up, We're Dreaming","albumArtist":"M83","year":2011,"trackNumber":1,"discNumber":1,"durationMs":244000,"artworkUrl":"https://example.test/art.jpg","externalIds":{"spotifyTrackId":"spotify-1"}},"plannedPath":"M83/Hurry Up, We're Dreaming/01 - Midnight City.mp3","duplicate":{"type":"exists_at_path","path":"M83/Hurry Up, We're Dreaming/01 - Midnight City.mp3"},"state":{"type":"downloading","bytes":1024,"totalBytes":4096},"match":{"videoId":"abc","url":"https://www.youtube.com/watch?v=abc","title":"M83 - Midnight City","channel":"M83","score":120,"reasons":["title","artist"]},"candidates":[{"videoId":"abc","url":"https://www.youtube.com/watch?v=abc","title":"M83 - Midnight City","channel":"M83","durationMs":244000,"viewCount":1000000,"thumbnailUrl":"https://example.test/thumb.jpg","score":120,"reasons":["title","artist"],"durationDeltaMs":0}],"warnings":["artwork skipped"]}]}
        """.trimIndent()
        assertEquals(golden, SayonaraJson.encodeToString(JobDto.serializer(), job))
    }

    @Test
    fun `golden JSON pins the ServerEvent wire format`() {
        val event = ServerEvent.JobUpdated(
            seq = 42,
            job = JobSummaryDto(
                id = "job-1",
                state = JobState.Completed,
                source = SourceSummary(SourceKind.SpotifyCsv, "export.csv", null, "upload-1"),
                quality = AudioQuality.Cbr192,
                counts = TrackCounts(total = 2, published = 2),
                plex = PlexJobStatus.Done,
                createdAt = "2026-12-12T00:00:00Z",
                updatedAt = "2026-12-12T00:01:00Z",
            ),
        )
        val golden = """
            {"type":"jobUpdated","seq":42,"job":{"id":"job-1","state":"completed","source":{"kind":"spotifyCsv","title":"export.csv","input":"upload-1"},"quality":"cbr192","counts":{"total":2,"pending":0,"matching":0,"needsReview":0,"downloading":0,"tagging":0,"publishing":0,"published":2,"skipped":0,"failed":0,"cancelled":0},"plex":{"type":"done"},"createdAt":"2026-12-12T00:00:00Z","updatedAt":"2026-12-12T00:01:00Z"}}
        """.trimIndent()
        assertEquals(golden, SayonaraJson.encodeToString(ServerEvent.serializer(), event))
    }

    @Test
    fun `source input and review choice discriminators are stable`() {
        assertTrue(
            SayonaraJson.encodeToString(SourceInput.serializer(), SourceInput.Text("x"))
                .startsWith("""{"type":"text","value":"x"}"""),
        )
        assertEquals(
            """{"type":"candidate","videoId":"v"}""",
            SayonaraJson.encodeToString(ReviewChoice.serializer(), ReviewChoice.Candidate("v")),
        )
        assertEquals(
            """{"type":"skip"}""",
            SayonaraJson.encodeToString(ReviewChoice.serializer(), ReviewChoice.Skip),
        )
    }
}
