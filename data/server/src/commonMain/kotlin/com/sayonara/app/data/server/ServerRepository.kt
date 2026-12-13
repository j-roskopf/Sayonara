package com.sayonara.app.data.server

import com.sayonara.app.api.Health
import com.sayonara.app.api.ServerInfo
import com.sayonara.app.data.settings.ServerConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ConnectionTestResult(
    val health: Health?,
    val info: ServerInfo?,
    val error: String? = null,
)

class ServerRepository(
    private val api: SayonaraApi,
    private val config: ServerConfig,
) {
    private val _info = MutableStateFlow<ServerInfo?>(null)
    val info: StateFlow<ServerInfo?> = _info.asStateFlow()

    suspend fun health(): Health = api.health()

    suspend fun loadInfo(): ServerInfo? = runCatching { api.serverInfo() }
        .onSuccess { _info.value = it }
        .getOrNull()

    suspend fun testConnection(serverUrl: String, token: String): ConnectionTestResult {
        val previousUrl = config.serverUrl.value
        val previousToken = config.token.value
        return try {
            config.save(serverUrl, token)
            val health = api.health()
            val info = api.serverInfo()
            _info.value = info
            ConnectionTestResult(health, info)
        } catch (error: SayonaraApiException) {
            restore(previousUrl, previousToken)
            ConnectionTestResult(
                health = null,
                info = null,
                error = error.error.message + (error.error.details["hint"]?.let { " $it" } ?: ""),
            )
        } catch (error: Throwable) {
            restore(previousUrl, previousToken)
            ConnectionTestResult(null, null, error.message ?: "Could not reach the server.")
        }
    }

    private suspend fun restore(url: String?, token: String?) {
        if (url.isNullOrBlank()) {
            config.disconnect()
        } else {
            config.save(url, token)
        }
    }

    suspend fun disconnect() {
        config.disconnect()
        _info.value = null
    }
}
