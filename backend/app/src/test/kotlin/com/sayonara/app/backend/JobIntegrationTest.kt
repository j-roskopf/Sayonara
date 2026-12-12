package com.sayonara.app.backend

import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.SkipReason
import com.sayonara.app.api.SourceInput
import com.sayonara.app.api.TrackState
import com.sayonara.app.backend.testing.FakeYtDlp
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.assertTrue
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import org.jaudiotagger.audio.mp3.MP3File
import org.jaudiotagger.tag.FieldKey
import io.ktor.client.HttpClient
import kotlinx.serialization.builtins.serializer

class JobIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    private val albumJson = """
        {"name":"Test Album","release_date":"2020-01-01",
         "images":[{"url":"https://example.test/art.png","width":1200,"height":1200}],
         "artists":[{"name":"Test Artist"}]}
    """.trimIndent()

    private val tracksJson = """
        {"items":[
          {"id":"s1","name":"Track One","type":"track","artists":[{"name":"Test Artist"}],"track_number":1,"disc_number":1,"duration_ms":200000,"is_local":false},
          {"id":"s2","name":"Track Two","type":"track","artists":[{"name":"Test Artist"}],"track_number":2,"disc_number":1,"duration_ms":201000,"is_local":false},
          {"id":"s3","name":"Track Three","type":"track","artists":[{"name":"Test Artist"}],"track_number":3,"disc_number":1,"duration_ms":202000,"is_local":false},
          {"id":"s4","name":"Track Four","type":"track","artists":[{"name":"Test Artist"}],"track_number":4,"disc_number":1,"duration_ms":203000,"is_local":false},
          {"id":"s5","name":"Track Five","type":"track","artists":[{"name":"Test Artist"}],"track_number":5,"disc_number":1,"duration_ms":204000,"is_local":false}
        ],"next":null}
    """.trimIndent()

    private val searchJson = FakeYtDlp.searchJson(
        FakeYtDlp.candidate("v1", "Test Artist - Track One", "Test Artist", 200),
        FakeYtDlp.candidate("v2", "Test Artist - Track Two", "Test Artist", 201),
        FakeYtDlp.candidate("v3", "Test Artist - Track Three", "Test Artist", 202),
        FakeYtDlp.candidate("v4", "Test Artist - Track Four", "Test Artist", 203),
        FakeYtDlp.candidate("v5", "Test Artist - Track Five", "Test Artist", 204),
    )

    private fun mockHttpClient() = HttpClient(MockEngine { request ->
        val url = request.url.toString()
        when {
            url.endsWith("/token") -> respond(
                """{"access_token":"token","expires_in":3600}""",
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
            url.contains("/albums/album1/tracks") -> respond(
                tracksJson,
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
            url.contains("/albums/album1") -> respond(
                albumJson,
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
            url.startsWith("https://example.test/art") -> respond(
                tinyPng,
                HttpStatusCode.OK,
                headersOf(HttpHeaders.ContentType, "image/png"),
            )
            else -> respond("not found", HttpStatusCode.NotFound)
        }
    }) {
        install(ContentNegotiation) { json(SayonaraJson) }
    }

    private val tinyPng: ByteArray = java.util.Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
    )

    private fun testEnvWithMock(root: Path): TestEnv {
        val fake = FakeYtDlp(root.resolve("fake")).search(searchJson)
        val library = Files.createDirectories(root.resolve("library"))
        val staging = Files.createDirectories(root.resolve("staging"))
        val configDir = Files.createDirectories(root.resolve("config"))
        val config = BackendConfig(
            libraryDir = library,
            stagingDir = staging,
            configDir = configDir,
            webDir = root.resolve("web"),
            apiToken = "test-token",
            ytDlpPath = fake.script.toString(),
            pipPath = FakeYtDlp.defaultPipScript().toString(),
            testMode = true,
            spotifyApiBase = "https://spotify.test/v1",
            listenBrainzApiBase = "https://listenbrainz.test/1",
            version = "test-version",
            processEnv = fake.env(),
            spotifyClientId = "client-id",
            spotifyClientSecret = "client-secret",
        )
        val services = createServices(config, httpClient = mockHttpClient(), validate = false)
        return TestEnv(root, config, fake, services)
    }

    @Test
    fun `five track album with duplicate and deselected track completes`() = testApplication {
        val env = testEnvWithMock(Files.createTempDirectory("sayonara-job-test"))
        application { sayonaraModule(env.services) }

        val albumFolder = Files.createDirectories(
            env.config.libraryDir.resolve("Test Artist/Test Album"),
        )
        Files.writeString(albumFolder.resolve("01 - Track One.mp3"), "already here")

        val resolve = client.post("/api/jobs/resolve") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"source":{"type":"text","value":"https://open.spotify.com/album/album1"},"template":"{artist}/{album}/{track:02} - {title}"}""")
        }
        assertEquals(HttpStatusCode.OK, resolve.status, resolve.bodyAsText())
        val draft = json.decodeFromString(JobDto.serializer(), resolve.bodyAsText())
        assertEquals(5, draft.tracks.size)
        assertEquals(JobState.Draft, draft.state)
        assertEquals(1, draft.tracks.count { it.duplicate !is com.sayonara.app.api.DuplicateStatus.None })
        assertEquals(
            "Test Artist/Test Album/01 - Track One.mp3",
            draft.tracks.first().plannedPath,
        )

        val selected = draft.tracks.filter { it.metadata.title != "Track Five" }.map { it.id }
        val start = client.post("/api/jobs/${draft.id}/start") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody(
                """
                {"selectedTrackIds":${json.encodeToString(kotlinx.serialization.builtins.ListSerializer(String.serializer()), selected)},
                 "template":"{artist}/{album}/{track:02} - {title}","quality":"v0","forceRedownload":false}
                """.trimIndent(),
            )
        }
        assertEquals(HttpStatusCode.OK, start.status, start.bodyAsText())

        var job = waitForTerminal(env, draft.id)
        assertEquals(JobState.Completed, job.state)
        assertEquals(3, job.counts.published)
        assertEquals(2, job.counts.skipped)
        assertEquals(
            1,
            job.tracks.count {
                val state = it.state
                state is TrackState.Skipped && state.reason == SkipReason.Duplicate
            },
        )
        assertEquals(
            1,
            job.tracks.count {
                val state = it.state
                state is TrackState.Skipped && state.reason == SkipReason.Deselected
            },
        )

        val mp3s = Files.walk(env.config.libraryDir).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".mp3") }.count()
        }
        assertEquals(4, mp3s)
        assertFalse(
            Files.walk(env.config.libraryDir).use { stream ->
                stream.anyMatch { it.fileName.toString().contains(".sayonara-part") }
            },
        )
        val stageDir = env.config.stagingDir.resolve(draft.id)
        assertTrue(!Files.exists(stageDir) || Files.list(stageDir).use { !it.findAny().isPresent })

        val maxConcurrency = env.fake.scenarioDir.resolve("max-concurrency.txt")
        if (Files.isRegularFile(maxConcurrency)) {
            val value = Files.readString(maxConcurrency).trim().toInt()
            assertTrue(value in 1..2, "concurrency was $value (expected at most 2)")
        }

        val publishedFile = env.config.libraryDir.resolve("Test Artist/Test Album/02 - Track Two.mp3")
        assertTrue(Files.isRegularFile(publishedFile))
        val audio = MP3File(publishedFile.toFile())
        val tag = audio.tag
        assertEquals("Track Two", tag.getFirst(FieldKey.TITLE))
        assertEquals("Test Artist", tag.getFirst(FieldKey.ARTIST))
        assertEquals("Test Album", tag.getFirst(FieldKey.ALBUM))
        assertEquals("2", tag.getFirst(FieldKey.TRACK))
        assertFalse(tag.getFields(FieldKey.COVER_ART).isEmpty())
    }

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.waitForTerminal(
        env: TestEnv,
        jobId: String,
    ): JobDto {
        val deadline = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < deadline) {
            val response = client.get("/api/jobs/$jobId") {
                header(HttpHeaders.Authorization, "Bearer test-token")
            }
            val job = json.decodeFromString(JobDto.serializer(), response.bodyAsText())
            if (job.state.isTerminal || job.state == JobState.AwaitingReview) return job
            delay(200)
        }
        error("Job did not finish in time")
    }

    @Test
    fun `a low score goes to review, then candidate 1 publishes it`() = testApplication {
        val env = testEnvWithMock(Files.createTempDirectory("sayonara-review-test"))
        env.fake.search(
            FakeYtDlp.searchJson(
                FakeYtDlp.candidate("low1", "Unrelated Song", "Nobody", 200, views = 10),
            ),
        )
        application { sayonaraModule(env.services) }

        val resolve = client.post("/api/jobs/resolve") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"source":{"type":"text","value":"https://open.spotify.com/album/album1"},"template":"{artist}/{album}/{track:02} - {title}"}""")
        }
        val draft = json.decodeFromString(JobDto.serializer(), resolve.bodyAsText())
        val trackId = draft.tracks.first().id
        val start = client.post("/api/jobs/${draft.id}/start") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"selectedTrackIds":["$trackId"],"template":"{artist}/{album}/{track:02} - {title}","quality":"v0","forceRedownload":false}""")
        }
        assertEquals(HttpStatusCode.OK, start.status, start.bodyAsText())

        val awaiting = waitForTerminal(env, draft.id)
        assertEquals(JobState.AwaitingReview, awaiting.state)
        val reviewTrack = awaiting.tracks.first { it.id == trackId }
        val state = reviewTrack.state
        assertTrue(state is TrackState.NeedsReview)
        assertTrue(reviewTrack.candidates.isNotEmpty())

        val choice = reviewTrack.candidates.first()
        val reviewed = client.post("/api/jobs/${draft.id}/tracks/$trackId/review") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"type":"candidate","videoId":"${choice.videoId}"}""")
        }
        assertEquals(HttpStatusCode.OK, reviewed.status, reviewed.bodyAsText())

        val done = waitForTerminal(env, draft.id)
        assertEquals(JobState.Completed, done.state)
        assertEquals(1, done.counts.published)
        assertTrue(done.tracks.first().state is TrackState.Published)
    }

    @Test
    fun `cancel mid-download leaves no file and no staging`() = testApplication {
        val env = testEnvWithMock(Files.createTempDirectory("sayonara-cancel-test"))
        env.fake.mode("slow")
        application { sayonaraModule(env.services) }

        val resolve = client.post("/api/jobs/resolve") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody("""{"source":{"type":"text","value":"https://open.spotify.com/album/album1"},"template":"{artist}/{album}/{track:02} - {title}"}""")
        }
        val draft = json.decodeFromString(JobDto.serializer(), resolve.bodyAsText())
        val selected = draft.tracks.map { it.id }
        client.post("/api/jobs/${draft.id}/start") {
            header(HttpHeaders.Authorization, "Bearer test-token")
            contentType(ContentType.Application.Json)
            setBody(
                """{"selectedTrackIds":${json.encodeToString(ListSerializer(String.serializer()), selected)},
                "template":"{artist}/{album}/{track:02} - {title}","quality":"v0","forceRedownload":false}""",
            )
        }

        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            val job = json.decodeFromString(
                JobDto.serializer(),
                client.get("/api/jobs/${draft.id}") {
                    header(HttpHeaders.Authorization, "Bearer test-token")
                }.bodyAsText(),
            )
            if (job.tracks.any { it.state is TrackState.Downloading }) break
            delay(100)
        }

        val cancelled = client.post("/api/jobs/${draft.id}/cancel") {
            header(HttpHeaders.Authorization, "Bearer test-token")
        }
        assertEquals(HttpStatusCode.OK, cancelled.status)
        val job = json.decodeFromString(JobDto.serializer(), cancelled.bodyAsText())
        assertEquals(JobState.Cancelled, job.state)
        assertEquals(0, job.counts.published)

        assertEquals(
            0L,
            Files.walk(env.config.libraryDir).use { stream ->
                stream.filter { it.fileName.toString().endsWith(".mp3") }.count()
            },
        )
        val stageDir = env.config.stagingDir.resolve(draft.id)
        assertTrue(!Files.exists(stageDir) || Files.list(stageDir).use { !it.findAny().isPresent })

        val maxConcurrency = env.fake.scenarioDir.resolve("max-concurrency.txt")
        if (Files.isRegularFile(maxConcurrency)) {
            val value = Files.readString(maxConcurrency).trim().toInt()
            assertTrue(value in 1..2, "concurrency was $value (expected at most 2)")
        }
    }
}
