package com.sayonara.app.data.server

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.CreateJobRequest
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.PlexPlaylistTarget
import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.SourceInput
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackCounts
import com.sayonara.app.data.network.createSayonaraHttpClient
import com.sayonara.app.platform.BackgroundJobAlert
import com.sayonara.app.platform.BackgroundJobPlatform
import com.sayonara.app.platform.BackgroundJobProgress
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class JobSubmissionManagerTest {
    private class FakeBackgroundPlatform : BackgroundJobPlatform {
        var preparedCount = 0
        var shortWorkStarted = 0
        var shortWorkEnded = 0
        val progressUpdates = mutableListOf<BackgroundJobProgress?>()
        val alerts = mutableListOf<BackgroundJobAlert>()

        override fun prepareForBackgroundWork() {
            preparedCount += 1
        }

        override fun updateProgress(progress: BackgroundJobProgress?) {
            progressUpdates += progress
        }

        override fun postAlert(alert: BackgroundJobAlert) {
            alerts += alert
        }

        override fun beginShortBackgroundWork(name: String): () -> Unit {
            shortWorkStarted += 1
            var released = false
            return {
                if (!released) {
                    released = true
                    shortWorkEnded += 1
                }
            }
        }
    }

    private fun sampleJob(id: String, state: JobState) = JobDto(
        id = id,
        state = state,
        source = SourceSummary(SourceKind.SpotifyPlaylist, "Big Playlist", "Big Playlist", "spotify:playlist:123"),
        template = "{artist}/{album}/{title}",
        quality = AudioQuality.Cbr320,
        counts = TrackCounts(total = 50, pending = 50),
        plex = PlexJobStatus.NotConfigured,
        createdAt = "2026-12-16T00:00:00Z",
        updatedAt = "2026-12-16T00:00:00Z",
        tracks = emptyList(),
    )

    @Test
    fun `caller cancellation does not abort in-flight resolve and stores resolved draft`() = runTest {
        val releaseServer = CompletableDeferred<Unit>()
        val draftJob = sampleJob("draft-42", JobState.Draft)
        val engine = MockEngine { request ->
            if (request.url.encodedPath == "/api/jobs/resolve") {
                releaseServer.await()
                respond(
                    content = SayonaraJson.encodeToString(JobDto.serializer(), draftJob),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            } else {
                respond("{}", HttpStatusCode.NotFound)
            }
        }
        val client = createSayonaraHttpClient(tokenProvider = { "tok" }, engine = engine)
        val api = SayonaraApi(client) { "http://example.test" }
        val appScope = CoroutineScope(coroutineContext + SupervisorJob())
        val repo = JobsRepository(api, { "http://example.test" }, { "tok" }, appScope, client)
        val platform = FakeBackgroundPlatform()
        val manager = JobSubmissionManager(repo, appScope, platform)

        val uiScope = CoroutineScope(coroutineContext + SupervisorJob())
        val uiCaller = uiScope.launch {
            manager.resolve(SourceInput.Text("spotify:playlist:123"), "{artist}/{title}", "Resolving playlist…")
        }
        testScheduler.runCurrent()

        assertTrue(manager.state.value.isBusy)
        assertEquals(1, platform.preparedCount)
        assertEquals(1, platform.shortWorkStarted)
        assertEquals(0, platform.shortWorkEnded)

        // Simulate Activity / ViewModel destruction while the resolve request is in flight.
        uiScope.cancel()
        uiCaller.join()

        // The underlying submission must still be active on appScope.
        assertTrue(manager.state.value.isBusy)

        releaseServer.complete(Unit)
        val completed = manager.state.first { !it.isBusy }

        assertFalse(completed.isBusy)
        assertEquals("draft-42", completed.latestDraft?.id)
        assertEquals(1, platform.shortWorkEnded)
        appScope.cancel()
    }

    @Test
    fun `resolveAndStart sends single autoStart create request with quality and plex playlist`() = runTest {
        var capturedRequest: HttpRequestData? = null
        val startedJob = sampleJob("job-99", JobState.Queued)
        val engine = MockEngine { request ->
            capturedRequest = request
            respond(
                content = SayonaraJson.encodeToString(JobDto.serializer(), startedJob),
                status = HttpStatusCode.Created,
                headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
            )
        }
        val client = createSayonaraHttpClient(tokenProvider = { "tok" }, engine = engine)
        val api = SayonaraApi(client) { "http://example.test" }
        val appScope = CoroutineScope(coroutineContext + SupervisorJob())
        val repo = JobsRepository(api, { "http://example.test" }, { "tok" }, appScope, client)
        val platform = FakeBackgroundPlatform()
        val manager = JobSubmissionManager(repo, appScope, platform)

        val job = manager.resolveAndStart(
            input = SourceInput.Text("spotify:playlist:123"),
            template = "{artist}/{title}",
            quality = AudioQuality.Cbr320,
            forceRedownload = true,
            plexPlaylist = PlexPlaylistTarget("pl-1", "Gym"),
            label = "Starting Spotify playlist…",
        )

        assertEquals("job-99", job.id)
        assertEquals("job-99", manager.state.value.lastStartedJobId)
        assertTrue("job-99" in manager.trackedJobIds.value)
        assertEquals(1, platform.shortWorkStarted)
        assertEquals(1, platform.shortWorkEnded)

        val request = assertNotNull(capturedRequest)
        assertEquals("/api/jobs", request.url.encodedPath)
        val payload = SayonaraJson.decodeFromString(
            CreateJobRequest.serializer(),
            (request.body as TextContent).text,
        )
        assertTrue(payload.autoStart)
        assertEquals(AudioQuality.Cbr320, payload.quality)
        assertEquals("{artist}/{title}", payload.template)
        assertTrue(payload.forceRedownload)
        assertEquals(PlexPlaylistTarget("pl-1", "Gym"), payload.plexPlaylist)
        appScope.cancel()
    }
}
