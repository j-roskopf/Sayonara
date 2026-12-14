package com.sayonara.app.backend.sources

import com.sayonara.app.api.SourceKind
import com.sayonara.app.backend.ApiException
import com.sayonara.app.backend.BackendConfig
import com.sayonara.app.backend.DatabaseFactory
import com.sayonara.app.backend.SayonaraDb
import com.sayonara.app.backend.testing.FakeYtDlp
import com.sayonara.app.backend.ytdlp.ProcessYtDlp
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class CsvReaderTest {
    @Test
    fun `parses BOM, optional columns and the disc fix`() {
        val csv = "\uFEFFTrack Name,Album Name,Artist Name(s),Track Number,Disc Number,Release Date,Album Image URL\n" +
            "One,Album,Artist One,1,2,2020-05-01,https://example.test/1.jpg\n" +
            "Two,Album,Artist Two,,3,2019,,\n" +
            ",Album,Nobody,1,1,2020,\n" +
            "Three,Album,,1,1,2020,\n"
        val tracks = CsvReader.read(csv)
        assertEquals(2, tracks.size)
        assertEquals(1, tracks[0].trackNumber)
        assertEquals(2, tracks[0].discNumber)
        assertEquals(2020, tracks[0].year)
        assertEquals("https://example.test/1.jpg", tracks[0].artworkUrl)
        assertNull(tracks[1].trackNumber)
        assertEquals(3, tracks[1].discNumber)
        assertEquals(2019, tracks[1].year)
    }

    @Test
    fun `missing required columns is a typed error naming them`() {
        val error = assertFailsWith<ApiException> {
            CsvReader.read("Track Name,Artist Name(s)\nOne,Artist\n")
        }
        assertEquals("csv_invalid", error.code)
        assertTrue(error.message.contains("Album Name"))
    }

    @Test
    fun `quoted commas and newlines survive`() {
        val csv = "Track Name,Album Name,Artist Name(s)\n\"One, Two\",\"Album\nLine\",\"A, B\"\n"
        val tracks = CsvReader.read(csv)
        assertEquals("One, Two", tracks.first().title)
        assertEquals("A, B", tracks.first().artists)
    }

    @Test
    fun `uploads expire after 24 hours and enforce 5 MB`() {
        var now = Instant.parse("2026-12-12T00:00:00Z")
        val config = BackendConfig(
            libraryDir = Files.createTempDirectory("lib"),
            stagingDir = Files.createTempDirectory("stage"),
            configDir = Files.createTempDirectory("cfg"),
            testMode = true,
        )
        val db = SayonaraDb(DatabaseFactory(config).openInMemory())
        val service = CsvUploadService(config, db) { now }
        val upload = service.upload("export.csv", "Track Name,Album Name,Artist Name(s)\nOne,Album,Artist\n".toByteArray())
        assertEquals(1, upload.rowCount)
        assertEquals(SourceKind.SpotifyCsv, service.resolve(upload.uploadId).kind)

        now = now.plusSeconds(25 * 60 * 60)
        val expired = assertFailsWith<ApiException> { service.resolve(upload.uploadId) }
        assertEquals("upload_expired", expired.code)

        val tooBig = assertFailsWith<ApiException> {
            service.upload("big.csv", ByteArray(5 * 1024 * 1024 + 1))
        }
        assertEquals("csv_invalid", tooBig.code)
    }
}

class SpotifyReaderTest {
    private fun client(handler: io.ktor.client.engine.mock.MockRequestHandler) = HttpClient(MockEngine(handler))

    private val tokenJson = """{"access_token":"token","expires_in":3600}"""
    private val albumJson = """
        {"name":"Test Album","release_date":"2020-02-03",
         "images":[{"url":"https://example.test/small.jpg","width":64,"height":64},
                   {"url":"https://example.test/large.jpg","width":640,"height":640}],
         "artists":[{"name":"Album Artist"}]}
    """.trimIndent()
    private val tracksJson = """
        {"items":[
          {"id":"s1","name":"One","type":"track","artists":[{"name":"Track Artist"}],"track_number":1,"disc_number":2,"duration_ms":200000,"is_local":false},
          {"id":"s2","name":"Local","type":"track","artists":[{"name":"X"}],"track_number":2,"disc_number":1,"is_local":true}
        ],"next":null}
    """.trimIndent()

    private fun spotify(handler: io.ktor.client.engine.mock.MockRequestHandler) = SpotifyClient(
        httpClient = client(handler),
        apiBase = "https://spotify.test/v1",
        tokenUrl = "https://spotify.test/token",
        credentials = { "id" to "secret" },
    )

