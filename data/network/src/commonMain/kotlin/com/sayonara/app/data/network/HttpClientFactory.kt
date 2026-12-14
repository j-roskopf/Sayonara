package com.sayonara.app.data.network

import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.platform.platformHttpClientEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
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

fun createPublicHttpClient(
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
}

const val LongRequestTimeoutMillis: Long = 6 * 60 * 1000L
const val CsvUploadTimeoutMillis: Long = 2 * 60 * 1000L
const val YtDlpUpdateTimeoutMillis: Long = 11 * 60 * 1000L

// A connection test makes several sequential calls to the remote service, each with its own
// 30s budget on the backend, so it has to outlast the backend's worst case rather than the
// default 30s or the client gives up before any report comes back.
const val ConnectionTestTimeoutMillis: Long = 3 * 60 * 1000L

fun HttpRequestBuilder.applyLongRequestTimeout(timeoutMillis: Long = LongRequestTimeoutMillis) {
    timeout {
        requestTimeoutMillis = timeoutMillis
        socketTimeoutMillis = timeoutMillis
    }
}
