package com.sayonara.app.backend

import com.sayonara.app.api.YtDlpStatus
import io.ktor.client.HttpClient
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.calllogging.processingTimeMillis
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import org.slf4j.LoggerFactory

interface SayonaraBackendFeature {
    fun install(application: Application, environment: SayonaraBackendEnvironment)
}

data class SayonaraBackendEnvironment(
    val config: BackendConfig,
    val db: SayonaraDb,
    val settings: SettingsStore,
    val secrets: SecretsStore,
    val tokens: ApiTokenProvider,
    val events: ServerEventBus,
    val serverInfo: ServerInfoProvider,
    val httpClient: HttpClient,
    val ytDlpStatus: () -> YtDlpStatus,
)

fun Application.installCallLogging() {
    install(CallLogging) {
        format { call ->
            val method = call.request.httpMethod.value
            val path = call.request.path()
            val status = call.response.status()?.value ?: 0
            val duration = call.processingTimeMillis()
            "$method $path -> $status ${duration}ms"
        }
        filter { call ->
            // Never log the token query parameter; path() excludes the query string.
            call.request.path().isNotEmpty()
        }
    }
    LoggerFactory.getLogger("com.sayonara.app.backend.Requests")
}
