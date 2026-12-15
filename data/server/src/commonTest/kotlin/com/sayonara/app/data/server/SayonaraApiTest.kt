package com.sayonara.app.data.server

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.BulkDeleteJobsRequest
import com.sayonara.app.api.CreateJobRequest
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.PlexPlaylistDto
import com.sayonara.app.api.PlexPlaylistTarget
import com.sayonara.app.api.ReviewChoice
import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.ServerSettingsDto
import com.sayonara.app.api.SourceInput
import com.sayonara.app.api.StartJobRequest
import com.sayonara.app.data.network.LongRequestTimeoutMillis
import com.sayonara.app.data.network.YtDlpUpdateTimeoutMillis
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class SayonaraApiTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun api(responseBody: String, status: HttpStatusCode = HttpStatusCode.OK): SayonaraApi {
        val client = HttpClient(MockEngine { request ->
            requests += request
            respond(
                content = ByteReadChannel(responseBody),
                status = status,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }) {
            install(io.ktor.client.plugins.contentnegotiation.ContentNegotiation) {
                json(SayonaraJson)
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 60_000
            }
        }
        return SayonaraApi(client) { "https://server.test" }
    }

    private suspend fun bodyText(request: HttpRequestData): String {
        val body = request.body
        return when (body) {
            is io.ktor.http.content.OutgoingContent.ByteArrayContent -> body.bytes().decodeToString()
            is io.ktor.http.content.OutgoingContent.ReadChannelContent ->
                body.readFrom().readRemaining().readByteArray().decodeToString()
            is io.ktor.http.content.OutgoingContent.NoContent -> ""
            else -> body.toString()
        }
    }

    private val jobJson = """
        {"id":"job-1","state":"draft","source":{"kind":"spotifyAlbum","title":"Album","input":"x"},
         "template":"{artist}/{album}/{title}","quality":"v0","forceRedownload":false,
         "counts":{"total":0,"pending":0,"matching":0,"needsReview":0,"downloading":0,"tagging":0,"publishing":0,"published":0,"skipped":0,"failed":0,"cancelled":0},
         "plex":{"type":"not_configured"},"createdAt":"2026-12-12T00:00:00Z","updatedAt":"2026-12-12T00:00:00Z","tracks":[]}
    """.trimIndent()

    @Test
    fun `getJob uses the right path and decodes the body`() = runTest {
        val job = api(jobJson).getJob("job-1")
        assertEquals("job-1", job.id)
        assertEquals("https://server.test/api/jobs/job-1", requests.last().url.toString())
        assertEquals(HttpMethod.Get, requests.last().method)
    }

    @Test
    fun `startJob posts a StartJobRequest`() = runTest {
        api(jobJson).startJob(
            "job-1",
            StartJobRequest(
                selectedTrackIds = listOf("t1"),
                template = "{title}",
                quality = AudioQuality.Cbr320,
                forceRedownload = true,
                plexPlaylist = PlexPlaylistTarget("pl-1", "Favorites"),
            ),
        )
        val request = requests.last()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://server.test/api/jobs/job-1/start", request.url.toString())
        val body = bodyText(request)
        assertTrue(body.contains("t1"))
        assertTrue(body.contains("cbr320"))
        assertTrue(body.contains("Favorites"))
    }

    @Test
    fun `plexPlaylists decodes the playlist list`() = runTest {
        val playlists = api("""[{"ratingKey":"10","title":"Road Trip","trackCount":5}]""").plexPlaylists()
        assertEquals(listOf(PlexPlaylistDto("10", "Road Trip", 5)), playlists)
        assertEquals("https://server.test/api/plex/playlists", requests.last().url.toString())
        assertEquals(HttpMethod.Get, requests.last().method)
    }

    @Test
    fun `review posts the sealed choice discriminator`() = runTest {
        val trackJson = """
            {"id":"track-1","index":0,"selected":true,
             "metadata":{"title":"T","artists":"A"},
             "plannedPath":"A/T.mp3","duplicate":{"type":"none"},"state":{"type":"pending"},
             "candidates":[],"warnings":[]}
        """.trimIndent()
        api(trackJson).review("job-1", "track-1", ReviewChoice.Url("https://youtu.be/abc"))
        val body = bodyText(requests.last())
        assertTrue(body.contains("\"type\":\"url\""))
        assertTrue(body.contains("youtu.be/abc"))
    }

    @Test
    fun `settings send If-Match and return the server copy`() = runTest {
        val settings = ServerSettingsDto(version = 4)
        api(SayonaraJson.encodeToString(ServerSettingsDto.serializer(), settings))
            .updateSettings(settings, "\"3\"")
        assertEquals("\"3\"", requests.last().headers[HttpHeaders.IfMatch])
    }

    @Test
    fun `errors are decoded into ApiError`() = runTest {
        val error = api(
            """{"code":"jobs_running","message":"A job is running."}""",
            HttpStatusCode.Conflict,
        ).let { api ->
            assertFailsWith<SayonaraApiException> { api.updateYtDlp(force = false) }
        }
        assertEquals("jobs_running", error.error.code)
        assertEquals(409, error.status)
    }

    @Test
    fun `page decoding keeps the cursor`() = runTest {
        val page = api(
            """{"items":[$jobJson],"nextCursor":"50"}""",
        ).listJobs(limit = 50)
        assertEquals(1, page.items.size)
        assertEquals("50", page.nextCursor)
    }

    @Test
    fun `long running endpoints override the default 30s client timeout`() = runTest {
        val resolveApi = api(jobJson)
        resolveApi.resolve(SourceInput.Text("https://music.youtube.com/playlist?list=OLAK5uy_test"), null)
        val resolveTimeout = requests.last().getCapabilityOrNull(HttpTimeoutCapability)
        assertEquals(LongRequestTimeoutMillis, resolveTimeout?.requestTimeoutMillis)
        assertEquals(LongRequestTimeoutMillis, resolveTimeout?.socketTimeoutMillis)

        resolveApi.createJob(CreateJobRequest(SourceInput.Text("spotify:album:1"), autoStart = true))
        val createTimeout = requests.last().getCapabilityOrNull(HttpTimeoutCapability)
        assertEquals(LongRequestTimeoutMillis, createTimeout?.requestTimeoutMillis)
        assertEquals(LongRequestTimeoutMillis, createTimeout?.socketTimeoutMillis)

        resolveApi.plexSync("job-1")
        val plexTimeout = requests.last().getCapabilityOrNull(HttpTimeoutCapability)
        assertEquals(LongRequestTimeoutMillis, plexTimeout?.requestTimeoutMillis)
        assertEquals(LongRequestTimeoutMillis, plexTimeout?.socketTimeoutMillis)

        api("""{"version":"2026.12.13","updating":false}""").updateYtDlp(force = false)
        val updateTimeout = requests.last().getCapabilityOrNull(HttpTimeoutCapability)
        assertEquals(YtDlpUpdateTimeoutMillis, updateTimeout?.requestTimeoutMillis)
        assertEquals(YtDlpUpdateTimeoutMillis, updateTimeout?.socketTimeoutMillis)

        resolveApi.getJob("job-1")
        val getJobTimeout = requests.last().getCapabilityOrNull(HttpTimeoutCapability)
        assertEquals(30_000L, getJobTimeout?.requestTimeoutMillis)
    }

    @Test
    fun `resumeJob and bulkDeleteJobs hit the right endpoints`() = runTest {
        api(jobJson).resumeJob("job-1")
        assertEquals(HttpMethod.Post, requests.last().method)
        assertEquals("https://server.test/api/jobs/job-1/resume", requests.last().url.toString())

        val result = api("""{"deletedIds":["job-1","job-2"]}""").bulkDeleteJobs(
            BulkDeleteJobsRequest(ids = listOf("job-1", "job-2"), states = listOf(JobState.Cancelled)),
        )
        assertEquals(listOf("job-1", "job-2"), result.deletedIds)
        assertEquals(HttpMethod.Post, requests.last().method)
        assertEquals("https://server.test/api/jobs/bulk-delete", requests.last().url.toString())
        val body = bodyText(requests.last())
        assertTrue(body.contains("job-1"))
        assertTrue(body.contains("cancelled"))
    }
}
