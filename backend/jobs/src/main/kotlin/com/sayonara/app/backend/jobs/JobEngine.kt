package com.sayonara.app.backend.jobs

import com.sayonara.app.api.ApiErrorCodes
import com.sayonara.app.api.CandidateDto
import com.sayonara.app.api.DuplicateStatus
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.MatchDto
import com.sayonara.app.api.PlexJobStatus
import com.sayonara.app.api.PlexPlaylistTarget
import com.sayonara.app.api.ReviewChoice
import com.sayonara.app.api.ReviewReason
import com.sayonara.app.api.SayonaraJson
import com.sayonara.app.api.ServerEvent
import com.sayonara.app.api.SkipReason
import com.sayonara.app.api.SourceInput
import com.sayonara.app.api.SourceSummary
import com.sayonara.app.api.StartJobRequest
import com.sayonara.app.api.TrackMetadataDto
import com.sayonara.app.api.TrackState
import com.sayonara.app.api.toSummary
import com.sayonara.app.backend.ApiException
import com.sayonara.app.backend.BackendConfig
import com.sayonara.app.backend.Ids
import com.sayonara.app.backend.ServerEventBus
import com.sayonara.app.backend.SettingsStore
import com.sayonara.app.backend.Time
import com.sayonara.app.backend.publish.AlreadyExistsException
import com.sayonara.app.backend.publish.Destination
import com.sayonara.app.backend.publish.DuplicateIndex
import com.sayonara.app.backend.publish.StagingArea
import com.sayonara.app.backend.sources.SourceResolver
import com.sayonara.app.backend.tagging.ArtworkFetcher
import com.sayonara.app.backend.tagging.Mp3Tagger
import com.sayonara.app.backend.matching.ReviewUrl
import com.sayonara.app.backend.matching.YouTubeMatcher
import com.sayonara.app.backend.ytdlp.DownloadProgress
import com.sayonara.app.backend.ytdlp.YtDlp
import com.sayonara.app.backend.ytdlp.YtDlpErrorKind
import com.sayonara.app.backend.ytdlp.YtDlpException
import com.sayonara.app.layout.LayoutContext
import com.sayonara.app.layout.LayoutTemplate
import com.sayonara.app.layout.LayoutValidationError
import com.sayonara.app.layout.RelativePath
import io.ktor.http.HttpStatusCode
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.slf4j.LoggerFactory

fun interface PlexSyncer {
    suspend fun sync(jobId: String)
}

private val jobLog = LoggerFactory.getLogger("com.sayonara.app.backend.JobEngine")

