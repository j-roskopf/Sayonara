package com.sayonara.app.backend.jobs

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.CandidateDto
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.MatchDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.PlexPlaylistTarget
import com.sayonara.app.api.PlexReport
import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.SourceKind
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.TrackCounts
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.TrackState
import com.sayonara.app.backend.SayonaraDb
import com.sayonara.app.backend.Time
import com.sayonara.app.api.toSummary
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

data class StoredTrack(
    val dto: JobTrackDto,
    val attempts: Int,
)

class JobStore(
    private val db: SayonaraDb,
    private val json: Json = SayonaraJson,
) {
    fun insert(job: JobDto, tracks: List<StoredTrack>) {
        db.withDb { database ->
            database.jobsQueries.insertJob(
                job.id,
                job.state.name,
                job.source.kind.name,
                job.source.input,
                job.source.title,
                job.source.playlistTitle,
                job.template,
                job.quality.name,
                if (job.forceRedownload) 1 else 0,
                json.encodeToString(PlexJobStatus.serializer(), job.plex),
                job.plexReport?.let { json.encodeToString(PlexReport.serializer(), it) },
                job.plexPlaylist?.let { json.encodeToString(PlexPlaylistTarget.serializer(), it) },
                null,
                job.createdAt,
                job.updatedAt,
                runCatching {
                    java.time.Instant.parse(job.createdAt).plus(java.time.Duration.ofHours(24)).toString()
                }.getOrNull(),
            )
            tracks.forEach { insertTrack(database, job.id, it) }
        }
    }

    fun updateJob(job: JobDto) {
        db.withDb { database ->
            database.jobsQueries.replaceJob(
                job.state.name,
                job.source.kind.name,
                job.source.input,
                job.source.title,
                job.source.playlistTitle,
                job.template,
                job.quality.name,
                if (job.forceRedownload) 1 else 0,
                json.encodeToString(PlexJobStatus.serializer(), job.plex),
                job.plexReport?.let { json.encodeToString(PlexReport.serializer(), it) },
                job.plexPlaylist?.let { json.encodeToString(PlexPlaylistTarget.serializer(), it) },
                null,
                job.updatedAt,
                null,
                job.id,
            )
        }
    }

    fun setState(id: String, state: JobState, updatedAt: String = Time.nowIso()) {
        db.withDb { it.jobsQueries.updateJobState(state.name, updatedAt, id) }
    }

    fun setPlex(id: String, status: PlexJobStatus, report: PlexReport?) {
        db.withDb {
            it.jobsQueries.updateJobPlex(
                json.encodeToString(PlexJobStatus.serializer(), status),
                report?.let { value -> json.encodeToString(PlexReport.serializer(), value) },
                Time.nowIso(),
                id,
            )
        }
    }

    fun get(id: String): JobDto? = db.withDb { database ->
        val row = database.jobsQueries.getJob(id).executeAsOneOrNull() ?: return@withDb null
        val tracks = database.tracksQueries.listTracks(id).executeAsList().map { it.toStoredTrack() }
        row.toJobDto(tracks.map { it.dto })
    }

    fun getSummary(id: String): JobSummaryDto? = get(id)?.toSummary()

    fun list(
        state: JobState? = null,
        updatedSince: String? = null,
        limit: Int = 50,
        offset: Int = 0,
    ): List<JobSummaryDto> = db.withDb { database ->
        // SQLDelight doesn't support dynamic predicates here; use the three concrete queries.
        val rows = when {
            updatedSince != null ->
                database.jobsQueries.listJobsUpdatedSince(updatedSince, (limit + offset).toLong())
                    .executeAsList()
            state != null ->
                database.jobsQueries.listJobsByState(state.name, (limit + offset).toLong()).executeAsList()
            else -> database.jobsQueries.listJobs((limit + offset).toLong()).executeAsList()
        }
        rows.drop(offset).take(limit).map { row ->
            val tracks = database.tracksQueries.listTracks(row.id).executeAsList().map { it.toStoredTrack().dto }
            row.toJobDto(tracks).toSummary()
        }
    }

    fun listRawTracks(jobId: String): List<StoredTrack> = db.withDb { database ->
        database.tracksQueries.listTracks(jobId).executeAsList().map { it.toStoredTrack() }
    }

    fun updateTrack(jobId: String, track: StoredTrack) {
        db.withDb { database -> updateTrack(database, jobId, track) }
    }

    fun updateTrackState(trackId: String, state: TrackState, updatedAt: String = Time.nowIso()) {
        db.withDb { database ->
            val row = database.tracksQueries.getTrack(trackId).executeAsOneOrNull() ?: return@withDb
            database.tracksQueries.updateTrack(
                row.selected,
                row.metadata,
                row.planned_path,
                row.duplicate,
                json.encodeToString(TrackState.serializer(), state),
                row.match,
                row.candidates,
                row.warnings,
                row.attempts,
                updatedAt,
                trackId,
            )
        }
    }

    fun delete(id: String) {
        db.withDb { database ->
            database.tracksQueries.deleteTracks(id)
            database.jobsQueries.deleteJob(id)
        }
    }

    fun resumable(): List<JobDto> = db.withDb { database ->
        database.jobsQueries.listJobsWithState().executeAsList().map { row ->
            val tracks = database.tracksQueries.listTracks(row.id).executeAsList().map { it.toStoredTrack().dto }
            row.toJobDto(tracks)
        }
    }

    fun listNonDraft(): List<JobDto> = db.withDb { database ->
        database.jobsQueries.listNonDraftJobs().executeAsList().map { row ->
            val tracks = database.tracksQueries.listTracks(row.id).executeAsList().map { it.toStoredTrack().dto }
            row.toJobDto(tracks)
        }
    }

    fun listIdsByState(state: JobState): List<String> = db.withDb { database ->
        database.jobsQueries.listJobIdsByState(state.name).executeAsList()
    }

    fun expiredDrafts(now: String = Time.nowIso()): List<String> = db.withDb {
        it.jobsQueries.listExpiredDrafts(now).executeAsList().map { row -> row.id }
    }

    fun count(): Int = db.withDb { it.jobsQueries.listJobs(1_000).executeAsList().size }

    private fun insertTrack(
        database: com.sayonara.app.db.SayonaraServerDatabase,
        jobId: String,
        stored: StoredTrack,
    ) {
        val track = stored.dto
        database.tracksQueries.insertTrack(
            track.id,
            jobId,
            track.index.toLong(),
            if (track.selected) 1 else 0,
            json.encodeToString(TrackMetadataDto.serializer(), track.metadata),
            track.plannedPath,
            json.encodeToString(DuplicateStatus.serializer(), track.duplicate),
            json.encodeToString(TrackState.serializer(), track.state),
            track.match?.let { json.encodeToString(MatchDto.serializer(), it) },
            track.candidates.takeIf { it.isNotEmpty() }
                ?.let { json.encodeToString(ListSerializer(CandidateDto.serializer()), it) },
            track.warnings.takeIf { it.isNotEmpty() }
                ?.let { json.encodeToString(ListSerializer(String.serializer()), it) },
            stored.attempts.toLong(),
            Time.nowIso(),
        )
    }

    private fun updateTrack(
        database: com.sayonara.app.db.SayonaraServerDatabase,
        jobId: String,
        stored: StoredTrack,
    ) {
        val track = stored.dto
        database.tracksQueries.updateTrack(
            if (track.selected) 1 else 0,
            json.encodeToString(TrackMetadataDto.serializer(), track.metadata),
            track.plannedPath,
            json.encodeToString(DuplicateStatus.serializer(), track.duplicate),
            json.encodeToString(TrackState.serializer(), track.state),
            track.match?.let { json.encodeToString(MatchDto.serializer(), it) },
            track.candidates.takeIf { it.isNotEmpty() }
                ?.let { json.encodeToString(ListSerializer(CandidateDto.serializer()), it) },
            track.warnings.takeIf { it.isNotEmpty() }
                ?.let { json.encodeToString(ListSerializer(String.serializer()), it) },
            stored.attempts.toLong(),
            Time.nowIso(),
            track.id,
        )
    }

    private fun com.sayonara.app.db.Job_tracks.toStoredTrack(): StoredTrack = StoredTrack(
        dto = JobTrackDto(
            id = id,
            index = idx.toInt(),
            selected = selected != 0L,
            metadata = json.decodeFromString(TrackMetadataDto.serializer(), metadata),
            plannedPath = planned_path,
            duplicate = json.decodeFromString(DuplicateStatus.serializer(), duplicate),
            state = json.decodeFromString(TrackState.serializer(), state),
            match = match?.let { json.decodeFromString(MatchDto.serializer(), it) },
            candidates = candidates?.let {
                json.decodeFromString(ListSerializer(CandidateDto.serializer()), it)
            } ?: emptyList(),
            warnings = warnings?.let {
                json.decodeFromString(ListSerializer(String.serializer()), it)
            } ?: emptyList(),
        ),
        attempts = attempts.toInt(),
    )

    private fun com.sayonara.app.db.Jobs.toJobDto(tracks: List<JobTrackDto>): JobDto = JobDto(
        id = id,
        state = runCatching { JobState.valueOf(state) }.getOrDefault(JobState.Draft),
        source = SourceSummary(
            kind = runCatching { SourceKind.valueOf(source_kind) }.getOrDefault(SourceKind.SpotifyCsv),
            title = source_title,
            playlistTitle = playlist_title,
            input = source_input,
        ),
        template = template,
        quality = runCatching { AudioQuality.valueOf(quality) }.getOrDefault(AudioQuality.V0),
        forceRedownload = force_redownload != 0L,
        counts = countsOf(tracks),
        plex = runCatching { json.decodeFromString(PlexJobStatus.serializer(), plex_status) }
            .getOrDefault(PlexJobStatus.NotConfigured),
        plexReport = plex_report?.let {
            runCatching { json.decodeFromString(PlexReport.serializer(), it) }.getOrNull()
        },
        plexPlaylist = plex_playlist?.let {
            runCatching { json.decodeFromString(PlexPlaylistTarget.serializer(), it) }.getOrNull()
        },
        createdAt = created_at,
        updatedAt = updated_at,
        tracks = tracks,
    )

    companion object {
        fun countsOf(tracks: List<JobTrackDto>): TrackCounts {
            var pending = 0
            var matching = 0
            var needsReview = 0
            var downloading = 0
            var tagging = 0
            var publishing = 0
            var published = 0
            var skipped = 0
            var failed = 0
            var cancelled = 0
            tracks.forEach { track ->
                when (track.state) {
                    TrackState.Pending -> pending++
                    TrackState.Matching -> matching++
                    is TrackState.NeedsReview -> needsReview++
                    is TrackState.Downloading -> downloading++
                    TrackState.Tagging -> tagging++
                    TrackState.Publishing -> publishing++
                    is TrackState.Published -> published++
                    is TrackState.Skipped -> skipped++
                    is TrackState.Failed -> failed++
                    TrackState.Cancelled -> cancelled++
                }
            }
            return TrackCounts(
                total = tracks.size,
                pending = pending,
                matching = matching,
                needsReview = needsReview,
                downloading = downloading,
                tagging = tagging,
                publishing = publishing,
                published = published,
                skipped = skipped,
                failed = failed,
                cancelled = cancelled,
            )
        }
    }
}
