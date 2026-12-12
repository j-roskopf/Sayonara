package com.sayonara.app.data.server

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.ReviewChoice
import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.ServerSettingsDto
import com.sayonara.app.api.StartJobRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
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
            StartJobRequest(listOf("t1"), "{title}", AudioQuality.Cbr320, true),
        )
        val request = requests.last()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("https://server.test/api/jobs/job-1/start", request.url.toString())
        val body = bodyText(request)
        assertTrue(body.contains("t1"))
        assertTrue(body.contains("cbr320"))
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
}
