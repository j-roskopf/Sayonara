package com.sayonara.app.data.network

import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.ServerEvent
import com.sayonara.app.domain.ConnectionState
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.sse.sse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Live events with reconnects and a polling fallback. The stream resumes with the last seq it
 * saw, so the server can replay from its buffer or the events table.
 */
class ServerEventStream(
    private val client: HttpClient,
    private val scope: CoroutineScope,
    private val serverUrl: suspend () -> String?,
    private val token: suspend () -> String?,
    private val poll: suspend () -> Unit,
) {
    private val _events = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 256)
    val events: SharedFlow<ServerEvent> = _events.asSharedFlow()

    private val _connection = MutableStateFlow(ConnectionState.Connected)
    val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    private var lastSeq: Long = 0
    private var streamJob: Job? = null
    private var pollingJob: Job? = null

    fun start() {
        if (streamJob?.isActive == true) return
        streamJob = scope.launch { loop() }
    }

    fun stop() {
        streamJob?.cancel()
        pollingJob?.cancel()
        streamJob = null
        pollingJob = null
    }

    fun reset() {
        stop()
        lastSeq = 0
    }

    private suspend fun loop() {
        var failures = 0
        while (scope.isActive) {
            val base = serverUrl()?.trimEnd('/')
            if (base.isNullOrBlank()) {
                _connection.value = ConnectionState.Offline
                delay(1_000)
                continue
            }
            try {
                _connection.value = if (failures == 0) ConnectionState.Connected else ConnectionState.Reconnecting
                val accessToken = token()
                val url = buildString {
                    append(base)
                    append("/api/events?since=")
                    append(lastSeq)
                    if (!accessToken.isNullOrBlank()) {
                        append("&access_token=")
                        append(accessToken)
                    }
                }
                client.sse(
                    urlString = url,
                    request = {
                        // SSE is intentionally long-lived, so disable the whole-request timeout.
                        // The server sends a heartbeat every 15 s, so a 60 s socket timeout keeps
                        // healthy idle streams alive while still recovering dead mobile sockets.
                        timeout {
                            requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                            socketTimeoutMillis = 60_000L
                        }
                    },
                ) {
                    failures = 0
                    pollingJob?.cancel()
                    pollingJob = null
                    _connection.value = ConnectionState.Connected
                    incoming.collect { event ->
                        failures = 0
                        pollingJob?.cancel()
                        pollingJob = null
                        _connection.value = ConnectionState.Connected
                        val data = event.data ?: return@collect
                        if (event.event == "heartbeat") return@collect
                        val parsed = runCatching {
                            SayonaraJson.decodeFromString(ServerEvent.serializer(), data)
                        }.getOrNull() ?: return@collect
                        if (parsed.seq > lastSeq) lastSeq = parsed.seq
                        _events.emit(parsed)
                    }
                }
                failures = 0
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                failures += 1
                _connection.value = if (failures >= 3) ConnectionState.Offline else ConnectionState.Reconnecting
                if (failures >= 3 && pollingJob == null) {
                    pollingJob = scope.launch {
                        while (isActive) {
                            runCatching { poll() }
                            delay(5_000)
                        }
                    }
                }
                delay(backoffMillis(failures))
            }
        }
    }

    private fun backoffMillis(failures: Int): Long {
        val exponent = (failures - 1).coerceIn(0, 5)
        return (1_000L shl exponent).coerceAtMost(30_000L)
    }
}
