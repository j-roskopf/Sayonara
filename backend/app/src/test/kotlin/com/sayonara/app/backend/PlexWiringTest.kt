package com.sayonara.app.backend

import com.sayonara.app.api.PlexPlaylistDto
import com.sayonara.app.api.PlexSettings
import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.SecretKeys
import com.sayonara.app.backend.testing.FakePlexServer
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer

/**
 * The Plex client is wired with its own HTTP client on purpose: the shared one negotiates JSON,
 * which makes Plex answer with JSON and every XML parse fail.
 */
class PlexWiringTest {
    @Test
    fun `the connection test asks plex for xml`() = runBlocking {
        val env = testEnv(Files.createTempDirectory("sayonara-plex-wiring"))
        val fake = FakePlexServer()
        try {
            env.services.secrets.set(SecretKeys.PlexUrl, fake.url())
            env.services.secrets.set(SecretKeys.PlexToken, "token")
            env.services.settings.save(
                env.services.settings.load().copy(
                    plex = PlexSettings(enabled = true, sectionId = "1"),
                ),
                null,
            )

            val report = env.services.plexTest.run()

            assertEquals(emptyList(), fake.jsonRequests, "Plex was asked for JSON")
            assertTrue(report.passed, report.checks.toString())
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `GET plex playlists returns audio playlists over xml`() = testApplication {
        val env = testEnv(Files.createTempDirectory("sayonara-plex-playlists"))
        val fake = FakePlexServer()
        try {
            env.services.secrets.set(SecretKeys.PlexUrl, fake.url())
            env.services.secrets.set(SecretKeys.PlexToken, "token")
            env.services.settings.save(
                env.services.settings.load().copy(
                    plex = PlexSettings(enabled = true, sectionId = "1"),
                ),
                null,
            )
            fake.playlists = mutableListOf(
                FakePlexServer.Playlist("pl-2", "Road Trip", itemKeys = mutableListOf("k1", "k2")),
                FakePlexServer.Playlist("pl-1", "Favorites"),
                FakePlexServer.Playlist("pl-smart", "Smart Mix", smart = true),
            )
            application { sayonaraModule(env.services) }

            val response = client.get("/api/plex/playlists") {
                header(HttpHeaders.Authorization, "Bearer test-token")
            }

            assertEquals(HttpStatusCode.OK, response.status)
            assertEquals(emptyList(), fake.jsonRequests, "Plex was asked for JSON")
            val playlists = SayonaraJson.decodeFromString(
                ListSerializer(PlexPlaylistDto.serializer()),
                response.bodyAsText(),
            )
            assertEquals(
                listOf(
                    PlexPlaylistDto("pl-1", "Favorites", 0),
                    PlexPlaylistDto("pl-2", "Road Trip", 2),
                ),
                playlists,
            )
        } finally {
            fake.stop()
        }
    }

    @Test
    fun `migrates a v1 database to v2 preserving existing jobs`() {
        val root = Files.createTempDirectory("sayonara-db-migration")
        val configDir = root.resolve("config")
        Files.createDirectories(configDir)
        val dbFile = configDir.resolve("sayonara.db")
        val url = "jdbc:sqlite:${dbFile.toAbsolutePath()}"

        // Seed a v1 schema database without the plex_playlist column.
        java.sql.DriverManager.getConnection(url).use { conn ->
            conn.createStatement().use { stmt ->
                stmt.execute(
                    """
                    CREATE TABLE jobs (
                      id TEXT PRIMARY KEY, state TEXT NOT NULL, source_kind TEXT NOT NULL, source_input TEXT NOT NULL,
                      source_title TEXT, playlist_title TEXT, template TEXT NOT NULL, quality TEXT NOT NULL,
                      force_redownload INTEGER NOT NULL DEFAULT 0, plex_status TEXT NOT NULL, plex_report TEXT,
                      error TEXT, created_at TEXT NOT NULL, updated_at TEXT NOT NULL, expires_at TEXT
                    )
                    """.trimIndent(),
                )
                stmt.execute(
                    """
                    CREATE TABLE job_tracks (
                      id TEXT PRIMARY KEY, job_id TEXT NOT NULL REFERENCES jobs(id) ON DELETE CASCADE,
                      idx INTEGER NOT NULL, selected INTEGER NOT NULL, metadata TEXT NOT NULL,
                      planned_path TEXT NOT NULL, duplicate TEXT NOT NULL, state TEXT NOT NULL,
                      `match` TEXT, candidates TEXT, warnings TEXT, attempts INTEGER NOT NULL DEFAULT 0, updated_at TEXT NOT NULL
                    )
                    """.trimIndent(),
                )
                stmt.execute(
                    """
                    INSERT INTO jobs(id, state, source_kind, source_input, source_title, playlist_title, template, quality,
                      force_redownload, plex_status, plex_report, error, created_at, updated_at, expires_at)
                    VALUES ('legacy-job', 'Completed', 'SpotifyTrack', 'spotify:track:1', 'Old Track', NULL,
                      '{artist}/{album}/{title}', 'V0', 0, '{"type":"done"}', NULL, NULL,
                      '2026-12-12T00:00:00Z', '2026-12-12T00:00:00Z', NULL)
                    """.trimIndent(),
                )
                stmt.execute("PRAGMA user_version = 1")
            }
        }

        val config = BackendConfig(
            libraryDir = Files.createDirectories(root.resolve("library")),
            stagingDir = Files.createDirectories(root.resolve("staging")),
            configDir = configDir,
            testMode = true,
        )
        val db = SayonaraDb(DatabaseFactory(config).open())
        val store = com.sayonara.app.backend.jobs.JobStore(db)

        val migrated = store.get("legacy-job")
        assertEquals("legacy-job", migrated?.id)
        assertEquals("Old Track", migrated?.source?.title)
        assertEquals(null, migrated?.plexPlaylist)
    }
}
