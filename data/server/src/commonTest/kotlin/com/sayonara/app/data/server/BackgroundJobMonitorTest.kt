package com.sayonara.app.data.server

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.Page
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackCounts
import com.sayonara.app.data.network.createSayonaraHttpClient
import com.sayonara.app.platform.BackgroundJobAlert
import com.sayonara.app.platform.BackgroundJobAlertKind
import com.sayonara.app.platform.BackgroundJobPlatform
import com.sayonara.app.platform.BackgroundJobProgress
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackgroundJobMonitorTest {
    private class FakePlatform : BackgroundJobPlatform {
        val progresses = mutableListOf<BackgroundJobProgress?>()
        val alerts = mutableListOf<BackgroundJobAlert>()

        override fun updateProgress(progress: BackgroundJobProgress?) {
            progresses += progress
        }

        override fun postAlert(alert: BackgroundJobAlert) {
            alerts += alert
        }
    }

    private fun jobSummary(id: String, state: JobState, published: Int, total: Int) = JobSummaryDto(
        id = id,
        state = state,
        source = SourceSummary(SourceKind.SpotifyAlbum, "Test Album", null, "spotify:album:1"),
        quality = AudioQuality.V0,
        counts = TrackCounts(
            total = total,
            published = published,
            pending = if (state == JobState.Running) total - published else 0,
        ),
        plex = PlexJobStatus.NotConfigured,
        createdAt = "2026-12-16T00:00:00Z",
        updatedAt = "2026-12-16T00:01:00Z",
    )

    @Test
    fun `refreshOnce detects completion while backgrounded and clears progress`() = runTest {
        var currentJob = jobSummary("j1", JobState.Running, published = 3, total = 10)
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/jobs" -> respond(
                    content = SayonaraJson.encodeToString(
                        Page.serializer(JobSummaryDto.serializer()),
                        Page(items = listOf(currentJob)),
                    ),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
                "/api/jobs/j1" -> respond(
                    content = SayonaraJson.encodeToString(
                        JobDto.serializer(),
                        JobDto(
                            id = currentJob.id,
                            state = currentJob.state,
                            source = currentJob.source,
                            template = "{title}",
                            quality = currentJob.quality,
                            counts = currentJob.counts,
                            plex = currentJob.plex,
                            createdAt = currentJob.createdAt,
                            updatedAt = currentJob.updatedAt,
                            tracks = emptyList(),
                        ),
                    ),
                    status = HttpStatusCode.OK,
                    headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
                else -> respond("{}", HttpStatusCode.NotFound)
            }
        }
        val client = createSayonaraHttpClient(tokenProvider = { "token" }, engine = engine)
        val api = SayonaraApi(client) { "http://example.test" }
        val appScope = CoroutineScope(coroutineContext + SupervisorJob())
        val repo = JobsRepository(api, { "http://example.test" }, { "token" }, appScope, client)
        val platform = FakePlatform()
        val submissions = JobSubmissionManager(repo, appScope, platform)
        val monitor = BackgroundJobMonitor(repo, submissions, platform, appScope)

        assertTrue(monitor.refreshOnce())
        assertTrue(monitor.hasActiveWork)
        assertNotNull(platform.progresses.last())
        assertTrue(platform.alerts.isEmpty())

        // Detaching UI while work is active keeps progress alive.
        monitor.detachUi()
        assertTrue(monitor.hasActiveWork)

        // Job completes on the server.
        currentJob = jobSummary("j1", JobState.Completed, published = 10, total = 10)
        assertFalse(monitor.refreshOnce())
        assertFalse(monitor.hasActiveWork)
        assertNull(platform.progresses.last())
        assertEquals(1, platform.alerts.size)
        assertEquals(BackgroundJobAlertKind.Completed, platform.alerts.first().kind)

        appScope.cancel()
    }
}
