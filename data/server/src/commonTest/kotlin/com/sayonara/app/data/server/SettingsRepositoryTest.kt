package com.sayonara.app.data.server

import com.sayonara.app.api.YtDlpUpdateResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class SettingsRepositoryTest {
    @Test
    fun `a malformed secret response is reported instead of crashing`() = runTest {
        val client = HttpClient(
            MockEngine {
                respond(
                    content = "",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val repository = SettingsRepository(SayonaraApi(client) { "https://server.test" })

        assertFalse(repository.setSecret("plex.url", "http://plex.local:32400"))
        assertNotNull(repository.error.value)
    }

    @Test
    fun `updateYtDlp reports malformed and timeout errors without crashing`() = runTest {
        val malformedClient = HttpClient(
            MockEngine {
                respond(
                    content = "not json",
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            },
        )
        val malformedRepo = SettingsRepository(SayonaraApi(malformedClient) { "https://server.test" })
        assertNull(malformedRepo.updateYtDlp(force = true))
        assertNotNull(malformedRepo.error.value)

        val timeoutClient = HttpClient(
            MockEngine {
                throw HttpRequestTimeoutException("https://server.test/api/ytdlp/update", 1000L)
            },
        )
        val timeoutRepo = SettingsRepository(SayonaraApi(timeoutClient) { "https://server.test" })
        assertNull(timeoutRepo.updateYtDlp(force = true))
        assertTrue(timeoutRepo.error.value?.text?.contains("timed out", ignoreCase = true) == true)
    }

    @Test
    fun `updateYtDlp updates status and clears prior error on success`() = runTest {
        var call = 0
        val client = HttpClient(
            MockEngine {
                call += 1
                if (call == 1) {
                    respond(
                        content = """{"code":"jobs_running","message":"A job is running."}""",
                        status = HttpStatusCode.Conflict,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                } else {
                    respond(
                        content = """{"version":"2026.12.16","lastCheckAt":"2026-12-16T22:00:00Z","lastResult":{"type":"up_to_date"},"updating":false}""",
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }
            },
        )
        val repository = SettingsRepository(SayonaraApi(client) { "https://server.test" })
        assertNull(repository.updateYtDlp(force = false))
        assertEquals("A job is running.", repository.error.value?.text)

        val status = repository.updateYtDlp(force = true)
        assertNotNull(status)
        assertEquals("2026.12.16", status.version)
        assertEquals(YtDlpUpdateResult.UpToDate, status.lastResult)
        assertNull(repository.error.value)
    }
}