class JobEngine(
    private val config: BackendConfig,
    private val store: JobStore,
    private val settingsStore: SettingsStore,
    private val sourceResolver: SourceResolver,
    private val matcher: YouTubeMatcher,
    private val ytDlp: YtDlp,
    private val tagger: Mp3Tagger,
    private val artworkFetcher: ArtworkFetcher,
    private val staging: StagingArea,
    private val destination: Destination,
    private val duplicates: DuplicateIndex,
    private val events: ServerEventBus,
    private val clock: () -> String = Time::nowIso,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val retryDelaysMillis: List<Long> = listOf(30_000L, 120_000L),
) {
    var plexSyncer: PlexSyncer? = null

    private val controllers = java.util.concurrent.ConcurrentHashMap<String, Job>()
    private val stateMutex = kotlinx.coroutines.sync.Mutex()
    private val activeJob = MutableStateFlow<String?>(null)
    private val scheduler = scope.launch { schedulerLoop() }
    private var recoveryDone = false
    private val recoveryMutex = kotlinx.coroutines.sync.Mutex()

    val runningJobId: StateFlow<String?> = activeJob.asStateFlow()

    fun isJobRunning(): Boolean = activeJob.value != null

    suspend fun recoverOnStart() {
        recoveryMutex.withLock {
            recoverOnStartLocked()
        }
    }

    private suspend fun recoverOnStartLocked() {
        if (recoveryDone) return
        recoveryDone = true
        JobRecovery.recover(store, staging)
        pruneDrafts()
    }

    suspend fun resolve(
        source: SourceInput,
        templateOverride: String? = null,
        requestId: String = Ids.newId(),
    ): JobDto = withTimeout(5 * 60 * 1000) {
        events.emit(ServerEvent.ResolveProgress(0, requestId, 0, "Resolving source…"))
        val resolved = sourceResolver.resolve(source, templateOverride)
        val settings = settingsStore.load()
        val template = templateOverride?.takeIf { it.isNotBlank() } ?: settings.layout.defaultTemplate
        validateTemplate(template)
        val playlistTitle = resolved.playlistTitle
        val tracks = resolved.tracks.mapIndexed { index, metadata ->
            val relative = LayoutTemplate.renderPath(template, layoutContext(metadata, playlistTitle))
            val duplicate = duplicates.check(relative, metadata)
            JobTrackDto(
                id = Ids.newId(),
                index = index,
                selected = true,
                metadata = metadata,
                plannedPath = relative.value,
                duplicate = duplicate,
                state = TrackState.Pending,
            )
        }
        val now = clock()
        val job = JobDto(
            id = Ids.newId(),
            state = JobState.Draft,
            source = SourceSummary(
                kind = resolved.kind,
                title = resolved.title,
                playlistTitle = playlistTitle,
                input = inputText(source),
            ),
            template = template,
            quality = settings.downloads.defaultQuality,
            forceRedownload = false,
            counts = JobStore.countsOf(tracks),
            plex = PlexJobStatus.NotConfigured,
            createdAt = now,
            updatedAt = now,
            tracks = tracks,
        )
        store.insert(job, tracks.map { StoredTrack(it, 0) })
        events.emit(ServerEvent.JobCreated(0, job.toSummary()))
        events.emit(ServerEvent.ResolveProgress(0, requestId, tracks.size, "Resolved ${tracks.size} tracks"))
        job
    }

    suspend fun createAndStart(
        source: SourceInput,
        template: String? = null,
        quality: com.sayonara.app.api.AudioQuality? = null,
        forceRedownload: Boolean = false,
        plexPlaylist: PlexPlaylistTarget? = null,
    ): JobDto {
        val job = resolve(source, template)
        val settings = settingsStore.load()
        val selected = job.tracks
            .filter { it.duplicate is DuplicateStatus.None || plexPlaylist != null }
            .map { it.id }
        return start(
            job.id,
            StartJobRequest(
                selectedTrackIds = selected,
                template = template ?: job.template,
                quality = quality ?: settings.downloads.defaultQuality,
                forceRedownload = forceRedownload,
                plexPlaylist = plexPlaylist,
            ),
        )
    }

    suspend fun start(jobId: String, request: StartJobRequest): JobDto {
        val job = store.get(jobId) ?: notFoundJob(jobId)
        if (job.state != JobState.Draft) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "Only draft jobs can be started.",
                HttpStatusCode.Conflict,
            )
        }
        validateTemplate(request.template)
        val settings = settingsStore.load()
        val selected = request.selectedTrackIds.toSet()
        val tracks = store.listRawTracks(jobId).map { stored ->
            val track = stored.dto
            val relative = LayoutTemplate.renderPath(
                request.template,
                layoutContext(track.metadata, job.source.playlistTitle),
            )
            val duplicate = duplicates.check(relative, track.metadata)
            val isSelected = track.id in selected
            val state = when {
                !isSelected -> TrackState.Skipped(SkipReason.Deselected)
                duplicate !is DuplicateStatus.None && !request.forceRedownload ->
                    TrackState.Skipped(SkipReason.Duplicate, duplicate.existingPath())
                else -> TrackState.Pending
            }
            stored.copy(
                dto = track.copy(
                    selected = isSelected,
                    plannedPath = relative.value,
                    duplicate = duplicate,
                    state = state,
                    candidates = emptyList(),
                ),
            )
        }
        tracks.forEach { store.updateTrack(jobId, it) }
        val updated = job.copy(
            template = request.template,
            quality = request.quality,
            forceRedownload = request.forceRedownload,
            plexPlaylist = request.plexPlaylist?.takeIf { it.ratingKey.isNotBlank() && it.title.isNotBlank() },
            state = JobState.Queued,
            counts = JobStore.countsOf(tracks.map { it.dto }),
            updatedAt = clock(),
        )
        store.updateJob(updated)
        emitJobUpdated(jobId)
        ensureScheduler()
        return store.get(jobId) ?: updated
    }

    suspend fun cancel(jobId: String): JobDto {
        val job = store.get(jobId) ?: notFoundJob(jobId)
        if (job.state.isTerminal) return job
        val controller = controllers[jobId]
        if (controller != null) {
            controller.cancel()
            controller.join()
        }
        withContext(NonCancellable) {
            markRemainingCancelled(jobId)
            staging.clearJob(jobId)
            store.setState(jobId, JobState.Cancelled)
            emitJobUpdated(jobId)
        }
        return store.get(jobId) ?: job.copy(state = JobState.Cancelled)
    }

    suspend fun retryTrack(jobId: String, trackId: String): JobTrackDto = stateMutex.withLock {
        val job = store.get(jobId) ?: notFoundJob(jobId)
        if (job.state == JobState.Draft) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "Draft jobs must be started first.",
                HttpStatusCode.Conflict,
            )
        }
        val stored = store.listRawTracks(jobId).firstOrNull { it.dto.id == trackId }
            ?: throw ApiException(ApiErrorCodes.NotFound, "No such track.", HttpStatusCode.NotFound)
        if (stored.dto.state !is TrackState.Failed) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "Only failed tracks can be retried.",
                HttpStatusCode.Conflict,
            )
        }
        staging.clearTrack(jobId, trackId)
        val updated = stored.copy(attempts = 0, dto = stored.dto.copy(state = TrackState.Pending))
        store.updateTrack(jobId, updated)
        emitTrack(jobId, updated.dto)
        enqueueIfIdleLocked(jobId, job.state)
        updated.dto
    }

    suspend fun retryFailed(jobId: String): JobDto = stateMutex.withLock {
        val job = store.get(jobId) ?: notFoundJob(jobId)
        if (job.state == JobState.Draft) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "Draft jobs must be started first.",
                HttpStatusCode.Conflict,
            )
        }
        val tracks = store.listRawTracks(jobId)
        var changed = false
        tracks.forEach { stored ->
            if (stored.dto.state is TrackState.Failed) {
                staging.clearTrack(jobId, stored.dto.id)
                val updated = stored.copy(attempts = 0, dto = stored.dto.copy(state = TrackState.Pending))
                store.updateTrack(jobId, updated)
                emitTrack(jobId, updated.dto)
                changed = true
            }
        }
        val hasRunnable = changed || tracks.any { it.dto.state.isRunnable() }
        if (!hasRunnable) return@withLock store.get(jobId) ?: job
        enqueueIfIdleLocked(jobId, job.state)
        store.get(jobId) ?: job
    }

    suspend fun resume(jobId: String): JobDto = stateMutex.withLock {
        val job = store.get(jobId) ?: notFoundJob(jobId)
        if (job.state == JobState.Draft) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "Draft jobs must be started first.",
                HttpStatusCode.Conflict,
            )
        }
        if (controllers.containsKey(jobId) || job.state == JobState.Running || job.state == JobState.Queued) {
            ensureScheduler()
            return@withLock job
        }
        val tracks = store.listRawTracks(jobId)
        val runnable = tracks.filter { it.dto.state.isRunnable() }
        if (runnable.isEmpty()) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "This job has no pending tracks to resume.",
                HttpStatusCode.Conflict,
            )
        }
        runnable.forEach { stored ->
            if (stored.dto.state !== TrackState.Pending) {
                staging.clearTrack(jobId, stored.dto.id)
            }
            val updated = stored.copy(attempts = 0, dto = stored.dto.copy(state = TrackState.Pending))
            store.updateTrack(jobId, updated)
            emitTrack(jobId, updated.dto)
        }
        store.setState(jobId, JobState.Queued)
        emitJobUpdated(jobId)
        ensureScheduler()
        store.get(jobId) ?: job
    }

    suspend fun rematch(jobId: String, trackId: String): JobTrackDto = stateMutex.withLock {
        val job = store.get(jobId) ?: notFoundJob(jobId)
        val stored = store.listRawTracks(jobId).firstOrNull { it.dto.id == trackId }
            ?: throw ApiException(ApiErrorCodes.NotFound, "No such track.", HttpStatusCode.NotFound)
        val state = stored.dto.state
        if (state !is TrackState.NeedsReview && state !is TrackState.Failed) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "Only review or failed tracks can be re-matched.",
                HttpStatusCode.Conflict,
            )
        }
        val updated = stored.copy(
            attempts = 0,
            dto = stored.dto.copy(
                state = TrackState.Pending,
                match = null,
                candidates = emptyList(),
                warnings = emptyList(),
            ),
        )
        store.updateTrack(jobId, updated)
        emitTrack(jobId, updated.dto)
        enqueueIfIdleLocked(jobId, job.state)
        updated.dto
    }

    suspend fun review(jobId: String, trackId: String, choice: ReviewChoice): JobTrackDto = stateMutex.withLock {
        val job = store.get(jobId) ?: notFoundJob(jobId)
        val stored = store.listRawTracks(jobId).firstOrNull { it.dto.id == trackId }
            ?: throw ApiException(ApiErrorCodes.NotFound, "No such track.", HttpStatusCode.NotFound)
        val current = stored.dto
        if (current.state !is TrackState.NeedsReview) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "That track is not waiting for review.",
                HttpStatusCode.Conflict,
            )
        }
        val (newState, match) = when (choice) {
            is ReviewChoice.Candidate -> {
                val candidate = current.candidates.firstOrNull { it.videoId == choice.videoId }
                    ?: throw ApiException(
                        ApiErrorCodes.ValidationFailed,
                        "That candidate is not one of the stored options.",
                        HttpStatusCode.BadRequest,
                    )
                TrackState.Pending to MatchDto(
                    videoId = candidate.videoId,
                    url = candidate.url,
                    title = candidate.title,
                    channel = candidate.channel,
                    score = candidate.score,
                    reasons = candidate.reasons + "manual",
                )
            }
            is ReviewChoice.Url -> {
                val videoId = ReviewUrl.videoId(choice.url)
                    ?: throw ApiException(
                        ApiErrorCodes.ValidationFailed,
                        "That is not a YouTube watch URL.",
                        HttpStatusCode.BadRequest,
                    )
                TrackState.Pending to MatchDto(
                    videoId = videoId,
                    url = "https://www.youtube.com/watch?v=$videoId",
                    title = current.metadata.title,
                    channel = null,
                    score = 0,
                    reasons = listOf("manual"),
                )
            }
            ReviewChoice.Skip -> TrackState.Skipped(SkipReason.User) to null
        }
        val updated = stored.copy(
            dto = current.copy(
                state = newState,
                match = match ?: current.match,
                candidates = emptyList(),
            ),
        )
        store.updateTrack(jobId, updated)
        emitTrack(jobId, updated.dto)
        val remainingReview = store.listRawTracks(jobId)
            .any { it.dto.state is TrackState.NeedsReview }
        if (remainingReview) {
            if (!controllers.containsKey(jobId)) {
                store.setState(jobId, JobState.AwaitingReview)
            }
            emitJobUpdated(jobId)
        } else {
            enqueueIfIdleLocked(jobId, job.state)
        }
        updated.dto
    }

    suspend fun finish(jobId: String): JobDto = stateMutex.withLock {
        val job = store.get(jobId) ?: notFoundJob(jobId)
        if (job.state != JobState.AwaitingReview) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "Only jobs waiting for review can be finished.",
                HttpStatusCode.Conflict,
            )
        }
        store.listRawTracks(jobId).forEach { stored ->
            if (stored.dto.state is TrackState.NeedsReview) {
                val skipped = stored.dto.copy(state = TrackState.Skipped(SkipReason.User), candidates = emptyList())
                store.updateTrack(jobId, stored.copy(dto = skipped))
                emitTrack(jobId, skipped)
            }
        }
        finalizeLocked(jobId, store.listRawTracks(jobId).map { it.dto })
        store.get(jobId) ?: job
    }

    suspend fun delete(jobId: String) = stateMutex.withLock {
        val job = store.get(jobId) ?: notFoundJob(jobId)
        if (job.state == JobState.Running || job.state == JobState.Queued || controllers.containsKey(jobId)) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "A running job can't be deleted. Cancel it first.",
                HttpStatusCode.Conflict,
            )
        }
        staging.clearJob(jobId)
        store.delete(jobId)
        events.emit(ServerEvent.JobDeleted(0, jobId))
    }

    suspend fun deleteMany(ids: List<String>, states: List<JobState>): List<String> = stateMutex.withLock {
        val forbidden = states.filter { it == JobState.Running || it == JobState.Queued }
        if (forbidden.isNotEmpty()) {
            throw ApiException(
                ApiErrorCodes.InvalidState,
                "Running or queued jobs can't be bulk deleted. Cancel them first.",
                HttpStatusCode.Conflict,
            )
        }
        val targetIds = linkedSetOf<String>()
        ids.forEach { targetIds += it }
        states.distinct().forEach { state ->
            store.listIdsByState(state).forEach { targetIds += it }
        }
        val deleted = mutableListOf<String>()
        targetIds.forEach { id ->
            val job = store.get(id) ?: return@forEach
            if (job.state == JobState.Running || job.state == JobState.Queued || controllers.containsKey(id)) {
                return@forEach
            }
            staging.clearJob(id)
            store.delete(id)
            events.emit(ServerEvent.JobDeleted(0, id))
            deleted += id
        }
        deleted
    }

    private suspend fun enqueueIfIdleLocked(jobId: String, currentState: JobState) {
        if (!controllers.containsKey(jobId) && currentState != JobState.Running && currentState != JobState.Queued) {
            store.setState(jobId, JobState.Queued)
            emitJobUpdated(jobId)
            ensureScheduler()
        } else {
            emitJobUpdated(jobId)
        }
    }

    suspend fun runPlexSync(jobId: String): JobDto {
        val job = store.get(jobId) ?: notFoundJob(jobId)
        val syncer = plexSyncer
            ?: throw ApiException(
                ApiErrorCodes.InvalidState,
                "Plex is not configured.",
                HttpStatusCode.Conflict,
            )
        syncer.sync(jobId)
        return store.get(jobId) ?: job
    }

    suspend fun runPlexIfDue(jobId: String) {
        plexSyncer?.sync(jobId)
    }

    fun requestPlexSync(jobId: String) {
        val syncer = plexSyncer ?: return
        scope.launch { runCatching { syncer.sync(jobId) } }
    }

    suspend fun redownload(record: com.sayonara.app.backend.publish.PublishedRecord): JobDto {
        val sourceKind = when {
            record.spotifyTrackId != null -> com.sayonara.app.api.SourceKind.SpotifyTrack
            record.recordingMbid != null -> com.sayonara.app.api.SourceKind.ListenBrainzPlaylist
            record.youtubeVideoId != null -> com.sayonara.app.api.SourceKind.YouTubeMusicVideo
            else -> com.sayonara.app.api.SourceKind.SpotifyCsv
        }
        val metadata = TrackMetadataDto(
            title = record.title,
            artists = record.artists,
            album = record.album,
            externalIds = com.sayonara.app.api.ExternalIdsDto(
                spotifyTrackId = record.spotifyTrackId,
                recordingMbid = record.recordingMbid,
                youtubeVideoId = record.youtubeVideoId,
            ),
        )
        val relative = RelativePath(record.relativePath)
        val duplicate = duplicates.check(relative, metadata)
        val track = JobTrackDto(
            id = Ids.newId(),
            index = 0,
            selected = true,
            metadata = metadata,
            plannedPath = relative.value,
            duplicate = duplicate,
            state = TrackState.Pending,
        )
        val now = clock()
        val job = JobDto(
            id = Ids.newId(),
            state = JobState.Draft,
            source = SourceSummary(sourceKind, record.title, null, record.relativePath),
            template = record.template,
            quality = record.quality,
            forceRedownload = true,
            counts = JobStore.countsOf(listOf(track)),
            plex = PlexJobStatus.NotConfigured,
            createdAt = now,
            updatedAt = now,
            tracks = listOf(track),
        )
        store.insert(job, listOf(StoredTrack(track, 0)))
        events.emit(ServerEvent.JobCreated(0, job.toSummary()))
        return start(
            job.id,
            StartJobRequest(
                selectedTrackIds = listOf(track.id),
                template = record.template,
                quality = record.quality,
                forceRedownload = true,
            ),
        )
    }

    private suspend fun schedulerLoop() {
        runCatching { recoverOnStart() }
        while (coroutineScopeActive()) {
            val next = runCatching {
                store.list(limit = 200)
                    .filter { it.state == JobState.Queued }
                    .minByOrNull { it.createdAt }
            }.onFailure { error ->
                jobLog.error("Could not poll the job queue", error)
            }.getOrNull()
            if (next == null) {
                delay(300)
                continue
            }
            jobLog.info("Starting queued job {}", next.id)
            activeJob.value = next.id
            val job = scope.launch(start = CoroutineStart.LAZY) { runJobInternal(next.id) }
            controllers[next.id] = job
            job.start()
            job.join()
            controllers.remove(next.id)
            activeJob.value = null
        }
    }

    private fun coroutineScopeActive(): Boolean = scope.isActive

    private suspend fun runJobInternal(jobId: String) {
        var cancelled = false
        try {
            val started = stateMutex.withLock {
                val job = store.get(jobId) ?: return@withLock false
                if (job.state != JobState.Queued) return@withLock false
                store.setState(jobId, JobState.Running)
                emitJobUpdated(jobId)
                true
            }
            if (!started) return
            while (true) {
                val settings = settingsStore.load()
                val concurrency = settings.downloads.concurrency.coerceIn(1, 4)
                val runnable = store.listRawTracks(jobId).filter { stored ->
                    stored.dto.state.isRunnable()
                }
                if (runnable.isEmpty()) {
                    val finalized = stateMutex.withLock {
                        val fresh = store.listRawTracks(jobId)
                        if (fresh.any { it.dto.state.isRunnable() }) {
                            false
                        } else {
                            finalizeLocked(jobId, fresh.map { it.dto })
                            controllers.remove(jobId)
                            true
                        }
                    }
                    if (finalized) return
                    continue
                }
                coroutineScope {
                    val semaphore = Semaphore(concurrency)
                    runnable.map { stored ->
                        async {
                            semaphore.withPermit {
                                processWithRetries(jobId, stored, settings)
                            }
                        }
                    }.awaitAll()
                }
            }
        } catch (cancelledException: CancellationException) {
            cancelled = true
            withContext(NonCancellable) {
                markRemainingCancelled(jobId)
                staging.clearJob(jobId)
                store.setState(jobId, JobState.Cancelled)
                emitJobUpdated(jobId)
            }
            throw cancelledException
        } catch (error: Throwable) {
            withContext(NonCancellable) {
                store.setState(jobId, JobState.Failed)
                emitJobUpdated(jobId)
                staging.clearJob(jobId)
            }
        } finally {
            if (!cancelled) {
                controllers.remove(jobId)
            }
        }
    }

    private suspend fun processWithRetries(
        jobId: String,
        initial: StoredTrack,
        settings: com.sayonara.app.api.ServerSettingsDto,
    ) {
        var stored = store.listRawTracks(jobId).firstOrNull { it.dto.id == initial.dto.id } ?: initial
        while (true) {
            try {
                processTrack(jobId, stored, settings)
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: YtDlpException) {
                val retryable = error.kind in setOf(
                    YtDlpErrorKind.RateLimited,
                    YtDlpErrorKind.Timeout,
                    YtDlpErrorKind.Unknown,
                )
                if (retryable && stored.attempts < 2) {
                    val nextAttempt = stored.attempts + 1
                    stored = stored.copy(attempts = nextAttempt)
                    store.updateTrack(jobId, stored)
                    delay(retryDelaysMillis.getOrElse(nextAttempt - 1) { 120_000L })
                    continue
                }
                failTrack(
                    jobId,
                    stored,
                    ApiErrorCodes.YtDlpError,
                    "${error.kind.name}: ${error.message}",
                    error.hint,
                )
                return
            } catch (error: Throwable) {
                val failure = describeTrackFailure(error)
                jobLog.warn("Track {} in job {} failed: {}", stored.dto.id, jobId, failure.message, error)
                failTrack(jobId, stored, failure.code, failure.message, failure.hint)
                return
            }
        }
    }

    private suspend fun processTrack(
        jobId: String,
        initial: StoredTrack,
        settings: com.sayonara.app.api.ServerSettingsDto,
    ) {
        var stored = initial
        val job = store.get(jobId) ?: return
        var track = stored.dto

        if (!track.state.isRunnable()) return

        if (track.metadata.sourceUrl != null) {
            if (track.state === TrackState.Pending) {
                track = track.copy(state = TrackState.Downloading(0, null))
                stored = stored.copy(dto = track)
                store.updateTrack(jobId, stored)
                emitTrack(jobId, track)
            }
        } else if (track.state === TrackState.Pending && track.match != null) {
            track = track.copy(state = TrackState.Downloading(0, null))
            stored = stored.copy(dto = track)
            store.updateTrack(jobId, stored)
            emitTrack(jobId, track)
        } else if (track.state === TrackState.Pending) {
            track = track.copy(state = TrackState.Matching)
            stored = stored.copy(dto = track)
            store.updateTrack(jobId, stored)
            emitTrack(jobId, track)
            track = matchTrack(jobId, stored, settings)
            stored = store.listRawTracks(jobId).first { it.dto.id == track.id }
            if (track.state !is TrackState.Downloading) return
        }

        if (track.state is TrackState.Downloading && track.match == null && track.metadata.sourceUrl == null) {
            track = matchTrack(jobId, stored, settings)
            stored = store.listRawTracks(jobId).first { it.dto.id == track.id }
            if (track.state !is TrackState.Downloading) return
        }

        // Download
        val url = track.metadata.sourceUrl ?: track.match?.url
            ?: throw YtDlpException(YtDlpErrorKind.Unknown, "No YouTube URL to download.")
        val trackDir = staging.trackDir(jobId, track.id)
        val lastProgressEmit = longArrayOf(0L)
        val staged = ytDlp.downloadAudio(url, trackDir, job.quality) { progress ->
            val now = System.currentTimeMillis()
            if (now - lastProgressEmit[0] >= 250) {
                lastProgressEmit[0] = now
                events.emit(
                    ServerEvent.TrackProgress(
                        seq = 0,
                        jobId = jobId,
                        trackId = track.id,
                        bytes = progress.downloadedBytes,
                        totalBytes = progress.totalBytes,
                    ),
                )
                val downloading = track.copy(
                    state = TrackState.Downloading(progress.downloadedBytes, progress.totalBytes),
                )
                if (downloading != track) {
                    track = downloading
                    store.updateTrack(jobId, stored.copy(dto = track))
                }
            }
        }

        // Tag
        track = track.copy(state = TrackState.Tagging)
        store.updateTrack(jobId, stored.copy(dto = track))
        emitTrack(jobId, track)
        val artworkFetch = artworkFetcher.fetch(track.metadata.artworkUrl)
        val tagWarnings = tagger.tag(staged, track.metadata, artworkFetch.artwork) +
            listOfNotNull(artworkFetch.warning)
        if (tagWarnings.isNotEmpty()) {
            track = track.copy(warnings = track.warnings + tagWarnings)
            store.updateTrack(jobId, stored.copy(dto = track))
        }

        // Publish
        track = track.copy(state = TrackState.Publishing)
        store.updateTrack(jobId, stored.copy(dto = track))
        emitTrack(jobId, track)
        val relative = RelativePath(track.plannedPath)
        try {
            val location = destination.publish(staged, relative, job.forceRedownload)
            duplicates.record(
                relativePath = relative,
                metadata = track.metadata,
                jobId = jobId,
                template = job.template,
                quality = job.quality,
                sizeBytes = location.sizeBytes,
            )
            track = track.copy(state = TrackState.Published(relative.value))
            store.updateTrack(jobId, stored.copy(dto = track))
            emitTrack(jobId, track)
        } catch (exists: AlreadyExistsException) {
            track = track.copy(state = TrackState.Skipped(SkipReason.Duplicate, exists.path.value))
            store.updateTrack(jobId, stored.copy(dto = track))
            emitTrack(jobId, track)
        } finally {
            staging.clearTrack(jobId, track.id)
        }
    }

    private suspend fun matchTrack(
        jobId: String,
        stored: StoredTrack,
        settings: com.sayonara.app.api.ServerSettingsDto,
    ): JobTrackDto {
        val track = stored.dto
        val outcome = matcher.match(
            track = track.metadata,
            searchResults = settings.matching.searchResults,
            minScore = settings.matching.minScore,
        )
        return if (outcome.match != null) {
            val updated = track.copy(state = TrackState.Downloading(0, null), match = outcome.match, candidates = emptyList())
            store.updateTrack(jobId, stored.copy(dto = updated))
            emitTrack(jobId, updated)
            updated
        } else {
            val updated = track.copy(
                state = TrackState.NeedsReview(outcome.reviewReason ?: ReviewReason.BelowThreshold),
                candidates = outcome.candidates,
                match = null,
            )
            store.updateTrack(jobId, stored.copy(dto = updated))
            emitTrack(jobId, updated)
            updated
        }
    }

    private suspend fun failTrack(
        jobId: String,
        stored: StoredTrack,
        code: String,
        message: String,
        hint: String?,
    ) {
        val track = stored.dto.copy(state = TrackState.Failed(code, message, hint))
        store.updateTrack(jobId, stored.copy(dto = track))
        emitTrack(jobId, track)
        staging.clearTrack(jobId, track.id)
    }

    private suspend fun finalizeLocked(jobId: String, tracks: List<JobTrackDto>) {
        if (tracks.any { it.state.isRunnable() }) {
            store.setState(jobId, JobState.Queued)
            emitJobUpdated(jobId)
            ensureScheduler()
            return
        }
        if (tracks.any { it.state is TrackState.NeedsReview }) {
            store.setState(jobId, JobState.AwaitingReview)
            emitJobUpdated(jobId)
            return
        }
        val hasFailed = tracks.any { it.state is TrackState.Failed }
        val hasCancelled = tracks.any { it.state === TrackState.Cancelled }
        val userSkipped = tracks.any { track ->
            val state = track.state
            state is TrackState.Skipped && state.reason == SkipReason.User
        }
        val state = if (hasFailed || userSkipped || hasCancelled) {
            JobState.CompletedWithIssues
        } else {
            JobState.Completed
        }
        store.setState(jobId, state)
        staging.clearJob(jobId)
        emitJobUpdated(jobId)
        if (state == JobState.Completed || state == JobState.CompletedWithIssues) {
            scope.launch { runCatching { plexSyncer?.sync(jobId) } }
        }
    }

    private suspend fun markRemainingCancelled(jobId: String) {
        store.listRawTracks(jobId).forEach { stored ->
            if (stored.dto.state.isRunnable() || stored.dto.state is TrackState.Matching ||
                stored.dto.state is TrackState.NeedsReview
            ) {
                val track = stored.dto.copy(state = TrackState.Cancelled, candidates = emptyList())
                store.updateTrack(jobId, stored.copy(dto = track))
                emitTrack(jobId, track)
            }
        }
    }

    private fun ensureScheduler() {
        if (!scheduler.isActive) {
            scope.launch { schedulerLoop() }
        }
    }

    private suspend fun emitTrack(jobId: String, track: JobTrackDto) {
        val sanitized = if (track.state is TrackState.NeedsReview) track else track.copy(candidates = emptyList())
        events.emit(ServerEvent.TrackUpdated(0, jobId, sanitized))
    }

    private suspend fun emitJobUpdated(jobId: String) {
        val summary = store.getSummary(jobId) ?: return
        events.emit(ServerEvent.JobUpdated(0, summary))
    }

    private fun validateTemplate(template: String) {
        val errors = LayoutTemplate.validate(template)
        if (errors.isNotEmpty()) {
            throw ApiException(
                ApiErrorCodes.TemplateInvalid,
                errors.first().message,
                HttpStatusCode.BadRequest,
                errors.associate { it.code to it.message },
            )
        }
    }

    private fun layoutContext(metadata: TrackMetadataDto, playlistTitle: String?): LayoutContext =
        LayoutContext(
            title = metadata.title,
            artists = metadata.artists,
            album = metadata.album,
            albumArtist = metadata.albumArtist,
            year = metadata.year,
            trackNumber = metadata.trackNumber,
            discNumber = metadata.discNumber,
            playlistTitle = playlistTitle,
        )

    private fun inputText(source: SourceInput): String = when (source) {
        is SourceInput.Text -> source.value
        is SourceInput.Csv -> source.uploadId
    }

    private fun notFoundJob(jobId: String): Nothing =
        throw ApiException(ApiErrorCodes.NotFound, "No job with id $jobId.", HttpStatusCode.NotFound)

    fun pruneDrafts() {
        store.expiredDrafts().forEach { id ->
            runCatching {
                staging.clearJob(id)
                store.delete(id)
            }
        }
    }

    private fun TrackState.isRunnable(): Boolean =
        this === TrackState.Pending ||
            this === TrackState.Matching ||
            this is TrackState.Downloading ||
            this === TrackState.Tagging ||
            this === TrackState.Publishing

    private fun DuplicateStatus.existingPath(): String? = when (this) {
        is DuplicateStatus.ExistsAtPath -> path
        is DuplicateStatus.PreviouslyPublished -> path
        DuplicateStatus.None -> null
    }
}

