package com.sayonara.app.data.server

import com.sayonara.app.api.AudioQuality
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.PlexPlaylistTarget
import com.sayonara.app.api.SourceInput
import com.sayonara.app.api.StartJobRequest
import com.sayonara.app.platform.BackgroundJobPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

sealed interface JobSubmissionActivity {
    data object Idle : JobSubmissionActivity

    data class Resolving(
        val label: String,
        val autoStart: Boolean,
    ) : JobSubmissionActivity

    data class UploadingCsv(
        val filename: String,
    ) : JobSubmissionActivity

    data class Starting(
        val jobId: String,
        val label: String,
    ) : JobSubmissionActivity
}

data class JobSubmissionState(
    val activity: JobSubmissionActivity = JobSubmissionActivity.Idle,
    val latestDraft: JobDto? = null,
    val lastStartedJobId: String? = null,
    val lastError: String? = null,
) {
    val isBusy: Boolean
        get() = activity !is JobSubmissionActivity.Idle
}

/**
 * Runs long-lived job resolve, CSV upload, and start requests on the application scope so
 * leaving the UI or destroying an Android Activity does not abort an in-flight submission.
 *
 * Callers still `await()` the result on their own scope (e.g. `viewModelScope`); cancelling the
 * caller only stops waiting for the UI callback while the underlying submission finishes cleanly.
 */
class JobSubmissionManager(
    private val jobs: JobsRepository,
    private val appScope: CoroutineScope,
    private val platform: BackgroundJobPlatform,
) {
    private val _state = MutableStateFlow(JobSubmissionState())
    val state: StateFlow<JobSubmissionState> = _state.asStateFlow()

    private val _trackedJobIds = MutableStateFlow<Set<String>>(emptySet())
    val trackedJobIds: StateFlow<Set<String>> = _trackedJobIds.asStateFlow()

    private var activeTask: Deferred<JobDto>? = null

    suspend fun resolve(
        input: SourceInput,
        template: String?,
        label: String = "Resolving source…",
    ): JobDto = runSubmission(
        activity = JobSubmissionActivity.Resolving(label = label, autoStart = false),
        backgroundTaskName = "sayonara-resolve",
        cancelPrevious = true,
        isStart = false,
    ) {
        jobs.resolve(input, template)
    }

    suspend fun resolveAndStart(
        input: SourceInput,
        template: String?,
        quality: AudioQuality? = null,
        forceRedownload: Boolean = false,
        plexPlaylist: PlexPlaylistTarget? = null,
        label: String = "Starting download…",
    ): JobDto = runSubmission(
        activity = JobSubmissionActivity.Resolving(label = label, autoStart = true),
        backgroundTaskName = "sayonara-resolve-start",
        cancelPrevious = true,
        isStart = true,
    ) {
        jobs.create(
            input = input,
            template = template,
            quality = quality,
            forceRedownload = forceRedownload,
            plexPlaylist = plexPlaylist,
        )
    }

    suspend fun uploadAndResolveCsv(
        filename: String,
        bytes: ByteArray,
        template: String?,
    ): JobDto = runSubmission(
        activity = JobSubmissionActivity.UploadingCsv(filename = filename),
        backgroundTaskName = "sayonara-upload-csv",
        cancelPrevious = true,
        isStart = false,
    ) {
        val upload = jobs.uploadCsv(filename, bytes)
        jobs.resolveCsv(upload.uploadId, template)
    }

    suspend fun startJob(
        jobId: String,
        label: String,
        request: StartJobRequest,
    ): JobDto = runSubmission(
        activity = JobSubmissionActivity.Starting(jobId = jobId, label = label),
        backgroundTaskName = "sayonara-start-job",
        cancelPrevious = false,
        isStart = true,
    ) {
        jobs.start(jobId, request)
    }

    fun noteExternalStart(jobId: String) {
        _trackedJobIds.update { it + jobId }
    }

    fun clearTrackedJob(jobId: String) {
        _trackedJobIds.update { it - jobId }
    }

    fun clearError() {
        _state.update { it.copy(lastError = null) }
    }

    fun reset() {
        activeTask?.cancel()
        activeTask = null
        _state.value = JobSubmissionState()
        _trackedJobIds.value = emptySet()
    }

    private suspend fun runSubmission(
        activity: JobSubmissionActivity,
        backgroundTaskName: String,
        cancelPrevious: Boolean,
        isStart: Boolean,
        block: suspend () -> JobDto,
    ): JobDto {
        platform.prepareForBackgroundWork()
        if (cancelPrevious) {
            activeTask?.cancel()
        }
        val deferred = appScope.async {
            val release = platform.beginShortBackgroundWork(backgroundTaskName)
            _state.update { it.copy(activity = activity, lastError = null) }
            try {
                val job = block()
                if (isStart) {
                    _trackedJobIds.update { it + job.id }
                    _state.update { current ->
                        current.copy(
                            activity = if (current.activity == activity) JobSubmissionActivity.Idle else current.activity,
                            latestDraft = if (current.latestDraft?.id == job.id) null else current.latestDraft,
                            lastStartedJobId = job.id,
                            lastError = null,
                        )
                    }
                } else {
                    _state.update { current ->
                        current.copy(
                            activity = if (current.activity == activity) JobSubmissionActivity.Idle else current.activity,
                            latestDraft = job,
                            lastError = null,
                        )
                    }
                }
                job
            } catch (cancelled: CancellationException) {
                _state.update { current ->
                    current.copy(
                        activity = if (current.activity == activity) JobSubmissionActivity.Idle else current.activity,
                    )
                }
                throw cancelled
            } catch (error: Throwable) {
                _state.update { current ->
                    current.copy(
                        activity = if (current.activity == activity) JobSubmissionActivity.Idle else current.activity,
                        lastError = error.message ?: "Request failed.",
                    )
                }
                throw error
            } finally {
                release()
            }
        }
        activeTask = deferred
        return deferred.await()
    }
}
