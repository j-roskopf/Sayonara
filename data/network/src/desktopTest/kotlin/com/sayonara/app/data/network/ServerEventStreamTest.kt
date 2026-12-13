package com.sayonara.app.data.network

import com.sayonara.app.domain.ConnectionState
import com.sayonara.app.platform.platformHttpClientEngine
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

class ServerEventStreamTest {
    @Test
    fun `reconnecting stream returns to Connected on heartbeat without waiting for domain events`() = runBlocking {
        val attempts = AtomicInteger(0)
        val keepStreamOpen = CountDownLatch(1)
        val server = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
        val serverThread = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                val attempt = attempts.incrementAndGet()
                thread(isDaemon = true) {
                    socket.use { clientSocket ->
                        val reader = BufferedReader(InputStreamReader(clientSocket.getInputStream()))
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val out = clientSocket.getOutputStream()
                        if (attempt == 1) {
                            out.write("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                            out.flush()
                        } else {
                            out.write(
                                (
                                    "HTTP/1.1 200 OK\r\n" +
                                        "Content-Type: text/event-stream; charset=utf-8\r\n" +
                                        "Cache-Control: no-cache\r\n" +
                                        "Connection: keep-alive\r\n\r\n" +
                                        "event: heartbeat\n" +
                                        "data: {}\n\n"
                                    ).toByteArray(),
                            )
                            out.flush()
                            keepStreamOpen.await(10, TimeUnit.SECONDS)
                        }
                    }
                }
            }
        }
        val client = createSayonaraHttpClient(tokenProvider = { "token" }, engine = platformHttpClientEngine())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val stream = ServerEventStream(
            client = client,
            scope = scope,
            serverUrl = { "http://127.0.0.1:${server.localPort}" },
            token = { "token" },
            poll = {},
        )
        try {
            stream.start()
            withTimeout(5_000) {
                stream.connection.first { it == ConnectionState.Reconnecting }
            }
            withTimeout(5_000) {
                stream.connection.first { it == ConnectionState.Connected }
            }
            assertEquals(ConnectionState.Connected, stream.connection.value)
            assertTrue(attempts.get() >= 2)
        } finally {
            keepStreamOpen.countDown()
            stream.stop()
            scope.cancel()
            client.close()
            server.close()
            serverThread.join(2_000)
        }
    }
}
