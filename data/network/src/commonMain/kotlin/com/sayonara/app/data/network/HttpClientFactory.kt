package com.sayonara.app.data.network

import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.platform.platformHttpClientEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.serialization.kotlinx.json.json

fun createSayonaraHttpClient(
    tokenProvider: suspend () -> String?,
    onUnauthorized: () -> Unit = {},
    engine: HttpClientEngine = platformHttpClientEngine(),
): HttpClient = HttpClient(engine) {
    install(ContentNegotiation) {
        json(SayonaraJson)
    }
    install(HttpTimeout) {
        requestTimeoutMillis = 30_000
        connectTimeoutMillis = 10_000
        socketTimeoutMillis = 60_000
    }
    install(SSE)
    install(
        io.ktor.client.plugins.api.createClientPlugin("SayonaraAuth") {
            onRequest { request, _ ->
                val token = tokenProvider()
                if (!token.isNullOrBlank()) {
                    request.headers.append(HttpHeaders.Authorization, "Bearer $token")
                }
            }
            onResponse { response ->
                if (response.status.value == 401) {
                    onUnauthorized()
                }
            }
        },
    )
}

fun HttpClient.configureLongRequest(timeoutMillis: Long = 6 * 60 * 1000L) {
    // Ktor's per-request timeout is applied by callers that need it.
}
