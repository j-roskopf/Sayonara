package com.sayonara.app.feature.jobs

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sayonara.app.api.JobDto
import com.sayonara.app.api.JobState
import com.sayonara.app.api.JobSummaryDto
import com.sayonara.app.api.ReviewChoice
import com.sayonara.app.api.TrackState
import com.sayonara.app.data.server.JobsRepository
import com.sayonara.app.domain.ConnectionState
import com.sayonara.app.domain.UserMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class JobFilter(val label: String) {
    All("All"),
    Active("Active"),
    NeedsReview("Needs review"),
    Finished("Finished"),
}

data class JobsListUiState(
    val jobs: List<JobSummaryDto> = emptyList(),
    val filter: JobFilter = JobFilter.All,
    val connection: ConnectionState = ConnectionState.Connected,
    val error: UserMessage? = null,
    val pendingActions: Set<String> = emptySet(),
)

class JobsListViewModel(private val jobs: JobsRepository) : ViewModel() {
    private val _state = MutableStateFlow(JobsListUiState())
    val state: StateFlow<JobsListUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            jobs.jobs.collect { list ->
                _state.update { it.copy(jobs = list) }
            }
        }
        viewModelScope.launch {
            jobs.connection.collect { connection ->
                _state.update { it.copy(connection = connection) }
            }
        }
        viewModelScope.launch { runCatching { jobs.refresh() } }
    }

    fun setFilter(filter: JobFilter) {
        _state.update { it.copy(filter = filter) }
    }

    fun cancel(jobId: String) = action(jobId) { jobs.cancel(jobId) }
    fun retryFailed(jobId: String) = action(jobId) { jobs.retryFailed(jobId) }
    fun delete(jobId: String) = action(jobId) { jobs.delete(jobId) }
    fun refresh() = viewModelScope.launch { runCatching { jobs.refresh() } }

    private fun action(jobId: String, block: suspend () -> Unit) {
        _state.update { it.copy(pendingActions = it.pendingActions + jobId) }
        viewModelScope.launch {
            try {
                block()
            } catch (error: Throwable) {
                _state.update { it.copy(error = UserMessage(error.message ?: "That action failed.")) }
            } finally {
                _state.update { it.copy(pendingActions = it.pendingActions - jobId) }
            }
        }
    }
}

fun List<JobSummaryDto>.filtered(filter: JobFilter): List<JobSummaryDto> = when (filter) {
    JobFilter.All -> this
    JobFilter.Active -> filter {
        it.state == JobState.Running || it.state == JobState.Queued || it.state == JobState.AwaitingReview
    }
    JobFilter.NeedsReview -> filter { it.counts.needsReview > 0 || it.state == JobState.AwaitingReview }
    JobFilter.Finished -> filter { it.state.isTerminal }
}

data class JobDetailUiState(
    val job: JobDto? = null,
    val loading: Boolean = true,
    val connection: ConnectionState = ConnectionState.Connected,
    val pendingActions: Set<String> = emptySet(),
    val error: UserMessage? = null,
    val reviewUrlDraft: Map<String, String> = emptyMap(),
)

class JobDetailViewModel(
    private val jobId: String,
    private val jobs: JobsRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(JobDetailUiState())
    val state: StateFlow<JobDetailUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            jobs.jobDetails.collect { details ->
                details[jobId]?.let { job -> _state.update { it.copy(job = job, loading = false) } }
            }
        }
        viewModelScope.launch {
            jobs.connection.collect { connection -> _state.update { it.copy(connection = connection) } }
        }
        viewModelScope.launch {
            runCatching { jobs.loadJob(jobId) }
                .onFailure { error ->
                    _state.update { it.copy(loading = false, error = UserMessage(error.message ?: "Could not load the job.")) }
                }
        }
    }

    fun review(trackId: String, choice: ReviewChoice) = action(trackId) {
        jobs.review(jobId, trackId, choice)
        runCatching { jobs.loadJob(jobId) }
    }

    fun retryTrack(trackId: String) = action(trackId) {
        jobs.retryTrack(jobId, trackId)
        runCatching { jobs.loadJob(jobId) }
    }

    fun rematch(trackId: String) = action(trackId) {
        jobs.rematch(jobId, trackId)
        runCatching { jobs.loadJob(jobId) }
    }
    fun cancel() = jobAction { jobs.cancel(jobId) }
    fun finish() = jobAction { jobs.finish(jobId) }
    fun plexSync() = jobAction { jobs.plexSync(jobId) }

    fun setReviewUrl(trackId: String, url: String) {
        _state.update { it.copy(reviewUrlDraft = it.reviewUrlDraft + (trackId to url)) }
    }

    fun submitReviewUrl(trackId: String) {
        val url = _state.value.reviewUrlDraft[trackId]?.trim().orEmpty()
        if (url.isEmpty()) return
        review(trackId, ReviewChoice.Url(url))
        _state.update { it.copy(reviewUrlDraft = it.reviewUrlDraft - trackId) }
    }

    private fun action(key: String, block: suspend () -> Unit) {
        _state.update { it.copy(pendingActions = it.pendingActions + key) }
        viewModelScope.launch {
            try {
                block()
            } catch (error: Throwable) {
                _state.update { it.copy(error = UserMessage(error.message ?: "That action failed.")) }
            } finally {
                _state.update { it.copy(pendingActions = it.pendingActions - key) }
            }
        }
    }

    private fun jobAction(block: suspend () -> Unit) = action("job", block)
}

val TrackState.label: String
    get() = when (this) {
        TrackState.Pending -> "Pending"
        TrackState.Matching -> "Matching"
        is TrackState.NeedsReview -> "Needs review"
        is TrackState.Downloading -> "Downloading"
        TrackState.Tagging -> "Tagging"
        TrackState.Publishing -> "Publishing"
        is TrackState.Published -> "Published"
        is TrackState.Skipped -> when (reason) {
            com.sayonara.app.api.SkipReason.Duplicate -> "Skipped (in library)"
            com.sayonara.app.api.SkipReason.Deselected -> "Skipped (deselected)"
            com.sayonara.app.api.SkipReason.User -> "Skipped"
        }
        is TrackState.Failed -> "Failed"
        TrackState.Cancelled -> "Cancelled"
    }
