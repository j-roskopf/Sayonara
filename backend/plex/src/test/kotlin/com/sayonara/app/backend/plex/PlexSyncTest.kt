package com.sayonara.app.backend.plex

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.PlexPlaylistTarget
import com.sayonara.app.api.PlexSettings
import com.sayonara.app.api.SecretKeys
import com.sayonara.app.api.ServerSettingsDto
import com.sayonara.app.api.SkipReason
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackCounts
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.TrackState
import com.sayonara.app.backend.BackendConfig
import com.sayonara.app.backend.DatabaseFactory
import com.sayonara.app.backend.SayonaraDb
import com.sayonara.app.backend.SecretsStore
import com.sayonara.app.backend.SettingsStore
import com.sayonara.app.backend.jobs.JobStore
import com.sayonara.app.backend.jobs.StoredTrack
import com.sayonara.app.backend.publish.DuplicateIndex
import com.sayonara.app.backend.publish.MountedPathDestination
import com.sayonara.app.backend.publish.PublishedRecord
import com.sayonara.app.backend.testing.FakePlexServer
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class PlexSyncTest {
    private data class Fixture(
        val config: BackendConfig,
        val db: SayonaraDb,
        val settings: SettingsStore,
        val secrets: SecretsStore,
        val jobs: JobStore,
        val duplicates: DuplicateIndex,
        val jobId: String,
        val relativePath: String,
    )

    private fun fixture(
        plexUrl: String,
        plex: PlexSettings,
        title: String = "Track",
        sourceKind: SourceKind = SourceKind.SpotifyPlaylist,
        playlistTitle: String? = "Weekly Playlist 2026-05-05",
        targetPlexPlaylist: PlexPlaylistTarget? = null,
        trackState: TrackState? = null,
    ): Fixture {
        val library = Files.createTempDirectory("plex-lib")
        val config = BackendConfig(
            libraryDir = library,
            stagingDir = Files.createTempDirectory("plex-stage"),
            configDir = Files.createTempDirectory("plex-config"),
            testMode = true,
        )
        val db = SayonaraDb(DatabaseFactory(config).openInMemory())
        val settings = SettingsStore(config, db)
        settings.save(ServerSettingsDto(plex = plex), null)
        val secrets = SecretsStore(config, emptyMap())
        secrets.set(SecretKeys.PlexUrl, plexUrl)
        secrets.set(SecretKeys.PlexToken, "token")
        val destination = MountedPathDestination(library)
        val duplicates = DuplicateIndex(db, destination)
        val jobs = JobStore(db)

        val relative = "Artist/Album/Track.mp3"
        val target = library.resolve(relative)
        Files.createDirectories(target.parent)
        Files.writeString(target, "audio")

        val metadata = TrackMetadataDto(title = title, artists = "Artist", album = "Album")
        val actualState = trackState ?: TrackState.Published(relative)
        val track = JobTrackDto(
            id = "track-1",
            index = 0,
            selected = true,
            metadata = metadata,
            plannedPath = relative,
            state = actualState,
        )
        val job = JobDto(
            id = "job-1",
            state = JobState.Completed,
            source = SourceSummary(sourceKind, "Playlist", playlistTitle, "spotify:playlist:x"),
            template = "{artist}/{album}/{title}",
            quality = AudioQuality.V0,
            counts = JobStore.countsOf(listOf(track)),
            plex = PlexJobStatus.NotConfigured,
            plexPlaylist = targetPlexPlaylist,
            createdAt = "2026-12-12T00:00:00Z",
            updatedAt = "2026-12-12T00:00:00Z",
            tracks = listOf(track),
        )
        jobs.insert(job, listOf(StoredTrack(track, 0)))
        duplicates.record(
            com.sayonara.app.layout.RelativePath(relative),
            metadata,
            "job-1",
            job.template,
            AudioQuality.V0,
            5,
        )
        return Fixture(config, db, settings, secrets, jobs, duplicates, job.id, relative)
    }

    private fun plexSettings(fake: FakePlexServer, mapLocal: Path, replace: Boolean = true) = PlexSettings(
        enabled = true,
        sectionId = "1",
        pathMaps = listOf("${mapLocal}=/data/Music"),
        replacePlaylists = replace,
        scanWaitSeconds = 0,
        matchWaitSeconds = 0,
        matchTimeoutSeconds = 0,
    )

    private fun sync(fixture: Fixture, fake: FakePlexServer): PlexSync = PlexSync(
        settingsStore = fixture.settings,
        secrets = fixture.secrets,
        jobStore = fixture.jobs,
        duplicates = fixture.duplicates,
        libraryDir = fixture.config.libraryDir,
        sleep = {},
    ).apply {
        createClient = { url, token -> PlexClient(HttpClient(CIO), url, token) }
    }

    @Test
    fun `refreshes the mapped album, locks titles and creates the playlist`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(fake.url(), plexSettings(fake, Files.createTempDirectory("unused")))
            // The fixture library path must match the path map source; rewrite the map to the actual library.
            fixture.settings.save(
                fixture.settings.load().copy(
                    plex = plexSettings(fake, fixture.config.libraryDir),
                ),
                null,
            )
            fake.indexedFiles = mutableListOf("/data/Music/${fixture.relativePath}")
            val job = sync(fixture, fake).sync(fixture.jobId)
            assertEquals(PlexJobStatus.Done, job.plex)
            assertEquals(listOf("/data/Music/Artist/Album"), fake.refreshedPaths)
            assertEquals(1, fake.lockedTitles.size)
            assertEquals(1, fake.createdPlaylists.size)
            assertEquals("Weekly Playlist 2026-05-05", fake.createdPlaylists.first().first)
            assertTrue(fake.createdPlaylists.first().second.contains("metadata/key-0"))
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `no-replace leaves an existing playlist alone`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(fake.url(), plexSettings(fake, Files.createTempDirectory("unused"), replace = false))
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir, replace = false)),
                null,
            )
            fake.indexedFiles = mutableListOf("/data/Music/${fixture.relativePath}")
            fake.playlists = mutableListOf(FakePlexServer.Playlist("p1", "Weekly Playlist 2026-05-05"))
            val job = sync(fixture, fake).sync(fixture.jobId)
            assertEquals(PlexJobStatus.Done, job.plex)
            assertTrue(fake.createdPlaylists.isEmpty())
            assertTrue(fake.deletedPlaylists.isEmpty())
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `replace deletes and recreates the playlist`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(fake.url(), plexSettings(fake, Files.createTempDirectory("unused")))
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            fake.indexedFiles = mutableListOf("/data/Music/${fixture.relativePath}")
            fake.playlists = mutableListOf(FakePlexServer.Playlist("p1", "Weekly Playlist 2026-05-05"))
            sync(fixture, fake).sync(fixture.jobId)
            assertEquals(listOf("p1"), fake.deletedPlaylists)
            assertEquals(1, fake.createdPlaylists.size)
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `index timeout reports unmatched tracks without failing the job`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(fake.url(), plexSettings(fake, Files.createTempDirectory("unused")))
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            fake.indexedFiles = mutableListOf()
            val job = sync(fixture, fake).sync(fixture.jobId)
            assertEquals(PlexJobStatus.Done, job.plex)
            assertEquals(listOf("Track"), job.plexReport?.unmatched)
            assertEquals(JobState.Completed, job.state)
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `a Plex failure only changes the Plex status`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(fake.url(), plexSettings(fake, Files.createTempDirectory("unused")))
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            fake.forceFailure = true
            val job = sync(fixture, fake).sync(fixture.jobId)
            assertTrue(job.plex is PlexJobStatus.Failed)
            assertEquals(JobState.Completed, job.state)
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `connection test checks reachability, section and path map`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(fake.url(), plexSettings(fake, Files.createTempDirectory("unused")))
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            fake.indexedFiles = mutableListOf("/data/Music/${fixture.relativePath}")
            val report = PlexConnectionTest(
                settingsStore = fixture.settings,
                secrets = fixture.secrets,
                duplicates = fixture.duplicates,
                libraryDir = fixture.config.libraryDir,
                createClient = { url, token -> PlexClient(HttpClient(CIO), url, token) },
            ).run()
            assertTrue(report.passed, report.checks.joinToString { "${it.name}: ${it.passed} ${it.detail}" })
            assertTrue(report.checks.any { it.name == "section" && it.passed })
            assertTrue(report.checks.any { it.name == "pathMap" && it.passed })
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `a mismatched path map reports the path Plex actually holds`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(fake.url(), plexSettings(fake, Files.createTempDirectory("unused")))
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            // Plex holds the track under a different mount than the configured map produces.
            fake.indexedFiles = mutableListOf("/mnt/media/music/${fixture.relativePath}")
            val report = connectionTest(fixture).run()
            val pathMap = report.checks.single { it.name == "pathMap" }
            assertFalse(pathMap.passed)
            assertTrue(
                pathMap.detail.orEmpty().contains("/mnt/media/music/${fixture.relativePath}"),
                "detail should name the indexed path, was: ${pathMap.detail}",
            )
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `a track Plex indexed without its feat suffix still matches`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(
                fake.url(),
                plexSettings(fake, Files.createTempDirectory("unused")),
                title = "Lies (feat. Lana Del Rey)",
            )
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            // Plex only ever sees the tag title, which drops the featured artist.
            fake.indexedFiles = mutableListOf("/data/Music/${fixture.relativePath}")
            fake.searchTitles = mutableMapOf("/data/Music/${fixture.relativePath}" to "Lies")
            val pathMap = connectionTest(fixture).run().checks.single { it.name == "pathMap" }
            assertTrue(pathMap.passed, "expected a match, was: ${pathMap.detail}")
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `a search that finds nothing falls back to the section listing`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(fake.url(), plexSettings(fake, Files.createTempDirectory("unused")))
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            fake.indexedFiles = mutableListOf("/data/Music/${fixture.relativePath}")
            // Search answers nothing at all; the listing still holds the track.
            fake.searchTitles = mutableMapOf("/data/Music/${fixture.relativePath}" to "something else")
            val pathMap = connectionTest(fixture).run().checks.single { it.name == "pathMap" }
            assertTrue(pathMap.passed, "listing should settle the match, was: ${pathMap.detail}")
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `an unreachable library reports the search failure, not a path problem`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(fake.url(), plexSettings(fake, Files.createTempDirectory("unused")))
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            fake.indexedFiles = mutableListOf("/data/Music/${fixture.relativePath}")
            fake.failSearch = true
            val report = connectionTest(fixture).run()
            val pathMap = report.checks.single { it.name == "pathMap" }
            assertFalse(pathMap.passed)
            assertTrue(
                pathMap.detail.orEmpty().startsWith("Could not search Plex"),
                "detail should name the search failure, was: ${pathMap.detail}",
            )
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `adds a single downloaded track to an existing target Plex playlist`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(
                plexUrl = fake.url(),
                plex = plexSettings(fake, Files.createTempDirectory("unused")).copy(createPlaylists = false),
                sourceKind = SourceKind.SpotifyTrack,
                playlistTitle = null,
                targetPlexPlaylist = PlexPlaylistTarget("p-road", "Road Trip"),
            )
            fixture.settings.save(
                fixture.settings.load().copy(
                    plex = plexSettings(fake, fixture.config.libraryDir).copy(createPlaylists = false),
                ),
                null,
            )
            fake.indexedFiles = mutableListOf("/data/Music/${fixture.relativePath}")
            fake.playlists = mutableListOf(FakePlexServer.Playlist("p-road", "Road Trip"))

            val job = sync(fixture, fake).sync(fixture.jobId)

            assertEquals(PlexJobStatus.Done, job.plex)
            assertTrue(fake.createdPlaylists.isEmpty())
            assertTrue(fake.deletedPlaylists.isEmpty())
            assertEquals(1, fake.addedPlaylistItems.size)
            assertEquals("p-road", fake.addedPlaylistItems.first().first)
            assertTrue(fake.addedPlaylistItems.first().second.contains("metadata/key-0"))
            assertEquals("Road Trip", job.plexReport?.playlistTitle)
            assertTrue(job.plexReport?.playlistUpdated == true)
            assertFalse(job.plexReport?.playlistCreated == true)
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `re-syncing skips tracks already present in the target Plex playlist`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(
                plexUrl = fake.url(),
                plex = plexSettings(fake, Files.createTempDirectory("unused")),
                sourceKind = SourceKind.SpotifyTrack,
                playlistTitle = null,
                targetPlexPlaylist = PlexPlaylistTarget("p-road", "Road Trip"),
            )
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            fake.indexedFiles = mutableListOf("/data/Music/${fixture.relativePath}")
            fake.playlists = mutableListOf(
                FakePlexServer.Playlist("p-road", "Road Trip", itemKeys = mutableListOf("key-0")),
            )

            val job = sync(fixture, fake).sync(fixture.jobId)

            assertEquals(PlexJobStatus.Done, job.plex)
            assertTrue(fake.addedPlaylistItems.isEmpty())
            assertFalse(job.plexReport?.playlistUpdated == true)
            assertEquals("Already in 'Road Trip'.", job.plexReport?.message)
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `adds an already-in-library duplicate track to the target Plex playlist without rescanning`() = runTest {
        val fake = FakePlexServer()
        try {
            val relative = "Artist/Album/Track.mp3"
            val fixture = fixture(
                plexUrl = fake.url(),
                plex = plexSettings(fake, Files.createTempDirectory("unused")),
                sourceKind = SourceKind.SpotifyTrack,
                playlistTitle = null,
                targetPlexPlaylist = PlexPlaylistTarget("p-fav", "Favorites"),
                trackState = TrackState.Skipped(SkipReason.Duplicate, relative),
            )
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            fake.indexedFiles = mutableListOf("/data/Music/$relative")
            fake.playlists = mutableListOf(FakePlexServer.Playlist("p-fav", "Favorites"))

            val job = sync(fixture, fake).sync(fixture.jobId)

            assertEquals(PlexJobStatus.Done, job.plex)
            assertTrue(fake.refreshedPaths.isEmpty())
            assertTrue(fake.wholeSectionRefreshes.isEmpty())
            assertEquals(1, fake.addedPlaylistItems.size)
            assertEquals("p-fav", fake.addedPlaylistItems.first().first)
            assertTrue(job.plexReport?.playlistUpdated == true)
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `matches tracks via search without listing the entire music section`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(
                plexUrl = fake.url(),
                plex = plexSettings(fake, Files.createTempDirectory("unused")),
                sourceKind = SourceKind.SpotifyTrack,
                playlistTitle = null,
                targetPlexPlaylist = PlexPlaylistTarget("p-euro", "Euro"),
            )
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            fake.indexedFiles = mutableListOf("/data/Music/${fixture.relativePath}")
            fake.playlists = mutableListOf(FakePlexServer.Playlist("p-euro", "Euro"))
            fake.failSectionListing = true

            val job = sync(fixture, fake).sync(fixture.jobId)

            assertEquals(PlexJobStatus.Done, job.plex)
            assertTrue(fake.sectionListingCalls.isEmpty(), "Should not list the entire section when search matched")
            assertEquals(1, fake.addedPlaylistItems.size)
            assertEquals("p-euro", fake.addedPlaylistItems.first().first)
            assertTrue(job.plexReport?.playlistUpdated == true)
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `falls back to section listing when search misses the indexed title`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(
                plexUrl = fake.url(),
                plex = plexSettings(fake, Files.createTempDirectory("unused")),
                sourceKind = SourceKind.SpotifyTrack,
                playlistTitle = null,
                targetPlexPlaylist = PlexPlaylistTarget("p-euro", "Euro"),
            )
            fixture.settings.save(
                fixture.settings.load().copy(plex = plexSettings(fake, fixture.config.libraryDir)),
                null,
            )
            fake.indexedFiles = mutableListOf("/data/Music/${fixture.relativePath}")
            fake.searchTitles = mutableMapOf("/data/Music/${fixture.relativePath}" to "Different Tag Title")
            fake.playlists = mutableListOf(FakePlexServer.Playlist("p-euro", "Euro"))

            val job = sync(fixture, fake).sync(fixture.jobId)

            assertEquals(PlexJobStatus.Done, job.plex)
            assertEquals(1, fake.sectionListingCalls.size)
            assertEquals(1, fake.addedPlaylistItems.size)
            assertEquals("p-euro", fake.addedPlaylistItems.first().first)
            assertTrue(job.plexReport?.playlistUpdated == true)
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `playlists service lists non-smart audio playlists sorted by title`() = runTest {
        val fake = FakePlexServer()
        try {
            val fixture = fixture(fake.url(), plexSettings(fake, Files.createTempDirectory("unused")))
            fake.playlists = mutableListOf(
                FakePlexServer.Playlist("p-z", "Workout", itemKeys = mutableListOf("a", "b")),
                FakePlexServer.Playlist("p-a", "Chill"),
                FakePlexServer.Playlist("p-smart", "Recently Added", smart = true),
                FakePlexServer.Playlist("p-vid", "Movies", playlistType = "video"),
            )
            val service = PlexPlaylistsService(
                settingsStore = fixture.settings,
                secrets = fixture.secrets,
                createClient = { url, token -> PlexClient(HttpClient(CIO), url, token) },
            )

            val playlists = service.list()

            assertEquals(listOf("Chill", "Workout"), playlists.map { it.title })
            assertEquals(listOf(0, 2), playlists.map { it.trackCount })
        } finally {
            fake.stop()
        }
    }

    private fun connectionTest(fixture: Fixture) = PlexConnectionTest(
        settingsStore = fixture.settings,
        secrets = fixture.secrets,
        duplicates = fixture.duplicates,
        libraryDir = fixture.config.libraryDir,
        createClient = { url, token -> PlexClient(HttpClient(CIO), url, token) },
    )
}