    @Test
    fun `album mapping includes disc number and album artist`() = runTest {
        val spotify = spotify { request ->
            when {
                request.url.toString().endsWith("/token") -> respond(tokenJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                request.url.toString().contains("/tracks") -> respond(tracksJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                else -> respond(albumJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        val resolved = spotify.resolve(SourceKind.SpotifyAlbum, "a1")
        assertEquals("Test Album", resolved.title)
        assertEquals(1, resolved.tracks.size)
        val track = resolved.tracks.first()
        assertEquals("Album Artist", track.albumArtist)
        assertEquals(2, track.discNumber)
        assertEquals(1, track.trackNumber)
        assertEquals("https://example.test/large.jpg", track.artworkUrl)
        assertEquals(2020, track.year)
    }

    @Test
    fun `missing credentials is the typed error`() = runTest {
        val spotify = SpotifyClient(
            httpClient = client { error("should not be called") },
            apiBase = "https://spotify.test/v1",
            tokenUrl = "https://spotify.test/token",
            credentials = { null to null },
        )
        val error = assertFailsWith<ApiException> { spotify.resolve(SourceKind.SpotifyTrack, "x") }
        assertEquals("spotify_credentials_missing", error.code)
    }

    @Test
    fun `spotify errors are mapped with the service message`() = runTest {
        val spotify = spotify { request ->
            if (request.url.toString().endsWith("/token")) {
                respond(tokenJson, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            } else {
                respond(
                    """{"error":{"status":404,"message":"non existing id"}}""",
                    HttpStatusCode.NotFound,
                    headersOf(HttpHeaders.ContentType, "application/json"),
                )
            }
        }
        val error = assertFailsWith<ApiException> { spotify.resolve(SourceKind.SpotifyTrack, "x") }
        assertEquals("spotify_error", error.code)
        assertTrue(error.message.contains("non existing id"))
    }
}

class ListenBrainzReaderTest {
    private fun client(body: String) = HttpClient(MockEngine {
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
    })

    private val playlist = """
      {"playlist":{
        "title":"Weekly Jams",
        "date":"2026-05-05T00:00:00Z",
        "extension":{"https://musicbrainz.org/doc/jspf#playlist":{"additional_metadata":{"algorithm_metadata":{"source_patch":"weekly-exploration"}}}},
        "track":[{
          "title":"Song",
          "creator":"Fallback",
          "identifier":"https://musicbrainz.org/recording/12345678-1234-1234-1234-123456789abc",
          "duration":210000,
          "album":"Real Album",
          "extension":{"https://musicbrainz.org/doc/jspf#track":{"additional_metadata":{
            "artists":[{"artist_credit_name":"Artist One","join_phrase":" & "},{"artist_credit_name":"Artist Two","join_phrase":""}],
            "caa_release_mbid":"rel","caa_id":"42"
          }}}
        }]
      }}
    """.trimIndent()

    @Test
    fun `maps weekly playlist title, credits, art and recording mbid`() = runTest {
        val client = ListenBrainzClient(client(playlist), "https://lb.test/1", "Sayonara/test")
        val resolved = client.resolvePlaylist("mbid")
        assertEquals("Weekly Playlist 2026-05-05", resolved.playlistTitle)
        val track = resolved.tracks.single()
        assertEquals("Artist One & Artist Two", track.artists)
        assertEquals("https://coverartarchive.org/release/rel/42.jpg", track.artworkUrl)
        assertEquals("12345678-1234-1234-1234-123456789abc", track.externalIds.recordingMbid)
        assertEquals(210000, track.durationMs)
    }

    @Test
    fun `createdfor selects only the newest weekly playlist`() {
        val client = ListenBrainzClient(client("""{}"""), "https://lb.test/1", "Sayonara/test")
        val summaries = listOf(
            ListenBrainzClient.PlaylistSummary("a", "A", "Weekly Playlist 2026-05-01", "weekly-exploration", "2026-05-01"),
            ListenBrainzClient.PlaylistSummary("b", "B", "Weekly Playlist 2026-05-05", "weekly-exploration", "2026-05-05"),
            ListenBrainzClient.PlaylistSummary("c", "C", "Other", "other", "2026-06-01"),
        )
        assertEquals(listOf("b"), client.selectCurrentWeekly(summaries).map { it.mbid })
    }
}

class YouTubeMusicReaderTest {
    @Test
    fun `maps flat playlist entries, strips Topic and keeps source urls`() = runTest {
        val fake = FakeYtDlp(Files.createTempDirectory("fake-ytm"))
            .flatPlaylistMetadata(FakeYtDlp.FLAT_PLAYLIST_METADATA)
        val ytDlp = ProcessYtDlp(
            config = BackendConfig(
                libraryDir = Files.createTempDirectory("lib"),
                stagingDir = Files.createTempDirectory("stage"),
                configDir = Files.createTempDirectory("cfg"),
                ytDlpPath = fake.script.toString(),
                testMode = true,
                processEnv = fake.env(),
            ),
            cookiesFile = { null },
        )
        val resolved = YouTubeMusicReader(ytDlp).resolvePlaylist("PL1")
        assertEquals(SourceKind.YouTubeMusicPlaylist, resolved.kind)
        assertEquals("Test Album", resolved.title)
        assertEquals(2, resolved.tracks.size)
        assertEquals("Test Artist", resolved.tracks[0].artists)
        assertEquals("Test Album", resolved.tracks[0].album)
        assertEquals(1, resolved.tracks[0].trackNumber)
        assertEquals(2, resolved.tracks[1].trackNumber)
        assertEquals("https://music.youtube.com/watch?v=yt1", resolved.tracks[0].sourceUrl)
        assertEquals("yt1", resolved.tracks[0].externalIds.youtubeVideoId)
    }
}
