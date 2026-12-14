package com.sayonara.app.data.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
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
}