internal data class TrackFailure(
    val code: String,
    val message: String,
    val hint: String?,
)

internal fun describeTrackFailure(error: Throwable): TrackFailure = when (error) {
    is YtDlpException -> TrackFailure(
        code = ApiErrorCodes.YtDlpError,
        message = "${error.kind.name}: ${error.message}",
        hint = error.hint,
    )
    is java.nio.file.AccessDeniedException -> {
        val path = error.file?.takeIf { it.isNotBlank() } ?: error.message?.takeIf { it.isNotBlank() }
        TrackFailure(
            code = ApiErrorCodes.Internal,
            message = if (path != null) {
                "Permission denied writing to $path."
            } else {
                "Permission denied writing to the music library."
            },
            hint = "Check the server's PUID/PGID and folder permissions or ACLs on the music share.",
        )
    }
    is java.nio.file.ReadOnlyFileSystemException -> TrackFailure(
        code = ApiErrorCodes.Internal,
        message = "The destination filesystem is read-only.",
        hint = "Check that the music volume is not mounted read-only.",
    )
    is java.nio.file.NoSuchFileException -> {
        val path = error.file?.takeIf { it.isNotBlank() } ?: error.message?.takeIf { it.isNotBlank() }
        TrackFailure(
            code = ApiErrorCodes.Internal,
            message = if (path != null) "Path not found: $path." else "A required file or folder was not found.",
            hint = "Check that the library and staging directories are mounted and accessible.",
        )
    }
    is java.nio.file.FileAlreadyExistsException -> {
        val path = error.file?.takeIf { it.isNotBlank() } ?: error.message?.takeIf { it.isNotBlank() }
        TrackFailure(
            code = ApiErrorCodes.Internal,
            message = if (path != null) {
                "A conflicting file or folder already exists at $path."
            } else {
                "A conflicting file already exists at the destination."
            },
            hint = "Check the destination folder in your library and remove or rename the conflicting entry.",
        )
    }
    is java.nio.file.FileSystemException -> {
        val reason = error.reason?.takeIf { it.isNotBlank() }
        val path = error.file?.takeIf { it.isNotBlank() }
        val detail = listOfNotNull(reason, path).joinToString(" — ")
        TrackFailure(
            code = ApiErrorCodes.Internal,
            message = if (detail.isNotEmpty()) {
                "Filesystem error: $detail"
            } else {
                "Filesystem error (${error.javaClass.simpleName})."
            },
            hint = "Check disk space, mount health, and folder permissions on the server.",
        )
    }
    is java.io.IOException -> {
        val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
        TrackFailure(
            code = ApiErrorCodes.Internal,
            message = "I/O error: $detail",
            hint = "Check server storage and network connectivity, then retry.",
        )
    }
    else -> {
        val detail = error.message?.takeIf { it.isNotBlank() }
        val type = error.javaClass.simpleName.takeIf { it.isNotBlank() } ?: "Error"
        TrackFailure(
            code = ApiErrorCodes.Internal,
            message = if (detail != null) "$type: $detail" else "$type: Track failed.",
            hint = null,
        )
    }
}
