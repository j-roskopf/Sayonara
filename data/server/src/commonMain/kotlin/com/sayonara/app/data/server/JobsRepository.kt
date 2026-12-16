package com.sayonara.app.data.server

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.BulkDeleteJobsRequest
import com.sayonara.app.api.CreateJobRequest
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.JobTrackDto
import com.sayonara.app.api.PlexPlaylistTarget
import com.sayonara.app.api.ReviewChoice
import com.sayonara.app.api.ServerEvent
import com.sayonara.app.api.SourceInput
import com.sayonara.app.api.StartJobRequest
import com.sayonara.app.api.TrackState
import com.sayonara.app.api.toSummary
import com.sayonara.app.data.network.ServerEventStream
import com.sayonara.app.data.settings.ServerConfig
import com.sayonara.app.domain.ConnectionState
import com.sayonara.app.domain.toTrackCounts
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class JobsRepository(
    private val api: SayonaraApi,
    private val serverUrl: () -> String?,
    private val token: () -> String?,
    private val scope: CoroutineScope,
    client: HttpClient,
) {
    constructor(
        api: SayonaraApi,
        config: ServerConfig,
        scope: CoroutineScope,
        client: HttpClient,
    ) : this(
        api = api,
        serverUrl = { config.serverUrl.value },
        token = { config.token.value },
        scope = scope,
        client = client,
    )

    private val _jobs = MutableStateFlow<List<JobSummaryDto>>(emptyList())
    val jobs: StateFlow<List<JobSummaryDto>> = _jobs.asStateFlow()

    private val _jobDetails = MutableStateFlow<Map<String, JobDto>>(emptyMap())
    val jobDetails: StateFlow<Map<String, JobDto>> = _jobDetails.asStateFlow()

    private val _resolveProgress = MutableStateFlow<String?>(null)
    val resolveProgress: StateFlow<String?> = _resolveProgress.asStateFlow()

    private val _hasLoadedInitialList = MutableStateFlow(false)
    val hasLoadedInitialList: StateFlow<Boolean> = _hasLoadedInitialList.asStateFlow()

    private val stream = ServerEventStream(
        client = client,
        scope = scope,
        serverUrl = serverUrl,
        token = token,
        poll = { refreshUpdated() },
    )
    val connection: StateFlow<ConnectionState> = stream.connection

    private var lastUpdated: String? = null
    private var eventCollector: Job? = null

    fun start() {
        stream.start()
        if (eventCollector == null) {
            eventCollector = scope.launch { stream.events.collect { applyEvent(it) } }
        }
        scope.launch { runCatching { refresh() } }
    }

    fun restartEvents() {
        stream.reset()
        stream.start()
    }

    fun stop() {
        stream.stop()
        eventCollector?.cancel()
        eventCollector = null
    }

    fun jobState(jobId: String): JobDto? = _jobDetails.value[jobId]
        ?: _jobs.value.firstOrNull { it.id == jobId }?.let { summary ->
            JobDto(
                id = summary.id,
                state = summary.state,
                source = summary.source,
                template = "",
                quality = summary.quality,
                counts = summary.counts,
                plex = summary.plex,
                createdAt = summary.createdAt,
                updatedAt = summary.updatedAt,
                tracks = emptyList(),
            )
        }

    suspend fun refresh() {
        val page = api.listJobs(limit = 100)
        _jobs.value = page.items
        _hasLoadedInitialList.value = true
        page.items.firstOrNull()?.updatedAt?.let { lastUpdated = maxOf(lastUpdated ?: it, it) }
    }

    suspend fun refreshUpdated() {
        val since = lastUpdated ?: return
        val page = api.listJobs(updatedSince = since, limit = 100)
        if (page.items.isNotEmpty()) {
            mergeJobs(page.items)
            page.items.maxOfOrNull { it.updatedAt }?.let { lastUpdated = maxOf(lastUpdated ?: it, it) }
        }
    }

    suspend fun loadJob(jobId: String): JobDto {
        val job = api.getJob(jobId)
        _jobDetails.update { it + (jobId to job) }
        upsertSummary(job.toSummary())
        return job
    }

    suspend fun uploadCsv(filename: String, bytes: ByteArray): com.sayonara.app.api.CsvUpload =
        api.uploadCsv(filename, bytes)

    suspend fun resolveCsv(uploadId: String, template: String?): JobDto =
        resolve(SourceInput.Csv(uploadId), template)

    suspend fun resolve(input: SourceInput, template: String?): JobDto {
        _resolveProgress.value = "Resolving…"
        try {
            val job = api.resolve(input, template)
            _jobDetails.update { it + (job.id to job) }
            upsertSummary(job.toSummary())
            return job
        } finally {
            _resolveProgress.value = null
        }
    }

    suspend fun create(
        input: SourceInput,
        template: String?,
        quality: AudioQuality? = null,
        forceRedownload: Boolean = false,
        plexPlaylist: PlexPlaylistTarget? = null,
    ): JobDto {
        _resolveProgress.value = "Resolving…"
        try {
            val job = api.createJob(
                CreateJobRequest(
                    source = input,
                    autoStart = true,
                    template = template,
                    quality = quality,
                    forceRedownload = forceRedownload,
                    plexPlaylist = plexPlaylist,
                ),
            )
            _jobDetails.update { it + (job.id to job) }
            upsertSummary(job.toSummary())
            return job
        } finally {
            _resolveProgress.value = null
        }
    }

    suspend fun start(jobId: String, request: StartJobRequest): JobDto {
        val job = api.startJob(jobId, request)
        _jobDetails.update { it + (jobId to job) }
        upsertSummary(job.toSummary())
        return job
    }

    suspend fun cancel(jobId: String): JobDto = updateDetail(api.cancelJob(jobId))
    suspend fun retryFailed(jobId: String): JobDto = updateDetail(api.retryFailed(jobId))
    suspend fun resume(jobId: String): JobDto = updateDetail(api.resumeJob(jobId))
    suspend fun finish(jobId: String): JobDto = updateDetail(api.finishJob(jobId))
    suspend fun plexSync(jobId: String): JobDto = updateDetail(api.plexSync(jobId))

    suspend fun review(jobId: String, trackId: String, choice: ReviewChoice): com.sayonara.app.api.JobTrackDto =
        api.review(jobId, trackId, choice)

    suspend fun retryTrack(jobId: String, trackId: String): com.sayonara.app.api.JobTrackDto =
        api.retryTrack(jobId, trackId)

    suspend fun rematch(jobId: String, trackId: String): com.sayonara.app.api.JobTrackDto =
        api.rematch(jobId, trackId)

    suspend fun delete(jobId: String) {
        api.deleteJob(jobId)
        _jobs.update { list -> list.filterNot { it.id == jobId } }
        _jobDetails.update { it - jobId }
    }

    suspend fun deleteMany(jobIds: List<String>): List<String> {
        if (jobIds.isEmpty()) return emptyList()
        val deletedIds = try {
            api.bulkDeleteJobs(BulkDeleteJobsRequest(ids = jobIds)).deletedIds
        } catch (error: SayonaraApiException) {
            if (error.status == 404 || error.status == 405) {
                val removed = mutableListOf<String>()
                for (id in jobIds) {
                    runCatching { api.deleteJob(id) }.onSuccess { removed += id }
                }
                removed
            } else {
                throw error
            }
        }
        val deletedSet = deletedIds.toSet()
        _jobs.update { list -> list.filterNot { it.id in deletedSet } }
        _jobDetails.update { details -> details - deletedSet }
        return deletedIds
    }

    private fun updateDetail(job: JobDto): JobDto {
        _jobDetails.update { it + (job.id to job) }
        upsertSummary(job.toSummary())
        return job
    }

    private fun applyEvent(event: ServerEvent) {
        if (event is ServerEvent.ResolveProgress) {
            if (_resolveProgress.value != null) {
                _resolveProgress.value = event.message?.takeIf { it.isNotBlank() }
                    ?: if (event.resolvedCount > 0) "Resolved ${event.resolvedCount} tracks…" else "Resolving…"
            }
            return
        }
        val state = reduceJobEvent(
            JobEventState(_jobs.value, _jobDetails.value, lastUpdated),
            event,
        )
        _jobs.value = state.jobs
        _jobDetails.value = state.details
        lastUpdated = state.lastUpdated
    }

    private fun upsertSummary(summary: JobSummaryDto) {
        _jobs.update { list ->
            val index = list.indexOfFirst { it.id == summary.id }
            if (index >= 0) {
                list.toMutableList().apply { set(index, summary) }
            } else {
                listOf(summary) + list
            }
        }
        summary.updatedAt.let { lastUpdated = maxOf(lastUpdated ?: it, it) }
    }

    private fun mergeSummary(summary: JobSummaryDto) {
        upsertSummary(summary)
        _jobDetails.update { details ->
            val job = details[summary.id] ?: return@update details
            details + (
                summary.id to job.copy(
                    state = summary.state,
                    counts = summary.counts,
                    plex = summary.plex,
                    updatedAt = summary.updatedAt,
                )
            )
        }
    }

    private fun mergeJobs(items: List<JobSummaryDto>) {
        items.forEach { mergeSummary(it) }
    }
}
