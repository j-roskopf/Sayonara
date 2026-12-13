package com.sayonara.app.backend

import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.ServerEvent
import com.sayonara.app.api.eventType
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.json.Json

/**
 * In-process event bus with a 500-event replay buffer, mirrored into the `events` table for
 * resumes older than the buffer. Sequence numbers are assigned here, so every consumer sees
 * exactly the same ordering.
 */
class ServerEventBus(
    private val db: SayonaraDb,
    private val clock: () -> String = Time::nowIso,
    private val json: Json = SayonaraJson,
    private val replaySize: Int = 500,
) {
    private val _events = MutableSharedFlow<ServerEvent>(
        replay = replaySize,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<ServerEvent> = _events.asSharedFlow()

    private val sequence = AtomicLong(
        db.withDb { it.eventsQueries.lastEventSeq().executeAsOne() },
    )

    fun emit(event: ServerEvent): ServerEvent {
        val next = event.withSeq(sequence.incrementAndGet())
        val createdAt = clock()
        db.withDb {
            it.eventsQueries.insertEvent(next.eventType, json.encodeToString(ServerEvent.serializer(), next), createdAt)
        }
        _events.tryEmit(next)
        return next
    }

    /** Events after [since], from the replay cache when possible, otherwise from the table. */
    fun replayFrom(since: Long): List<ServerEvent> {
        val buffered = events.replayCache.filter { it.seq > since }
        val bufferCoversSince = buffered.isEmpty() ||
            buffered.first().seq <= since + 1 ||
            since >= sequence.get()
        if (bufferCoversSince) return buffered
        return db.withDb {
            val rows = mutableListOf<com.sayonara.app.db.Events>()
            var cursor = since
            while (true) {
                val page = it.eventsQueries.eventsSince(cursor, 500).executeAsList()
                if (page.isEmpty()) break
                rows += page
                cursor = page.last().seq
                if (page.size < 500) break
            }
            rows.mapNotNull { row ->
                runCatching { json.decodeFromString(ServerEvent.serializer(), row.json) }.getOrNull()
            }
        }
    }

    fun pruneOlderThan(cutoffIso: String) {
        db.withDb { it.eventsQueries.pruneEvents(cutoffIso) }
    }

    fun latestSeq(): Long = sequence.get()
}

internal fun ServerEvent.withSeq(seq: Long): ServerEvent = when (this) {
    is ServerEvent.JobCreated -> copy(seq = seq)
    is ServerEvent.JobUpdated -> copy(seq = seq)
    is ServerEvent.JobDeleted -> copy(seq = seq)
    is ServerEvent.TrackUpdated -> copy(seq = seq)
    is ServerEvent.TrackProgress -> copy(seq = seq)
    is ServerEvent.ResolveProgress -> copy(seq = seq)
    is ServerEvent.YtDlpStatusChanged -> copy(seq = seq)
    is ServerEvent.SettingsChanged -> copy(seq = seq)
    is ServerEvent.Heartbeat -> copy(seq = seq)
}
