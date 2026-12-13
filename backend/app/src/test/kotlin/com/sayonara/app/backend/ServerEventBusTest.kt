package com.sayonara.app.backend

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.ServerEvent
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackCounts
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServerEventBusTest {
    private fun bus(replaySize: Int = 2): ServerEventBus {
        val config = BackendConfig(
            libraryDir = Files.createTempDirectory("lib"),
            stagingDir = Files.createTempDirectory("stage"),
            configDir = Files.createTempDirectory("cfg"),
            testMode = true,
        )
        val db = SayonaraDb(DatabaseFactory(config).openInMemory())
        return ServerEventBus(db, replaySize = replaySize)
    }

    private fun summary(id: String) = JobSummaryDto(
        id = id,
        state = JobState.Running,
        source = SourceSummary(SourceKind.SpotifyAlbum, "Album", null, "input"),
        quality = AudioQuality.V0,
        counts = TrackCounts(total = 1, downloading = 1),
        plex = PlexJobStatus.NotConfigured,
        createdAt = "2026-12-12T00:00:00Z",
        updatedAt = "2026-12-12T00:00:00Z",
    )

    @Test
    fun `assigns monotonic sequence numbers`() {
        val bus = bus()
        val events = (1..5).map { bus.emit(ServerEvent.JobCreated(0, summary("job-$it"))) }
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), events.map { it.seq })
    }

    @Test
    fun `replay from an old seq reads the table with no gaps or duplicates`() {
        val bus = bus(replaySize = 2)
        (1..5).forEach { bus.emit(ServerEvent.JobCreated(0, summary("job-$it"))) }

        val all = bus.replayFrom(0)
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), all.map { it.seq })

        val tail = bus.replayFrom(3)
        assertEquals(listOf(4L, 5L), tail.map { it.seq })
        assertEquals(tail.map { it.seq }.distinct(), tail.map { it.seq })
    }

    @Test
    fun `replay from the newest seq is empty`() {
        val bus = bus()
        bus.emit(ServerEvent.JobCreated(0, summary("job-1")))
        assertTrue(bus.replayFrom(1).isEmpty())
    }
}
